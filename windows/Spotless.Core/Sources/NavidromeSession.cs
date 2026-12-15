using System.Globalization;
using System.Net;
using System.Text.Json;

namespace Spotless.Core.Sources;

public sealed record NavidromePageResult(IReadOnlyList<NavidromeSong> Songs, int Offset, int? NextOffset, string Query);

/// <summary>Immutable opaque reference from one authenticated search. Never a URL or filesystem path.</summary>
public sealed class NavidromeSong
{
    internal Guid Owner { get; }
    internal string Id { get; }
    internal string? CoverId { get; }
    internal long? Bytes { get; }
    internal string Suffix { get; }
    public string Title { get; }
    public string Artist { get; }
    public string Album { get; }
    public int Seconds { get; }
    public bool HasArt => CoverId != null;
    public string ArtworkKey => CoverId ?? "";
    public bool Supported => Suffix is "mp3" or "flac" or "wav" or "m4a" or "aac";

    internal NavidromeSong(Guid owner, string id, string? cover, string title, string artist, string album,
        int seconds, string suffix, long? bytes)
    {
        Owner = owner; Id = id; CoverId = cover; Title = title; Artist = artist;
        Album = album; Seconds = seconds; Suffix = suffix; Bytes = bytes;
    }
}

public enum NavidromeIssue { Address, Key, Access, Missing, Redirect, Network, Timeout, Busy, Response, Format, Large, Storage }

/// <summary>Safe to display. Does not forward server messages, request bodies or inner exception data.</summary>
public sealed class NavidromeError(NavidromeIssue issue) : Exception(issue switch
{
    NavidromeIssue.Address => "Use your server’s HTTPS address, or HTTP on localhost. Leave off /rest, query strings and credentials.",
    NavidromeIssue.Key => "Check the API key under Players & API keys. Wait a moment if you’ve tried several times.",
    NavidromeIssue.Access => "Your Navidrome account doesn’t have permission for this.",
    NavidromeIssue.Missing => "This song is no longer available. Refresh your library and try again.",
    NavidromeIssue.Redirect => "This server redirected the request. Enter its final address instead.",
    NavidromeIssue.Network => "Couldn’t reach your server. Check its address, certificate and connection.",
    NavidromeIssue.Timeout => "Your server took too long. Try again when your connection improves.",
    NavidromeIssue.Busy => "Your server is busy. Please wait and try again.",
    NavidromeIssue.Format => "This file format isn’t supported. Choose a FLAC, M4A, MP3, WAV or AAC track.",
    NavidromeIssue.Large => "This track exceeds the 512 MB playback buffer.",
    NavidromeIssue.Storage => "Can’t prepare the track. Check free space and access to the local temporary folder.",
    _ => "Your server didn’t return the expected data. Check the server address and refresh."
})
{
    public NavidromeIssue Issue { get; } = issue;
}

/// <summary>
/// Explicit, session-only Navidrome connection. The API key only goes to the single address the user
/// supplied, as a form field over TLS or loopback. No cookie sharing, redirects or URL credentials.
/// https://www.navidrome.org/docs/developers/subsonic-api/
/// </summary>
public sealed partial class NavidromeSession : IDisposable
{
    public const int PageSize = 24;
    private const int JsonLimit = 2 * 1024 * 1024;
    private readonly Guid _owner = Guid.NewGuid();
    private readonly HttpClient _http;
    private readonly CancellationTokenSource _life = new();
    private readonly SemaphoreSlim _images = new(3, 3);
    private string? _key;
    private volatile bool _expired;
    private readonly Uri _base;
    public string Host => _base.Authority;

    public NavidromeSession(string address, string apiKey)
    {
        _base = ParseAddress(address);
        var key = apiKey.Trim();
        if (key.Length != 26 || !key.StartsWith("nds_", StringComparison.Ordinal) ||
            !key.Skip(4).All(char.IsAsciiLetterOrDigit)) throw new NavidromeError(NavidromeIssue.Key);
        _key = key;
        _http = new HttpClient(new SocketsHttpHandler
        {
            AllowAutoRedirect = false, UseCookies = false, UseProxy = false, Credentials = null,
            AutomaticDecompression = DecompressionMethods.None, MaxConnectionsPerServer = 5,
            ConnectTimeout = TimeSpan.FromSeconds(10), PooledConnectionLifetime = TimeSpan.FromMinutes(3)
        }) { Timeout = Timeout.InfiniteTimeSpan };
        _http.DefaultRequestHeaders.UserAgent.ParseAdd("Spotless/0.1");
    }

