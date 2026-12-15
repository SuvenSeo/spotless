using System.Buffers;
using System.Globalization;
using System.Net;
using System.Net.Http.Headers;
using System.Text;
using System.Text.Json;
using Spotless.Core;

namespace Spotless.Windows.SpotifyOfficial;

internal sealed record SpotifyLibraryRegistration(string ClientId, bool ReadOnlyLibraryAuthorized = false);

internal sealed class SpotifyLibraryException(SpotifyReadProblem problem, DateTimeOffset? retryAfter = null)
    : Exception(problem.ToString())
{
    internal SpotifyReadProblem Problem { get; } = problem;
    internal DateTimeOffset? RetryAfter { get; } = retryAfter;
}

/// <summary>
/// Official, read-only account playlists. Nothing here controls playback, consumes audio, or
/// writes user data. Tokens are session-only and are never persisted or included in exceptions.
/// </summary>
internal sealed partial class SpotifyPlaylistClient : ISpotifyLibrarySource, IDisposable
{
    private const string Api = "https://api.spotify.com";
    private const string TokenUrl = "https://accounts.spotify.com/api/token";
    private const string PlaylistsPath = "/v1/me/playlists";
    private const string PlaylistRead = "playlist-read-private";
    private const int MaxResponseBytes = 2 * 1024 * 1024;
    private const int PageSize = 50, MaxPlaylistHeaders = 1_000, MaxPlaylistItems = 2_000;
    private static readonly UTF8Encoding StrictUtf8 = new(false, true);
    private static readonly HashSet<string> Requested = new(SpotifyAuthorization.RequestedScopes.Split(' '), StringComparer.Ordinal);
    private readonly string? clientId;
    private readonly HttpClient? http;
    private readonly TimeProvider time;
    private readonly Func<Uri, CancellationToken, Task<string?>>? authorizeFixture;
    private readonly SemaphoreSlim serial = new(1, 1);
    private readonly object guard = new();
    private Epoch epoch = new();
    private bool disposed;
    private DateTimeOffset blockedUntil;
    private SpotifyReadProblem blockedReason = SpotifyReadProblem.Busy;

    private sealed record Grant(string Access, string Refresh, HashSet<string> Scope, DateTimeOffset Expires);
    private sealed class Epoch
    {
        internal readonly CancellationTokenSource Stop = new();
        internal readonly Dictionary<string, SpotifyPlaylist> Known = new(StringComparer.Ordinal);
        internal readonly HashSet<string> EditorialOwners = new(StringComparer.Ordinal);
        internal string? AccountId;
        internal Grant? Token;
        internal bool Connecting;
    }

    private SpotifyPlaylistClient(string? id, HttpMessageHandler? handler, TimeProvider? clock,
        Func<Uri, CancellationToken, Task<string?>>? fixture = null)
    {
        clientId = id;
        time = clock ?? TimeProvider.System;
        authorizeFixture = fixture;
        if (handler != null) http = new HttpClient(handler, disposeHandler: true) { Timeout = Timeout.InfiniteTimeSpan };
    }

    internal static SpotifyPlaylistClient CreateUnconfigured() => new(null, null, null);
    // Not called by the product. Only the release owner may inject an approved app registration;
    // never consult process environment, local settings, OAuth credentials or untrusted content.
    internal static SpotifyPlaylistClient CreateAuthorized(SpotifyLibraryRegistration? registration)
    {
        if (registration is not { ReadOnlyLibraryAuthorized: true } || !SpotifyAuthorization.ValidClientId(registration.ClientId))
            return CreateUnconfigured();
        return new(registration.ClientId, new SocketsHttpHandler
        {
            AllowAutoRedirect = false,
            UseCookies = false,
            AutomaticDecompression = DecompressionMethods.GZip | DecompressionMethods.Deflate | DecompressionMethods.Brotli,
            ConnectTimeout = TimeSpan.FromSeconds(4),
            PooledConnectionLifetime = TimeSpan.FromMinutes(2)
        }, null);
    }

