using System.Globalization;
using System.Net;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace Spotless.Core.Jamendo;

public enum JamendoFormat { Mp3, Flac }
public enum JamendoProblem { ClientId, Suspended, Busy, Service, Unavailable, Protocol, Network, Timeout, TooLarge, Audio }

public sealed class JamendoException(JamendoProblem problem) : Exception(problem switch
{
    JamendoProblem.ClientId => "Check your Jamendo client ID and app registration.",
    JamendoProblem.Suspended => "Jamendo suspended this application. Check the app in the Jamendo developer portal.",
    JamendoProblem.Busy => "Jamendo has paused requests. Please try again later.",
    JamendoProblem.Service => "Jamendo couldn’t complete that request. Try again later.",
    JamendoProblem.Unavailable => "That recording is no longer available as listed. Refresh the results.",
    JamendoProblem.Protocol => "Jamendo returned incomplete or unsupported details.",
    JamendoProblem.Network => "Couldn’t reach Jamendo. Check your connection and try again.",
    JamendoProblem.Timeout => "Jamendo took too long to respond. Try again.",
    JamendoProblem.TooLarge => "This track is too large to hold in memory. Try a shorter track or choose MP3.",
    _ => "Jamendo didn’t return the complete track in the selected format. Try again or change the format."
})
{
    public JamendoProblem Problem { get; } = problem;
}

public sealed class JamendoTrack
{
    internal JamendoTrack(string id, string name, string artist, string album, int seconds, Uri license, string licenseLabel, Uri? cover)
    {
        Id = id; Title = name; Artist = artist; Album = album; Duration = TimeSpan.FromSeconds(seconds);
        License = license; LicenseLabel = licenseLabel; Cover = cover;
    }

    public string Id { get; }
    public string Title { get; }
    public string Artist { get; }
    public string Album { get; }
    public TimeSpan Duration { get; }
    public Uri Page => new("https://www.jamendo.com/track/" + Id);
    public Uri License { get; }
    public string LicenseLabel { get; }
    internal Uri? Cover { get; }
}

public sealed record JamendoResults(IReadOnlyList<JamendoTrack> Tracks, int Omitted, int? NextOffset);

/// <summary>
/// Read-only personal source. Only the Jamendo metadata endpoint gets a client_id parameter.
/// No Spotify access, OAuth scopes, downloads, external fallback or on-disk cache.
/// On every Play, fetch a fresh stream URL (not audiodownload) for that exact ID.
/// </summary>
public sealed class JamendoSource : IDisposable
{
    public const int PageSize = 20;
    private const int MaxOffset = 100_000, MaxJson = 2 * 1024 * 1024;
    private const int AudioLimit = 96 * 1024 * 1024, CoverLimit = 1_000_000;
    private readonly string _clientId;
    private readonly HttpClient _http;
    private readonly SemaphoreSlim _coverSlots = new(4,4);
    private readonly CancellationTokenSource _lifetime = new();
    private DateTimeOffset _retry;
    private bool _disposed;

    public JamendoSource(string clientId) : this(clientId, new SocketsHttpHandler
    {
        AllowAutoRedirect = false, UseCookies = false, Credentials = null,
        AutomaticDecompression = DecompressionMethods.None, ConnectTimeout = TimeSpan.FromSeconds(8),
        PooledConnectionLifetime = TimeSpan.FromMinutes(3), MaxConnectionsPerServer = 6
    }) {}

    internal JamendoSource(string clientId, HttpMessageHandler handler)
    {
        _clientId = clientId.Trim();
        if (_clientId.Length is < 4 or > 64 || _clientId.Any(c => !char.IsAsciiLetterOrDigit(c) && c is not '-' and not '_'))
        {
            handler.Dispose();
            throw new JamendoException(JamendoProblem.ClientId);
        }
        _http = new HttpClient(handler, true) { Timeout = Timeout.InfiniteTimeSpan };
    }

