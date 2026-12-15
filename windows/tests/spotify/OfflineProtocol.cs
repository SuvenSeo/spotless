using System.Collections.Concurrent;
using System.Globalization;
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

internal static class OfflineProtocol
{
    internal const string RequestedScopes = "playlist-read-private playlist-read-collaborative";
    internal const string ClientId = "0FF11CE0000000000000000000000000";
    internal const string Code = "test-only-no-real-authorization";
    internal const string AccountA = "test-only-owner-a";
    internal const string AccountB = "test-only-owner-b";
    internal const string SecretA = "fake-token-a-never-persist";
    internal const string SecretB = "fake-token-b-never-persist";
    internal const string Rotated = "fake-rotated-a-never-persist";
    internal const string RefreshA = "fake-refresh-a-never-persist";
    internal const string RefreshB = "fake-refresh-b-never-persist";
    internal const string PrivateName = "SYNTHETIC PRIVATE SESSION A 千と தமிழ் एक";
    internal const string BPrivateName = "SYNTHETIC PRIVATE SESSION B";
    internal const string Me = "/v1/me";
    internal const string MyPlaylists = "/v1/me/playlists";
    internal const string Token = "/api/token";
    internal static string Playlist(int n) => "Pl" + n.ToString("D20", CultureInfo.InvariantCulture);
    internal static string Track(int n) => "Tr" + n.ToString("D20", CultureInfo.InvariantCulture);
    internal static string Detail(string playlist) => $"/v1/playlists/{playlist}/items";
    internal static string Info(string playlist) => $"/v1/playlists/{playlist}";

    internal static Dictionary<string, string> Form(string query)
    {
        var fields = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (var pair in query.TrimStart('?').Split('&', StringSplitOptions.RemoveEmptyEntries))
        {
            var parts = pair.Split('=', 2);
            if (parts.Length != 2 || !fields.TryAdd(WebUtility.UrlDecode(parts[0]), WebUtility.UrlDecode(parts[1])))
                throw new InvalidOperationException("Malformed or duplicate encoded field.");
        }
        return fields;
    }

    internal static string Challenge(string verifier) =>
        Convert.ToBase64String(SHA256.HashData(Encoding.ASCII.GetBytes(verifier)))
            .TrimEnd('=').Replace('+', '-').Replace('/', '_');

    internal static HttpResponseMessage Json(object data, HttpStatusCode code = HttpStatusCode.OK) =>
        new(code) { Content = new StringContent(JsonSerializer.Serialize(data), Encoding.UTF8, "application/json") };

    internal static HttpResponseMessage Error(HttpStatusCode code, int? retryAfter = null, string? reason = null)
    {
        var response = Json(new { error = new { status = (int)code, reason, message = SensitiveError } }, code);
        if (retryAfter is { } seconds)
            response.Headers.Add("Retry-After", seconds.ToString(CultureInfo.InvariantCulture));
        return response;
    }

    // Deliberately sensitive-looking, test-only marker. Never write this to an app diagnostic.
    internal const string SensitiveError = "secret-error-body-never-retain";

    internal static HttpResponseMessage Grant(string token = SecretA, string? refresh = RefreshA, int seconds = 3600,
        string? scopes = RequestedScopes)
    {
        var data = new Dictionary<string, object?>
        {
            ["access_token"] = token, ["token_type"] = "Bearer", ["expires_in"] = seconds
        };
        if (refresh != null) data["refresh_token"] = refresh;
        if (scopes != null) data["scope"] = scopes;
        return Json(data);
    }

    internal static HttpResponseMessage Profile(string account = AccountA) =>
        Json(new
        {
            account_id = account, id = "changing-legacy-name", type = "user",
            display_name = "Not an account identifier",
            email = "must-not-be-retained@invalid.test", country = "LK", product = "premium"
        });