    // Test code never invokes a browser, opens a socket, or accesses a real account.
    internal static SpotifyPlaylistClient CreateForTests(string clientId, HttpMessageHandler handler,
        Func<Uri, CancellationToken, Task<string?>> authorize, TimeProvider? clock = null)
    {
        if (!SpotifyAuthorization.ValidClientId(clientId)) throw new ArgumentException("Fixture client ID is invalid.");
        return new(clientId, handler, clock, authorize);
    }

    internal bool IsConfigured => clientId != null && http != null;
    internal bool IsInAppPlaybackAuthorized => false;
    internal bool IsConnected => AccountId != null;
    internal string? AccountId { get { lock (guard) return epoch.AccountId; } }

    internal async Task ConnectAsync(CancellationToken stop = default)
    {
        if (!IsConfigured) throw new SpotifyLibraryException(SpotifyReadProblem.NotConfigured);
        Epoch owner;
        lock (guard)
        {
            ObjectDisposedException.ThrowIf(disposed, this);
            owner = epoch;
            if (owner.AccountId != null) return;
            if (owner.Connecting) throw new SpotifyLibraryException(SpotifyReadProblem.Busy);
            owner.Connecting = true;
        }
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(owner.Stop.Token, stop);
        var ct = linked.Token;
        try
        {
            ct.ThrowIfCancellationRequested();
            CheckCooldown();
            SpotifyAuthorization request;
            string? code;
            bool denied;
            if (authorizeFixture != null)
            {
                request = new(clientId!, 54543);
                string? answer = await authorizeFixture(request.BrowserUri, ct).ConfigureAwait(false);
                ct.ThrowIfCancellationRequested();
                if (answer == null) throw new OperationCanceledException("Spotify connection was canceled.");
                if (!request.TryAccept(answer, out code, out denied))
                    throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
            }
            else
            {
                try { (request, code, denied) = await SpotifyBrowserPrompt.RunAsync(clientId!, ct).ConfigureAwait(false); }
                catch (System.ComponentModel.Win32Exception) { throw new SpotifyLibraryException(SpotifyReadProblem.Network); }
            }
            if (denied) throw new SpotifyLibraryException(SpotifyReadProblem.Denied);
            Grant grant = await ReadGrantAsync(new()
            {
                ["grant_type"] = "authorization_code", ["code"] = code!,
                ["redirect_uri"] = request.RedirectUri, ["code_verifier"] = request.Verifier
            }, null, ct).ConfigureAwait(false);
            string identity = await ReadAccountIdAsync(grant, ct).ConfigureAwait(false);
            lock (guard)
            {
                EnsureCurrent(owner, ct);
                owner.Token = grant;
                owner.AccountId = identity;
            }
        }
        finally { lock (guard) owner.Connecting = false; }
    }