    private static Uri ParseAddress(string value)
    {
        var address = value.Trim().TrimEnd('/');
        if (address.Length is 0 or > 1024 || address.Any(c => c <= ' ' || c >= 127 || c is '\\' or '@' or '?' or '#' or '%') ||
            !Uri.TryCreate(address, UriKind.Absolute, out var uri) || !uri.IsWellFormedOriginalString() ||
            uri.Scheme is not ("https" or "http") || uri.Port == 0 ||
            uri.HostNameType is not (UriHostNameType.Dns or UriHostNameType.IPv4 or UriHostNameType.IPv6) ||
            (uri.Scheme == "http" && uri.Host is not ("localhost" or "127.0.0.1" or "[::1]")) ||
            address.Split('/').Any(s => s is ".." or ".") ||
            uri.AbsolutePath.Any(c => !char.IsAsciiLetterOrDigit(c) && c is not ('/' or '-' or '_' or '.' or '~')) ||
            uri.AbsolutePath.EndsWith("/rest", StringComparison.OrdinalIgnoreCase))
            throw new NavidromeError(NavidromeIssue.Address);
        return new Uri(address + "/rest/", UriKind.Absolute);
    }

    public async Task<NavidromePageResult> SearchAsync(string query, int offset, CancellationToken ct = default)
    {
        query = query.Trim();
        if (offset is < 0 or > 100_000_000 || query.Length > 256 || query.Any(char.IsControl))
            throw new NavidromeError(NavidromeIssue.Response);
        return await RunAsync(async token =>
        {
            using var response = await RequestAsync("search3", token, ("query", query), ("artistCount", "0"),
                ("albumCount", "0"), ("songCount", (PageSize + 1).ToString(CultureInfo.InvariantCulture)),
                ("songOffset", offset.ToString(CultureInfo.InvariantCulture))).ConfigureAwait(false);
            using var doc = await ReadEnvelopeAsync(response, token).ConfigureAwait(false);
            var envelope = doc.RootElement.GetProperty("subsonic-response");
            if (!envelope.TryGetProperty("searchResult3", out var results) || results.ValueKind != JsonValueKind.Object)
                throw new NavidromeError(NavidromeIssue.Response);
            var songs = new List<NavidromeSong>();
            int count = 0;
            if (results.TryGetProperty("song", out var list) && list.ValueKind != JsonValueKind.Null)
            {
                if (list.ValueKind != JsonValueKind.Array || list.GetArrayLength() > PageSize + 1)
                    throw new NavidromeError(NavidromeIssue.Response);
                count = list.GetArrayLength();
                foreach (var row in list.EnumerateArray().Take(PageSize))
                {
                    if (row.ValueKind != JsonValueKind.Object) throw new NavidromeError(NavidromeIssue.Response);
                    var id = Text(row, "id");
                    if (string.IsNullOrEmpty(id)) throw new NavidromeError(NavidromeIssue.Response);
                    var suffix = Text(row, "suffix").ToLowerInvariant();
                    if (row.TryGetProperty("isVideo", out var video) && video.ValueKind == JsonValueKind.True) suffix = "";
                    var cover = Text(row, "coverArt");
                    long? bytes = Number(row, "size") is > 0 and var size ? size : null;
                    int seconds = (int)Math.Clamp(Number(row, "duration"), 0L, 86400L);
                    songs.Add(new NavidromeSong(_owner, id, cover.Length == 0 ? null : cover,
                        Text(row, "title", "Untitled"), Text(row, "artist", "Unknown artist"), Text(row, "album"),
                        seconds, suffix, bytes));
                }
            }
            return new NavidromePageResult(songs.AsReadOnly(), offset, count > PageSize ? offset + PageSize : null, query);
        }, ct).ConfigureAwait(false);
    }