    internal static object Card(int n, string? label = null, string owner = AccountA, string snapshot = "s0",
        int total = 0, bool? publicPlaylist = false)
    {
        var id = Playlist(n);
        return new
        {
            id, name = label ?? $"Fixture {n:D4}", @public = publicPlaylist, type = "playlist",
            collaborative = n == 3, owner = new { id = owner, display_name = "Fixture owner" },
            snapshot_id = snapshot, uri = $"spotify:playlist:{id}", href = "https://api.spotify.com" + Info(id),
            external_urls = new { spotify = "https://open.spotify.com/playlist/" + id },
            images = Array.Empty<object>(), items = new { href = "https://api.spotify.com" + Detail(id), total }
        };
    }

    internal static object Song(int idNumber, string name, bool legacy = false, bool restricted = false)
    {
        var id = Track(idNumber);
        var item = new
        {
            id, type = "track", name, uri = "spotify:track:" + id, is_local = false,
            is_playable = !restricted, restrictions = restricted ? new { reason = "fixture-unknown-reason" } : null,
            album = new { name = "Original 2026", images = Array.Empty<object>() },
            duration_ms = 123_456, artists = new[] { new { name = "Fictional Artist" } },
            external_urls = new { spotify = "https://open.spotify.com/track/" + id }
        };
        return legacy ? new { is_local = false, track = item } : new { is_local = false, item };
    }

    internal static object Removed() => new { is_local = false, item = (object?)null, track = (object?)null };

    internal static object LocalFile() => new
    {
        is_local = true,
        item = new
        {
            id = (string?)null, type = "track", uri = "spotify:local:Fixture:Unknown:Audio:17",
            name = "User-local in Spotify, not a PC path", href = (string?)null,
            artists = new[] { new { name = "No catalog artist" } }, duration_ms = 17_000,
            album = new { name = "Local album", images = Array.Empty<string>() },
            is_local = true, external_urls = new { }
        }
    };

    internal static object Unsupported() => new { is_local = false, item = new { type = "future-type", name = "Unsupported fixture" } };

    internal static HttpResponseMessage Page(string path, int offset, int total, IReadOnlyList<object?> items,
        string? nextOverride = null, int? responseLimit = null)
    {
        var limit = responseLimit ?? (path == MyPlaylists ? 50 : 100);
        var after = offset + items.Count;
        string? next = nextOverride ?? (after < total ? $"https://api.spotify.com{path}?offset={after}&limit={limit}" : null);
        return Json(new
        {
            href = $"https://api.spotify.com{path}?offset={offset}&limit={limit}", limit, offset,
            previous = offset == 0 ? null : $"https://api.spotify.com{path}?offset=0&limit={limit}", total, next, items
        });
    }
}

internal enum CallbackKind { Approve, Reject, WrongState, Duplicate, Cancel }

internal sealed class TestBrowser(CallbackKind kind = CallbackKind.Approve)
{
    private readonly object _gate = new();
    private int _count;
    internal int Count => Volatile.Read(ref _count);
    internal string? VerifierChallenge { get; private set; }
    internal string? Redirect { get; private set; }
    internal string? Problem { get; private set; }