    public async Task<SpotifyLibrarySnapshot> ReadAsync(CancellationToken ct = default)
    {
        ct.ThrowIfCancellationRequested();
        var (owner, account) = Current();
        if (account == null)
            return MissingAccount(IsConfigured ? SpotifyReadProblem.Reconnect : SpotifyReadProblem.NotConfigured);
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(owner.Stop.Token, ct);
        await serial.WaitAsync(linked.Token).ConfigureAwait(false);
        try
        {
            EnsureCurrent(owner, linked.Token);
            if (owner.Token?.Scope.Contains(PlaylistRead) != true)
                return new(account, Failed<SpotifyPlaylist>(SpotifyReadProblem.MissingScope),
                    SpotifyCollection<SpotifyTrackSlot>.NotRequested);
            var editorial = new HashSet<string>(StringComparer.Ordinal);
            var seen = new HashSet<string>(StringComparer.Ordinal);
            bool missingHeader = false;
            var collection = await ReadPagesAsync(owner, PlaylistsPath, MaxPlaylistHeaders, (item, _) =>
            {
                var playlist = ParseHeader(item, account);
                if (playlist == null || !seen.Add(playlist.Id)) { missingHeader = true; return null; }
                if (String(Object(item, "owner"), "id") == "spotify") editorial.Add(playlist.Id);
                return playlist;
            }, linked.Token).ConfigureAwait(false);
            var rows = Array.AsReadOnly(collection.Items.OfType<SpotifyPlaylist>().ToArray());
            var result = new SpotifyCollection<SpotifyPlaylist>(collection.Status == SpotifyReadStatus.Complete && missingHeader
                ? SpotifyReadStatus.Partial : collection.Status, rows, collection.Total,
                collection.Status == SpotifyReadStatus.Complete && missingHeader
                    ? SpotifyReadProblem.InvalidResponse : collection.Problem, collection.RetryAfter);
            if (result.Problem == SpotifyReadProblem.Reconnect)
            {
                DisconnectIfCurrent(owner);
                return MissingAccount(SpotifyReadProblem.Reconnect);
            }
            lock (guard)
            {
                EnsureCurrent(owner, linked.Token);
                // Restore a valid current index only on a complete refresh. Partial failures
                // can add/update known rows but cannot infer removals or purge local data.
                if (result.Status == SpotifyReadStatus.Complete) { owner.Known.Clear(); owner.EditorialOwners.Clear(); }
                foreach (var row in rows) owner.Known[row.Id] = row;
                foreach (string id in editorial) owner.EditorialOwners.Add(id);
            }
            return new(account, result, SpotifyCollection<SpotifyTrackSlot>.NotRequested);
        }
        finally { serial.Release(); }
    }

    public async Task<SpotifyPlaylist> ReadPlaylistAsync(string id, CancellationToken ct = default)
    {
        ct.ThrowIfCancellationRequested();
        var (owner, account) = Current();
        if (account == null) throw new SpotifyLibraryException(IsConfigured
            ? SpotifyReadProblem.Reconnect : SpotifyReadProblem.NotConfigured);
        if (!ValidId(id)) throw new SpotifyLibraryException(SpotifyReadProblem.Unavailable);
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(owner.Stop.Token, ct);
        await serial.WaitAsync(linked.Token).ConfigureAwait(false);
        try
        {
            EnsureCurrent(owner, linked.Token);
            SpotifyPlaylist header;
            bool editorial;
            lock (guard)
            {
                EnsureCurrent(owner, linked.Token);
                if (!owner.Known.TryGetValue(id, out header!))
                    throw new SpotifyLibraryException(SpotifyReadProblem.Unavailable);
                if (owner.Token?.Scope.Contains(PlaylistRead) != true)
                    return header with { Tracks = Failed<SpotifyTrackSlot>(SpotifyReadProblem.MissingScope) };
                editorial = owner.EditorialOwners.Contains(id);
            }
            var items = await ReadPagesAsync(owner, "/v1/playlists/" + id + "/items", MaxPlaylistItems, ParseTrack,
                linked.Token).ConfigureAwait(false);
            EnsureCurrent(owner, linked.Token);
            if (items.Status == SpotifyReadStatus.Unavailable && items.Problem == SpotifyReadProblem.Unavailable && editorial)
                items = items with { Problem = SpotifyReadProblem.UnsupportedEditorial };
            if (items.Problem == SpotifyReadProblem.Reconnect)
            {
                DisconnectIfCurrent(owner);
                return header with { Tracks = Failed<SpotifyTrackSlot>(SpotifyReadProblem.Reconnect), AccountId = null };
            }
            // The endpoint doesn't pin a snapshot revision. This source is read-only;
            // a complete response is not a deletion contract or a promise about concurrent edits.
            return header with { Tracks = items };
        }
        finally { serial.Release(); }
    }