    public Task<JamendoResults> SearchAsync(string query, int offset = 0, CancellationToken cancellationToken = default)
    {
        query = query.Trim();
        if (query.Length > 160 || query.Any(char.IsControl) || offset is < 0 or > MaxOffset)
            throw new ArgumentOutOfRangeException(nameof(query));
        string selection = query.Length == 0 ? "order=popularity_week" : "search=" + Uri.EscapeDataString(query);
        return GuardAsync(async token =>
        {
            var rows = await GetTracksAsync(selection, offset, PageSize, JamendoFormat.Mp3, token).ConfigureAwait(false);
            var visible = rows.Where(r => r.Track is not null).Select(r => r.Track!).DistinctBy(t => t.Id).ToList();
            int? next = rows.Count == PageSize && offset <= MaxOffset - PageSize ? offset + PageSize : null;
            return new JamendoResults(visible, rows.Count - visible.Count, next);
        }, cancellationToken, 20);
    }

    /// <summary>Playback-only buffer. The transport owns disposal; never save or import it.</summary>
    public Task<MemoryStream> OpenAsync(JamendoTrack track, JamendoFormat format, IProgress<long>? progress = null,
        CancellationToken cancellationToken = default)
    {
        ArgumentNullException.ThrowIfNull(track);
        if (!Enum.IsDefined(format)) throw new ArgumentOutOfRangeException(nameof(format));
        return GuardAsync(async token =>
        {
            var rows = await GetTracksAsync("id=" + track.Id, 0, 1, format, token).ConfigureAwait(false);
            if (rows.Count != 1 || rows[0].Track is not { } fresh || rows[0].Audio is not { } stream ||
                fresh.Id != track.Id || fresh.Artist != track.Artist || fresh.Title != track.Title ||
                fresh.Duration != track.Duration || fresh.License != track.License)
                throw new JamendoException(JamendoProblem.Unavailable);
            using var response = await GetMediaAsync(stream, false, token, track.Id, format == JamendoFormat.Flac ? "flac" : "mp32").ConfigureAwait(false);
            string? type = response.Content.Headers.ContentType?.MediaType?.ToLowerInvariant();
            if (type is not (null or "application/octet-stream" or "binary/octet-stream" or "audio/mpeg" or "audio/mp3"
                or "audio/flac" or "audio/x-flac" or "application/flac"))
                throw new JamendoException(JamendoProblem.Audio);
            var data = await ReadAsync(response, AudioLimit, progress, token).ConfigureAwait(false);
            try
            {
                token.ThrowIfCancellationRequested();
                if (!JamendoMedia.Matches(data.GetBuffer().AsSpan(0, (int)data.Length), format, track.Duration))
                    throw new JamendoException(JamendoProblem.Audio);
                token.ThrowIfCancellationRequested();
                return data;
            }
            catch { data.Dispose(); throw; }
        }, cancellationToken, 120);
    }

    public async Task<byte[]?> CoverAsync(JamendoTrack track, CancellationToken cancellationToken = default)
    {
        if (track.Cover is not { } cover || _disposed) return null;
        try
        {
            await _coverSlots.WaitAsync(cancellationToken).ConfigureAwait(false);
            try
            {
                return await GuardAsync(async token =>
                {
                    using var response = await GetMediaAsync(cover, true, token).ConfigureAwait(false);
                    if (response.Content.Headers.ContentType?.MediaType?.ToLowerInvariant() is not ("image/png" or "image/jpeg" or "image/jpg")) return null;
                    using var image = await ReadAsync(response, CoverLimit, null, token).ConfigureAwait(false);
                    return CoverFiles.ImageExtension(image.GetBuffer().AsSpan(0, (int)image.Length)) is null ? null : image.ToArray();
                }, cancellationToken, 8).ConfigureAwait(false);
            }
            finally { _coverSlots.Release(); }
        }
        catch (Exception e) when (e is JamendoException or ObjectDisposedException or OperationCanceledException)
        { return null; }
    }

    private sealed record Entry(JamendoTrack? Track, Uri? Audio);