    // This is a string-only stand-in for the official browser. No process or socket.
    internal Task<string?> Accept(Uri uri, CancellationToken ct)
    {
        lock (_gate)
        {
            Interlocked.Increment(ref _count);
            try
            {
                if (!uri.IsAbsoluteUri || uri.Scheme != "https" || uri.IdnHost != "accounts.spotify.com" ||
                    !uri.IsDefaultPort || uri.UserInfo.Length != 0 || uri.AbsolutePath != "/authorize" || uri.Fragment.Length != 0)
                    throw new InvalidOperationException("Authorization must target the official Spotify page.");
                var fields = OfflineProtocol.Form(uri.Query);
                if (!fields.TryGetValue("scope", out var granted) ||
                    !granted.Split(' ', StringSplitOptions.RemoveEmptyEntries).Order(StringComparer.Ordinal)
                        .SequenceEqual(OfflineProtocol.RequestedScopes.Split(' ').Order(StringComparer.Ordinal)))
                    throw new InvalidOperationException("Authorization must request exactly the two playlist read scopes.");
                if (fields.GetValueOrDefault("response_type") != "code" || fields.GetValueOrDefault("client_id") != OfflineProtocol.ClientId ||
                    fields.GetValueOrDefault("code_challenge_method") != "S256" || fields.ContainsKey("client_secret"))
                    throw new InvalidOperationException("Authorization must use public-client S256 PKCE.");
                VerifierChallenge = fields["code_challenge"];
                Redirect = fields["redirect_uri"];
                var redirect = new Uri(Redirect);
                if (redirect.Scheme != "http" || redirect.Host != "127.0.0.1" || redirect.Port is < 1024 or > 65535 ||
                    redirect.AbsolutePath != "/callback" || redirect.Query.Length != 0 || redirect.Fragment.Length != 0 ||
                    VerifierChallenge.Length != 43 ||
                    !VerifierChallenge.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_') || fields["state"].Length < 24)
                    throw new InvalidOperationException("Authorization must provide an exact IPv4 loopback callback and nontrivial PKCE.");
                ct.ThrowIfCancellationRequested();
                var state = Uri.EscapeDataString(fields["state"]);
                var code = Uri.EscapeDataString(OfflineProtocol.Code);
                return Task.FromResult(kind switch
                {
                    CallbackKind.Approve => $"{Redirect}?code={code}&state={state}",
                    CallbackKind.Reject => $"{Redirect}?error=access_denied&state={state}",
                    CallbackKind.WrongState => $"{Redirect}?code={code}&state=wrong-{state}",
                    CallbackKind.Duplicate => $"{Redirect}?code={code}&state={state}&state={state}",
                    _ => null
                });
            }
            catch (Exception ex) when (ex is not OperationCanceledException)
            {
                Problem = ex.Message;
                throw;
            }
        }
    }
}

internal sealed record Call(string Method, string Path, int Offset, int Limit, string TokenKind, string? GrantType);

/// <summary>Sealed in-process handler. There is no downstream transport to contact a host.</summary>
internal sealed class ScriptedHttp(TestBrowser browser) : HttpMessageHandler
{
    internal Func<Call, CancellationToken, Task<HttpResponseMessage>>? Response { get; set; }
    internal Call[] Calls => _calls.ToArray();
    internal string[] Problems => _problems.ToArray();
    private readonly ConcurrentQueue<Call> _calls = new();
    private readonly ConcurrentQueue<string> _problems = new();

    protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken ct)
    {
        var target = request.RequestUri;
        if (target is null || !target.IsAbsoluteUri || target.Scheme != "https" || !target.IsDefaultPort ||
            target.UserInfo.Length != 0 || target.Fragment.Length != 0 || request.Headers.Contains("Cookie") ||
            request.Headers.Contains("Client-Token"))
            return Fail("Request outside the official TLS surface or with private headers.");

        Call call;
        if (target.IdnHost == "accounts.spotify.com" && target.AbsolutePath == OfflineProtocol.Token &&
            request.Method == HttpMethod.Post && target.Query.Length == 0)
        {
            if (request.Headers.Authorization != null || request.Content?.Headers.ContentType?.MediaType !=
                "application/x-www-form-urlencoded")
                return Fail("No Basic credentials or private token headers should leave a public client.");
            var form = OfflineProtocol.Form(await request.Content.ReadAsStringAsync(ct));
            var kind = form.GetValueOrDefault("grant_type");
            if (form.GetValueOrDefault("client_id") != OfflineProtocol.ClientId || form.ContainsKey("client_secret"))
                return Fail("PKCE token exchange must use only the test client ID, not credentials.");
            if (kind == "authorization_code")
            {
                var verifier = form.GetValueOrDefault("code_verifier");
                if (form.Count != 5 || verifier is null || verifier.Length is < 43 or > 128 ||
                    OfflineProtocol.Challenge(verifier) != browser.VerifierChallenge ||
                    form.GetValueOrDefault("redirect_uri") != browser.Redirect ||
                    form.GetValueOrDefault("code") != OfflineProtocol.Code)
                    return Fail("Code exchange does not match the consent's S256 proof and exact callback.");
            }
            else if (kind != "refresh_token" || form.Count != 3 ||
                form.GetValueOrDefault("refresh_token") is not (OfflineProtocol.RefreshA or OfflineProtocol.RefreshB))
            {
                return Fail("Only documented code exchange and refresh are allowed.");
            }
            call = new Call("POST", target.AbsolutePath, 0, 0, "none", kind);
        }
        else if (target.IdnHost == "api.spotify.com" && request.Method == HttpMethod.Get &&
            IsReadPath(target.AbsolutePath) && request.Content == null)
        {
            var auth = request.Headers.Authorization;
            var token = auth?.Parameter switch
            {
                OfflineProtocol.SecretA => "A", OfflineProtocol.SecretB => "B",
                OfflineProtocol.Rotated => "A rotated", _ => "unknown"
            };
            if (auth?.Scheme != "Bearer" || token == "unknown") return Fail("Invalid bearer for authorized fixture.");
            var query = OfflineProtocol.Form(target.Query);
            if (query.Keys.Any(k => k is not ("limit" or "offset" or "fields" or "market" or "additional_types")))
                return Fail("Unexpected query field on playlist read.");
            if (!int.TryParse(query.GetValueOrDefault("offset") ?? "0", out int offset) || offset < 0 ||
                !int.TryParse(query.GetValueOrDefault("limit") ?? (target.AbsolutePath == OfflineProtocol.MyPlaylists ? "20" : "100"),
                    out int limit) || limit < 1 || limit > (target.AbsolutePath == OfflineProtocol.MyPlaylists ? 50 : 100))
                return Fail("Invalid playlist read pagination.");
            call = new Call("GET", target.AbsolutePath, offset, limit, token, null);
        }
        else
        {
            return Fail("Non-playlist, write, non-Spotify or private endpoint attempted.");
        }

        _calls.Enqueue(call);
        if (Response is { } scripted) return await scripted(call, ct);
        return Standard(call);
    }

    private static bool IsReadPath(string path)
    {
        if (path is OfflineProtocol.Me or OfflineProtocol.MyPlaylists)
            return true;
        var fields = path.Split('/');
        return fields.Length is 4 or 5 && fields[0] == "" &&
            fields[1] == "v1" && fields[2] == "playlists" &&
            fields[3].Length == 22 && fields[3].All(char.IsAsciiLetterOrDigit) &&
            (fields.Length == 4 || fields[4] == "items");
    }

    internal static HttpResponseMessage Standard(Call call) => call.Path switch
    {
        OfflineProtocol.Token => OfflineProtocol.Grant(),
        OfflineProtocol.Me => OfflineProtocol.Profile(),
        OfflineProtocol.MyPlaylists => OfflineProtocol.Page(OfflineProtocol.MyPlaylists, 0, 1,
            [OfflineProtocol.Card(1, OfflineProtocol.PrivateName, total: 1)]),
        _ when call.Path == OfflineProtocol.Detail(OfflineProtocol.Playlist(1)) =>
            OfflineProtocol.Page(call.Path, 0, 1, [OfflineProtocol.Song(1, "Fictional song")]),
        _ when call.Path == OfflineProtocol.Info(OfflineProtocol.Playlist(1)) =>
            OfflineProtocol.Json(OfflineProtocol.Card(1, OfflineProtocol.PrivateName, total: 1)),
        _ => OfflineProtocol.Error(HttpStatusCode.NotFound)
    };

    private HttpResponseMessage Fail(string problem)
    {
        _problems.Enqueue(problem);
        throw new InvalidOperationException(problem);
    }
}

internal sealed class TestClock : TimeProvider
{
    internal static readonly DateTimeOffset Base = new(2026, 12, 15, 0, 0, 0, TimeSpan.Zero);
    private long _ticks;
    public override DateTimeOffset GetUtcNow() => Base.AddTicks(Interlocked.Read(ref _ticks));
    public override long GetTimestamp() => Interlocked.Read(ref _ticks);
    public override long TimestampFrequency => TimeSpan.TicksPerSecond;
    internal void Advance(TimeSpan span) => Interlocked.Add(ref _ticks, span.Ticks);
}