    private async Task<SpotifyCollection<T>> ReadPagesAsync<T>(Epoch owner, string path, int cap,
        Func<JsonElement, int, T> project, CancellationToken ct)
    {
        var result = new SpotifyPagedRead<T>(cap);
        using var budget = CancellationTokenSource.CreateLinkedTokenSource(ct);
        budget.CancelAfter(TimeSpan.FromSeconds(25));
        for (int request = 0; request < cap / PageSize && !result.IsFinished; request++)
        {
            ct.ThrowIfCancellationRequested();
            int offset = result.ExpectedOffset;
            string current = Api + path + "?limit=" + PageSize.ToString(CultureInfo.InvariantCulture) +
                "&offset=" + offset.ToString(CultureInfo.InvariantCulture);
            try
            {
                using var page = await GetAsync(owner, current, budget.Token).ConfigureAwait(false);
                var root = page.RootElement;
                if (!Int(root, "offset", out int echoed) || echoed != offset || !Int(root, "total", out int total) ||
                    !root.TryGetProperty("items", out var items) || items.ValueKind != JsonValueKind.Array ||
                    items.GetArrayLength() > PageSize || !root.TryGetProperty("next", out var next))
                    throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
                int? cursor = next.ValueKind == JsonValueKind.Null ? null : NextOffset(next, path);
                // Reject hostile/gapped/cyclic/empty cursors before constructing any subsequent URL.
                var rows = items.EnumerateArray().Select((item, index) => project(item, offset + index)).ToArray();
                if (!result.TryAppend(offset, total, rows, cursor)) break;
            }
            catch (SpotifyLibraryException e)
            {
                result.Fail(e.Problem, e.RetryAfter);
                break;
            }
            catch (OperationCanceledException) when (!ct.IsCancellationRequested)
            {
                result.Fail(SpotifyReadProblem.Network);
                break;
            }
        }
        ct.ThrowIfCancellationRequested();
        var collection = result.ToCollection();
        return result.IsFinished ? collection : collection with { Status = SpotifyReadStatus.Truncated };
    }

    private async Task<JsonDocument> GetAsync(Epoch owner, string url, CancellationToken ct)
    {
        // GET has no mutation and can be retried once after a definite 401/renewal.
        var grant = owner.Token ?? throw new SpotifyLibraryException(SpotifyReadProblem.Reconnect);
        bool renewed = time.GetUtcNow().AddSeconds(30) >= grant.Expires;
        if (renewed)
            grant = await RenewAsync(owner, grant, ct).ConfigureAwait(false);
        for (int attempt = 0; attempt < 2; attempt++)
        {
            if (!grant.Scope.Contains(PlaylistRead)) throw new SpotifyLibraryException(SpotifyReadProblem.MissingScope);
            try
            {
                return await AuthorizedGetAsync(url, grant, ct).ConfigureAwait(false);
            }
            catch (SpotifyLibraryException e) when (e.Problem == SpotifyReadProblem.Reconnect && !renewed && attempt == 0)
            {
                grant = await RenewAsync(owner, grant, ct).ConfigureAwait(false);
                renewed = true;
            }
        }
        throw new SpotifyLibraryException(SpotifyReadProblem.Reconnect);
    }

    private async Task<Grant> RenewAsync(Epoch owner, Grant previous, CancellationToken ct)
    {
        var grant = await ReadGrantAsync(new()
        {
            ["grant_type"] = "refresh_token", ["refresh_token"] = previous.Refresh
        }, previous, ct).ConfigureAwait(false);
        string account = await ReadAccountIdAsync(grant, ct).ConfigureAwait(false);
        lock (guard)
        {
            EnsureCurrent(owner, ct);
            if (owner.AccountId != account) throw new SpotifyLibraryException(SpotifyReadProblem.Reconnect);
            owner.Token = grant;
        }
        return grant;
    }

    private async Task<string> ReadAccountIdAsync(Grant grant, CancellationToken ct)
    {
        using var doc = await AuthorizedGetAsync(Api + "/v1/me", grant, ct).ConfigureAwait(false);
        string? id = String(doc.RootElement, "account_id");
        // The Personal API documents account_id as immutable; the legacy user id is not a linking key.
        return id is { Length: > 0 and <= 256 } && id.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_')
            ? id : throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
    }