    private async Task<List<Entry>> GetTracksAsync(string selection, int offset, int limit, JamendoFormat format, CancellationToken token)
    {
        if (_retry > DateTimeOffset.UtcNow) throw new JamendoException(JamendoProblem.Busy);
        string codec = format == JamendoFormat.Flac ? "flac" : "mp32";
        var api = new Uri("https://api.jamendo.com/v3.0/tracks/?client_id=" + _clientId +
            "&type=single+albumtrack&format=json&imagesize=200&audioformat=" + codec +
            "&limit=" + limit.ToString(CultureInfo.InvariantCulture) + "&offset=" + offset.ToString(CultureInfo.InvariantCulture) + "&" + selection);
        using var response = await _http.GetAsync(api, HttpCompletionOption.ResponseHeadersRead, token).ConfigureAwait(false);
        CheckHttp(response, true);
        using var body = await ReadAsync(response, MaxJson, null, token).ConfigureAwait(false);
        using var json = JsonDocument.Parse(body.GetBuffer().AsMemory(0,(int)body.Length), new JsonDocumentOptions { MaxDepth = 12 });
        var root = json.RootElement;
        if (!root.TryGetProperty("headers", out var headers) || !Number(headers, "code", out int code))
            throw new JamendoException(JamendoProblem.Protocol);
        if (code == 6) _retry = DateTimeOffset.UtcNow.AddMinutes(1);
        if (code != 0) throw new JamendoException(code switch
        {
            11 => JamendoProblem.Suspended,
            5 or 12 or 13 => JamendoProblem.ClientId,
            6 => JamendoProblem.Busy,
            _ => JamendoProblem.Service
        });
        if (Field(headers,"status") is not ("success" or "succeed") ||
            !root.TryGetProperty("results", out var results) || results.ValueKind != JsonValueKind.Array ||
            results.GetArrayLength() > limit || (headers.TryGetProperty("results_count", out _) &&
                (!Number(headers, "results_count", out var count) || count != results.GetArrayLength())))
            throw new JamendoException(JamendoProblem.Protocol);
        var items = new List<Entry>();
        foreach (var item in results.EnumerateArray())
        {
            token.ThrowIfCancellationRequested();
            if (item.ValueKind != JsonValueKind.Object || !Number(item, "id", out var number) || number <= 0 ||
                !Number(item, "duration", out var seconds) || seconds is <= 0 or > 86400 ||
                SafeText(item,"name") is not { Length:>0 } title || SafeText(item,"artist_name") is not { Length:>0 } artist ||
                !License(Field(item,"license_ccurl"), out var license, out var label))
            {
                items.Add(new Entry(null, null));
                continue;
            }
            string id = number.ToString(CultureInfo.InvariantCulture);
            Uri? cover = MediaUri(Field(item, "image") ?? Field(item, "album_image"), true);
            Uri? audio = MediaUri(Field(item, "audio"), false);
            if (audio != null && !MatchesTrack(audio, id, codec)) audio = null;
            items.Add(new Entry(new JamendoTrack(id, title, artist, SafeText(item,"album_name") ?? "", seconds, license!, label, cover), audio));
        }
        return items;
    }