    public async Task<byte[]?> CoverAsync(NavidromeSong song, CancellationToken ct = default)
    {
        RequireOwner(song);
        if (song.CoverId == null) return null;
        await _images.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            return await RunAsync(async token =>
            {
                using var response = await RequestAsync("getCoverArt", token, ("id", song.CoverId), ("size", "144")).ConfigureAwait(false);
                var mime = response.Content.Headers.ContentType?.MediaType;
                if (mime is not ("image/jpeg" or "image/png" or "image/jpg")) return null;
                var bytes = await ReadBoundedAsync(response, 500_000, token).ConfigureAwait(false);
                return CoverFiles.ImageExtension(bytes) == null ? null : bytes;
            }, ct).ConfigureAwait(false);
        }
        finally { _images.Release(); }
    }

    private void RequireOwner(NavidromeSong song)
    {
        if (song.Owner != _owner || _key == null || _expired) throw new NavidromeError(NavidromeIssue.Key);
    }

    private async Task<T> RunAsync<T>(Func<CancellationToken, Task<T>> action, CancellationToken outer,
        int timeoutSeconds = 20)
    {
        outer.ThrowIfCancellationRequested();
        if (_expired || _key == null) throw new NavidromeError(NavidromeIssue.Key);
        try
        {
            using var stop = CancellationTokenSource.CreateLinkedTokenSource(outer, _life.Token);
            stop.CancelAfter(TimeSpan.FromSeconds(timeoutSeconds));
            return await action(stop.Token).ConfigureAwait(false);
        }
        catch (OperationCanceledException) when (outer.IsCancellationRequested || _life.IsCancellationRequested) { throw; }
        catch (OperationCanceledException) { throw new NavidromeError(NavidromeIssue.Timeout); }
        catch (ObjectDisposedException) { throw new OperationCanceledException(); }
        catch (NavidromeError e) when (e.Issue == NavidromeIssue.Key) { _expired = true; throw; }
        catch (Exception e) when (e is IOException or HttpRequestException) { throw new NavidromeError(NavidromeIssue.Network); }
        catch (JsonException) { throw new NavidromeError(NavidromeIssue.Response); }
    }

    private async Task<HttpResponseMessage> RequestAsync(string action, CancellationToken ct,
        params (string Name, string Value)[] fields)
    {
        var key = _key;
        if (_expired || key == null) throw new NavidromeError(NavidromeIssue.Key);
        var body = new Dictionary<string, string> { ["apiKey"] = key, ["v"] = "1.16.1", ["c"] = "Spotless", ["f"] = "json" };
        foreach (var (name, value) in fields) body.Add(name, value);
        using var request = new HttpRequestMessage(HttpMethod.Post, new Uri(_base, action)) { Content = new FormUrlEncodedContent(body) };
        var response = await _http.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, ct).ConfigureAwait(false);
        if (response.StatusCode == HttpStatusCode.OK && response.Content.Headers.ContentEncoding.Count == 0) return response;
        response.Dispose();
        throw new NavidromeError((int)response.StatusCode switch
        {
            >= 300 and < 400 => NavidromeIssue.Redirect,
            401 => NavidromeIssue.Key, 403 => NavidromeIssue.Access, 404 => NavidromeIssue.Missing,
            429 or 503 => NavidromeIssue.Busy, >= 500 => NavidromeIssue.Network, _ => NavidromeIssue.Response
        });
    }

    private static async Task<byte[]> ReadBoundedAsync(HttpResponseMessage response, int limit, CancellationToken token)
    {
        if (response.Content.Headers.ContentLength > limit) throw new NavidromeError(NavidromeIssue.Response);
        await using var source = await response.Content.ReadAsStreamAsync(token).ConfigureAwait(false);
        using var bytes = new MemoryStream();
        byte[] buffer = new byte[16384];
        while (await source.ReadAsync(buffer.AsMemory(), token).ConfigureAwait(false) is int read && read > 0)
        {
            if (bytes.Length + read > limit) throw new NavidromeError(NavidromeIssue.Response);
            bytes.Write(buffer, 0, read);
        }
        return bytes.ToArray();
    }

    private static async Task<JsonDocument> ReadEnvelopeAsync(HttpResponseMessage response, CancellationToken token)
    {
        var bytes = await ReadBoundedAsync(response, JsonLimit, token).ConfigureAwait(false);
        var doc = JsonDocument.Parse(bytes, new JsonDocumentOptions { MaxDepth = 32 });
        try
        {
            if (doc.RootElement.ValueKind != JsonValueKind.Object ||
                !doc.RootElement.TryGetProperty("subsonic-response", out var node) || node.ValueKind != JsonValueKind.Object)
                throw new NavidromeError(NavidromeIssue.Response);
            if (Text(node, "status") != "ok")
            {
                var code = node.TryGetProperty("error", out var error) && error.ValueKind == JsonValueKind.Object
                    ? Number(error, "code") : 0;
                throw new NavidromeError(code switch
                {
                    40 or 41 or 42 or 43 or 44 => NavidromeIssue.Key,
                    50 => NavidromeIssue.Access, 70 => NavidromeIssue.Missing, _ => NavidromeIssue.Response
                });
            }
            return doc;
        }
        catch { doc.Dispose(); throw; }
    }

    private static string Text(JsonElement row, string field, string fallback = "")
    {
        if (!row.TryGetProperty(field, out var value) || value.ValueKind != JsonValueKind.String ||
            value.GetString() is not { Length: > 0 and <= 1024 } text || text.Any(char.IsControl)) return fallback;
        return text;
    }

    private static long Number(JsonElement row, string field) =>
        row.TryGetProperty(field, out var value) && value.ValueKind == JsonValueKind.Number &&
            value.TryGetInt64(out long n) ? n : 0;

    public void Dispose()
    {
        if (Interlocked.Exchange(ref _key, null) == null) return;
        _life.Cancel();
        _http.Dispose();
        _life.Dispose();
    }
}