    private async Task<Grant> ReadGrantAsync(Dictionary<string, string> data, Grant? previous, CancellationToken ct)
    {
        data["client_id"] = clientId!;
        using var request = new HttpRequestMessage(HttpMethod.Post, TokenUrl) { Content = new FormUrlEncodedContent(data) };
        using var doc = await ExchangeAsync(request, auth: true, ct).ConfigureAwait(false);
        var json = doc.RootElement;
        string? access = String(json, "access_token"), refresh = String(json, "refresh_token") ?? previous?.Refresh;
        string? type = String(json, "token_type"), scope = String(json, "scope");
        var granted = scope?.Split(' ', StringSplitOptions.RemoveEmptyEntries).ToHashSet(StringComparer.Ordinal) ??
            previous?.Scope;
        if (!string.Equals(type, "Bearer", StringComparison.OrdinalIgnoreCase) ||
            !ValidToken(access) || !ValidToken(refresh) || granted == null || !granted.IsSubsetOf(previous?.Scope ?? Requested) ||
            !Int(json, "expires_in", out int seconds) || seconds is <= 0 or > 86400)
            throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
        return new(access!, refresh!, granted, time.GetUtcNow().AddSeconds(seconds));
    }

    private async Task<JsonDocument> AuthorizedGetAsync(string url, Grant grant, CancellationToken ct)
    {
        using var request = new HttpRequestMessage(HttpMethod.Get, url);
        request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", grant.Access);
        return await ExchangeAsync(request, auth: false, ct).ConfigureAwait(false);
    }