    private static string? Field(JsonElement item, string name) =>
        item.TryGetProperty(name, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() : null;

    private static string? SafeText(JsonElement item, string name)
    {
        var text = Field(item, name)?.Trim();
        return text is { Length: <= 384 } && !text.Any(c => char.IsControl(c) || c is >= '\u202a' and <= '\u202e'
            or >= '\u2066' and <= '\u2069') ? text : null;
    }

    private static bool Number(JsonElement item, string name, out int number)
    {
        number = 0;
        return item.TryGetProperty(name, out var v) && (v.ValueKind == JsonValueKind.Number
            ? v.TryGetInt32(out number)
            : v.ValueKind == JsonValueKind.String && int.TryParse(v.GetString(), NumberStyles.None, CultureInfo.InvariantCulture, out number));
    }

    private static bool License(string? raw, out Uri? link, out string label)
    {
        link = null;
        label = "";
        if (raw is not { Length: > 0 and <= 192 }) return false;
        var match = Regex.Match(raw,
            @"^https?://(?:www\.)?creativecommons\.org/(licenses/(by(?:-nc(?:-nd|-sa)?|-nd|-sa)?)/(1\.0|2\.0|2\.5|3\.0|4\.0)(?:/[a-z]{2})?|publicdomain/(zero|mark)/1\.0)/?\z",
            RegexOptions.CultureInvariant | RegexOptions.NonBacktracking);
        if (!match.Success) return false;
        link = new Uri("https://creativecommons.org/" + match.Groups[1].Value + "/");
        label = match.Groups[4].Value switch
        {
            "zero" => "CC0 1.0",
            "mark" => "Public domain",
            _ => "CC " + match.Groups[2].Value.ToUpperInvariant() + " " + match.Groups[3].Value
        };
        return true;
    }

    // First-hop URLs are tied to the selected Jamendo recording, not a URL or
    // an external search match supplied by another catalog. Never use download links.
    private static bool MatchesTrack(Uri audio, string id, string codec, bool redirect = false)
    {
        bool track = false, format = false;
        foreach (string part in audio.Query.TrimStart('?').Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            int separator = part.IndexOf('=');
            string key = Uri.UnescapeDataString(separator < 0 ? part : part[..separator]);
            if (key.Equals("trackid",StringComparison.OrdinalIgnoreCase))
            {
                if (track || part != "trackid=" + id) return false;
                track = true;
            }
            if (key.Equals("format",StringComparison.OrdinalIgnoreCase))
            {
                if (format || part != "format=" + codec) return false;
                format = true;
            }
        }
        // The storage CDN can use opaque paths. If a redirect explicitly
        // identifies a recording or format, it may not contradict our selection.
        return redirect || (track && format);
    }

    private Uri? MediaUri(string? text, bool artwork)
    {
        if (text is not { Length: > 0 and <= 4096 } || text.Contains('\\') || text.Any(char.IsControl) ||
            !Uri.TryCreate(text, UriKind.Absolute, out var uri) || uri.Scheme != Uri.UriSchemeHttps ||
            !uri.IsDefaultPort || uri.UserInfo.Length != 0 || uri.Fragment.Length != 0 ||
            uri.HostNameType != UriHostNameType.Dns || !uri.Host.All(char.IsAscii)) return null;
        string host = uri.Host;
        bool storage = host.EndsWith(".storage.jamendo.com",StringComparison.Ordinal) || host == "storage.jamendo.com";
        if (artwork ? !storage && host != "usercontent.jamendo.com" : !storage) return null;
        string path = Uri.UnescapeDataString(uri.AbsolutePath);
        if (path.Contains("download",StringComparison.OrdinalIgnoreCase) || path.Contains('\\') ||
            path.Contains('%') || path.Split('/').Any(segment => segment == "..")) return null;
        var query = Uri.UnescapeDataString(uri.Query);
        if (query.Contains("client_id", StringComparison.OrdinalIgnoreCase) ||
            query.TrimStart('?').Split('&').Any(p => p.Contains(_clientId, StringComparison.OrdinalIgnoreCase)
                && (artwork || p != "from=app-" + _clientId))) return null;
        return uri;
    }

    private async Task<HttpResponseMessage> GetMediaAsync(Uri url, bool artwork, CancellationToken token,
        string trackId = "", string codec = "")
    {
        for (int redirects = 0; ; redirects++)
        {
            var reply = await _http.GetAsync(url, HttpCompletionOption.ResponseHeadersRead, token).ConfigureAwait(false);
            try
            {
                if (reply.StatusCode is HttpStatusCode.MovedPermanently or HttpStatusCode.Found or HttpStatusCode.SeeOther
                    or HttpStatusCode.TemporaryRedirect or HttpStatusCode.PermanentRedirect)
                {
                    if (redirects >= 3 || reply.Headers.Location is not { } location ||
                        !Uri.TryCreate(url, location, out var next) || MediaUri(next.AbsoluteUri, artwork) is not { } safe ||
                        (!artwork && !MatchesTrack(safe,trackId,codec,redirect:true)))
                        throw new JamendoException(JamendoProblem.Protocol);
                    url = safe;
                    reply.Dispose();
                    continue;
                }
                CheckHttp(reply, false);
                return reply;
            }
            catch { reply.Dispose(); throw; }
        }
    }

    private void CheckHttp(HttpResponseMessage response, bool metadata)
    {
        if (response.StatusCode == HttpStatusCode.TooManyRequests)
        {
            if (metadata)
            {
                var retry = response.Headers.RetryAfter;
                var delay = retry?.Delta ?? retry?.Date - DateTimeOffset.UtcNow ?? TimeSpan.FromMinutes(1);
                _retry = DateTimeOffset.UtcNow.AddSeconds(Math.Clamp(delay.TotalSeconds, 1, 86400));
            }
            throw new JamendoException(JamendoProblem.Busy);
        }
        if (response.StatusCode is HttpStatusCode.Unauthorized or HttpStatusCode.Forbidden)
            throw new JamendoException(metadata ? JamendoProblem.ClientId : JamendoProblem.Unavailable);
        if (response.StatusCode != HttpStatusCode.OK || response.Content.Headers.ContentRange != null ||
            response.Content.Headers.ContentEncoding.Count != 0 ||
            string.Equals(response.Content.Headers.ContentDisposition?.DispositionType,"attachment",StringComparison.OrdinalIgnoreCase))
            throw new JamendoException(metadata ? JamendoProblem.Service : JamendoProblem.Unavailable);
    }

    private static async Task<MemoryStream> ReadAsync(HttpResponseMessage response, int maxBytes,
        IProgress<long>? progress, CancellationToken token)
    {
        long? declared = response.Content.Headers.ContentLength;
        var oversized = maxBytes == AudioLimit ? JamendoProblem.TooLarge : JamendoProblem.Protocol;
        if (declared > maxBytes) throw new JamendoException(oversized);
        using var idle = CancellationTokenSource.CreateLinkedTokenSource(token);
        idle.CancelAfter(TimeSpan.FromSeconds(15));
        await using var source = await response.Content.ReadAsStreamAsync(idle.Token).ConfigureAwait(false);
        var data = new MemoryStream((int)(declared ?? 0));
        try
        {
            byte[] chunk = new byte[64 * 1024];
            long reported = 0;
            while (true)
            {
                idle.CancelAfter(TimeSpan.FromSeconds(15));
                int length = await source.ReadAsync(chunk, idle.Token).ConfigureAwait(false);
                if (length == 0) break;
                if (data.Length + length > maxBytes) throw new JamendoException(oversized);
                data.Write(chunk, 0, length);
                if (data.Length - reported >= 512 * 1024)
                {
                    progress?.Report(data.Length);
                    reported = data.Length;
                }
            }
            token.ThrowIfCancellationRequested();
            if (data.Length == 0 || (declared.HasValue && data.Length != declared))
                throw new JamendoException(JamendoProblem.Network);
            data.Position = 0;
            return data;
        }
        catch { data.Dispose(); throw; }
    }

    private async Task<T> GuardAsync<T>(Func<CancellationToken, Task<T>> action, CancellationToken caller, int seconds)
    {
        ObjectDisposedException.ThrowIf(_disposed, this);
        using var stop = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token, caller);
        stop.CancelAfter(TimeSpan.FromSeconds(seconds));
        try
        {
            stop.Token.ThrowIfCancellationRequested();
            return await action(stop.Token).ConfigureAwait(false);
        }
        catch (OperationCanceledException) when (!caller.IsCancellationRequested && !_disposed)
        { throw new JamendoException(JamendoProblem.Timeout); }
        catch (OperationCanceledException) { throw new OperationCanceledException(caller); }
        // Never pass upstream messages, request URIs, IDs or tokenized links to UI/logs.
        catch (Exception e) when (e is HttpRequestException or IOException or TimeoutException)
        { throw new JamendoException(JamendoProblem.Network); }
        catch (Exception e) when (e is JsonException or InvalidOperationException or FormatException or ArgumentException)
        { throw new JamendoException(JamendoProblem.Protocol); }
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        _lifetime.Cancel();
        _lifetime.Dispose();
        _http.Dispose();
    }
}