    private async Task<JsonDocument> ExchangeAsync(HttpRequestMessage request, bool auth, CancellationToken ct)
    {
        ct.ThrowIfCancellationRequested();
        CheckCooldown();
        // Request builders are private. Independently fail closed if any future caller tries to bypass them.
        var dest = request.RequestUri!;
        bool token = auth && request.Method == HttpMethod.Post && dest.AbsoluteUri == TokenUrl;
        bool metadata = !auth && request.Method == HttpMethod.Get && dest.GetLeftPart(UriPartial.Authority) == Api &&
            dest.UserInfo.Length == 0 && dest.Fragment.Length == 0 && IsMetadataPath(dest.AbsolutePath);
        if (!token && !metadata) throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(ct);
        linked.CancelAfter(TimeSpan.FromSeconds(10));
        try
        {
            using var reply = await http!.SendAsync(request, HttpCompletionOption.ResponseHeadersRead, linked.Token)
                .ConfigureAwait(false);
            linked.Token.ThrowIfCancellationRequested();
            int code = (int)reply.StatusCode;
            if (code == 429)
            {
                DateTimeOffset now = time.GetUtcNow();
                var retry = reply.Headers.RetryAfter;
                TimeSpan delay = retry?.Delta ?? retry?.Date - now ?? TimeSpan.FromSeconds(30);
                var until = now + TimeSpan.FromTicks(Math.Min(Math.Max(delay.Ticks, TimeSpan.FromSeconds(1).Ticks),
                    (DateTimeOffset.MaxValue - now).Ticks));
                SpotifyReadProblem failure = SpotifyReadProblem.Busy;
                lock (guard) { blockedUntil = until; blockedReason = failure; }
                try
                {
                    using var body = await ReadObjectAsync(reply, linked.Token).ConfigureAwait(false);
                    if (String(Object(body.RootElement, "error"), "reason") == "QUOTA_EXCEEDED")
                        failure = SpotifyReadProblem.Quota;
                }
                catch (SpotifyLibraryException) { }
                catch (OperationCanceledException) when (!ct.IsCancellationRequested) { }
                ct.ThrowIfCancellationRequested();
                lock (guard) blockedReason = failure;
                throw new SpotifyLibraryException(failure, until);
            }
            if (code == 200) return await ReadObjectAsync(reply, linked.Token).ConfigureAwait(false);
            if (auth && code is 400 or 401)
            {
                using var body = await ReadObjectAsync(reply, linked.Token).ConfigureAwait(false);
                throw new SpotifyLibraryException(String(body.RootElement, "error") switch
                {
                    "invalid_grant" => SpotifyReadProblem.Reconnect, "invalid_client" => SpotifyReadProblem.NotConfigured,
                    _ => SpotifyReadProblem.InvalidResponse
                });
            }
            throw new SpotifyLibraryException(code switch
            {
                401 => SpotifyReadProblem.Reconnect, 403 => SpotifyReadProblem.Restricted,
                404 => SpotifyReadProblem.Unavailable, >= 500 => SpotifyReadProblem.Network,
                _ => SpotifyReadProblem.InvalidResponse
            });
        }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested)
        { throw new SpotifyLibraryException(SpotifyReadProblem.Network); }
        catch (HttpRequestException) { ct.ThrowIfCancellationRequested(); throw new SpotifyLibraryException(SpotifyReadProblem.Network); }
        catch (IOException) { ct.ThrowIfCancellationRequested(); throw new SpotifyLibraryException(SpotifyReadProblem.Network); }
    }

    private static async Task<JsonDocument> ReadObjectAsync(HttpResponseMessage response, CancellationToken ct)
    {
        if (response.Content.Headers.ContentLength > MaxResponseBytes)
            throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
        await using var source = await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
        using var bytes = new MemoryStream();
        byte[] pooled = ArrayPool<byte>.Shared.Rent(16 * 1024);
        try
        {
            while (true)
            {
                int count = await source.ReadAsync(pooled.AsMemory(), ct).ConfigureAwait(false);
                if (count == 0) break;
                if (bytes.Length + count > MaxResponseBytes)
                    throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
                bytes.Write(pooled, 0, count);
            }
            ct.ThrowIfCancellationRequested();
            byte[] payload = bytes.ToArray();
            try
            {
                StrictUtf8.GetCharCount(payload);
                var json = JsonDocument.Parse(payload, new JsonDocumentOptions { MaxDepth = 24 });
                if (json.RootElement.ValueKind == JsonValueKind.Object)
                {
                    var keys = new HashSet<string>(StringComparer.Ordinal);
                    if (json.RootElement.EnumerateObject().All(p => keys.Add(p.Name))) return json;
                }
                json.Dispose();
            }
            catch (JsonException) { }
            catch (DecoderFallbackException) { }
            throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
        }
        finally { ArrayPool<byte>.Shared.Return(pooled, clearArray: true); }
    }

    internal void Disconnect() => DisconnectIfCurrent(null);
    private void DisconnectIfCurrent(Epoch? expected)
    {
        Epoch? previous = null;
        lock (guard)
        {
            if (expected != null && !ReferenceEquals(expected, epoch)) return;
            previous = epoch;
            epoch = new Epoch();
            previous.Token = null;
            previous.AccountId = null;
            previous.Known.Clear();
            previous.EditorialOwners.Clear();
        }
        previous.Stop.Cancel();
    }
    public void Dispose()
    {
        lock (guard) { if (disposed) return; disposed = true; }
        Disconnect();
        http?.Dispose();
    }

    private (Epoch, string?) Current() { lock (guard) return (epoch, epoch.AccountId); }
    private void EnsureCurrent(Epoch owner, CancellationToken ct)
    {
        ct.ThrowIfCancellationRequested();
        lock (guard)
        {
            if (!ReferenceEquals(epoch, owner) || disposed) throw new OperationCanceledException();
        }
    }
    private void CheckCooldown()
    {
        lock (guard)
        {
            if (time.GetUtcNow() < blockedUntil) throw new SpotifyLibraryException(blockedReason, blockedUntil);
        }
    }

    private static bool ValidToken(string? value) => value is { Length: > 0 and <= 8192 } &&
        value.All(c => c is >= '!' and < '\x7f');
    private static SpotifyCollection<T> Failed<T>(SpotifyReadProblem problem) =>
        new(SpotifyReadStatus.Unavailable, [], null, problem);
    private static SpotifyLibrarySnapshot MissingAccount(SpotifyReadProblem problem) =>
        new("", Failed<SpotifyPlaylist>(problem), SpotifyCollection<SpotifyTrackSlot>.NotRequested, problem);
}
