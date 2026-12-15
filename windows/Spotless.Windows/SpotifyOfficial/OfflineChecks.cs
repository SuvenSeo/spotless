#if SPOTIFY_OFFICIAL_OFFLINE
using System.Net;
using System.Net.Http.Headers;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Spotless.Core;

namespace Spotless.Windows.SpotifyOfficial;

internal static partial class OfflineChecks
{
    private const string App = "SyntheticIdentifier", Owner = "OpaqueAccount123", Api = "https://api.spotify.com";
    private const string Index = Api + "/v1/me/playlists", Me = Api + "/v1/me", Token = "https://accounts.spotify.com/api/token";
    private static readonly string[] Granted = SpotifyAuthorization.RequestedScopes.Split(' ');
    private static int checks;

    private static string Id(int n) => n.ToString("D22");
    private static string Items(int n) => Api + "/v1/playlists/" + Id(n) + "/items";
    private static string Page(string baseUrl, int offset = 0) => baseUrl + "?limit=50&offset=" + offset;
    private static void Check(bool ok, string name)
    {
        if (!ok) throw new InvalidOperationException("Fixture assertion failed: " + name);
        checks++;
    }
    private sealed class FakeClock : TimeProvider
    {
        internal DateTimeOffset Now = new(2026, 12, 15, 7, 0, 0, TimeSpan.Zero);
        public override DateTimeOffset GetUtcNow() => Now;
    }
    private sealed class Wire : HttpMessageHandler
    {
        private readonly Queue<Func<HttpRequestMessage, CancellationToken, Task<HttpResponseMessage>>> steps = new();
        internal int Requests { get; private set; }
        internal void Add(string expected, HttpResponseMessage reply, string? token = "fake-access") =>
            Add(async (req, _) =>
            {
                Check(req.Method == HttpMethod.Get && req.RequestUri!.AbsoluteUri == expected &&
                    req.Headers.Authorization?.ToString() == "Bearer " + token, "allowlisted authenticated read");
                return await Task.FromResult(reply);
            });
        internal void Add(Func<HttpRequestMessage, CancellationToken, Task<HttpResponseMessage>> next) => steps.Enqueue(next);
        internal void Empty() => Check(steps.Count == 0, "consumed every expected request");
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken ct)
        {
            Requests++;
            Check(steps.Count != 0, "no unscripted call");
            return steps.Dequeue()(request, ct);
        }
    }

    private static HttpResponseMessage Json(object body, HttpStatusCode status = HttpStatusCode.OK) => new(status)
    { Content = new StringContent(JsonSerializer.Serialize(body), Encoding.UTF8, "application/json") };
    private static object Header(int n, bool editorial = false) => new
    {
        id = Id(n), name = "Library mix " + n, owner = new { id = editorial ? "spotify" : "synthetic_user", display_name = "Test owner" },
        snapshot_id = "fake-snapshot", items = new { total = 9 },
        images = new[] { new { url = "https://i.scdn.co.evil.invalid/image/no" }, new { url = "https://i.scdn.co/image/synthetic" } },
        external_urls = new { spotify = "https://open.spotify.com.evil.invalid/playlist/no" }
    };
    private static object Track(int n, bool restricted = false, string type = "track") => new
    {
        type, id = Id(n), name = "Original unit test " + n, is_playable = !restricted,
        album = new
        {
            id=Id(765),name = "Fixture album",
            images=new[]
            {
                new {url="https://i.scdn.co/image/fixture-large",width=640,height=640},
                new {url="https://i.scdn.co.evil.invalid/image/fixture-evil",width=180,height=180},
                new {url="https://mosaic.scdn.co/300/fixture-medium",width=300,height=300}
            }
        }, artists = new[] { new { name = "Fixture artist" } },
        duration_ms = 10432
    };
    private static HttpResponseMessage Paged(int offset, int total, string? next, object?[] items) =>
        Json(new { offset, total, next, items });
    private static Dictionary<string, string> Query(string query) =>
        query.TrimStart('?').Split('&').Select(s => s.Split('=', 2))
            .ToDictionary(p => WebUtility.UrlDecode(p[0]), p => WebUtility.UrlDecode(p[1]));
    private static async Task FailAsync(SpotifyReadProblem wanted, Func<Task> execute)
    {
        try { await execute(); }
        catch (SpotifyLibraryException e)
        {
            Check(e.Problem == wanted && e.Message == wanted.ToString(), "redacted " + wanted);
            return;
        }
        throw new InvalidOperationException("Expected " + wanted);
    }
    private static async Task Main()
    {
        using (var none = SpotifyPlaylistClient.CreateUnconfigured())
        {
            Check(!none.IsConfigured && !none.IsConnected && none.AccountId == null && !none.IsInAppPlaybackAuthorized, "shipped gate");
            await FailAsync(SpotifyReadProblem.NotConfigured, () => none.ConnectAsync());
            Check((await none.ReadAsync()).Problem == SpotifyReadProblem.NotConfigured, "no default sync");
        }
        using (var noGrant = SpotifyPlaylistClient.CreateAuthorized(new(App)))
            Check(!noGrant.IsConfigured, "client id is not authorization");
        var auth = new SpotifyAuthorization(App, 50325);
        var q = Query(auth.BrowserUri.Query);
        var unique = Query(new SpotifyAuthorization(App, 50325).BrowserUri.Query);
        string state = q["state"], codePath = "/callback?code=abc%2B%3D&state=" + state;
        byte[] Headers(string path, string host, string method = "GET") =>
            Encoding.ASCII.GetBytes(method + " " + path + " HTTP/1.1\r\nHost: " + host);
        Check(SpotifyBrowserPrompt.TryRouteHeaders(Headers(codePath, "127.0.0.1:50325"), 50325, out string? routed) &&
            routed == auth.RedirectUri + "?code=abc%2B%3D&state=" + state, "exact browser socket envelope");
        foreach (var (path, host, method) in new[] {
            (codePath, "localhost:50325", "GET"), (codePath, "127.0.0.1.evil.invalid:50325", "GET"),
            (codePath, "127.0.0.1:50324", "GET"), (codePath + "#x", "example.invalid", "GET"),
            ("http://127.0.0.1:50325" + codePath, "127.0.0.1:50325", "GET"),
            (codePath, "127.0.0.1:50325\r\nHost: 127.0.0.1:50325", "GET"),
            (codePath, "127.0.0.1:50325\r\nTransfer-Encoding: chunked", "GET"),
            (codePath, "127.0.0.1:50325", "POST"), ("/favicon.ico", "127.0.0.1:50325", "GET")
        })
            Check(!SpotifyBrowserPrompt.TryRouteHeaders(Headers(path, host, method), 50325, out _), "rejected callback routing");
        Check(!auth.TryAccept(routed!.Replace(state, unique["state"]), out _, out _) &&
            !auth.TryAccept(routed + "&code=duplicate", out _, out _) &&
            !auth.TryAccept(routed + "&error=also", out _, out _) &&
            !auth.TryAccept(routed + "#fragment", out _, out _) &&
            auth.TryAccept(routed, out var exact, out bool denied) && exact == "abc+=" && !denied &&
            !auth.TryAccept(routed, out _, out _), "state, coding and one-time replay barrier");

        var time = new FakeClock();
        var wire = new Wire();
        Dictionary<string, string> authorizeFields = new();
        Task<string?> Authorize(Uri uri, CancellationToken _)
        {
            authorizeFields = Query(uri.Query);
            Check(uri.GetLeftPart(UriPartial.Path) == "https://accounts.spotify.com/authorize" &&
                authorizeFields["scope"].Split(' ').SequenceEqual(Granted) &&
                authorizeFields["code_challenge_method"] == "S256" && !authorizeFields.ContainsKey("code_verifier") &&
                authorizeFields["redirect_uri"].StartsWith("http://127.0.0.1:"), "browser uses minimal scopes and challenge");
            return Task.FromResult<string?>(authorizeFields["redirect_uri"] + "?code=fixture&state=" + authorizeFields["state"]);
        }
        void InitialGrant(string scopes = SpotifyAuthorization.RequestedScopes, string account = Owner)
        {
            wire.Add(async (req, ct) =>
            {
                var fields = Query(await req.Content!.ReadAsStringAsync(ct));
                Check(req.RequestUri!.AbsoluteUri == Token && req.Method == HttpMethod.Post &&
                    req.Headers.Authorization == null && fields["client_id"] == App && !fields.ContainsKey("client_secret") &&
                    fields["grant_type"] == "authorization_code" && fields["code"] == "fixture" &&
                    fields["redirect_uri"] == authorizeFields["redirect_uri"], "secret-free OAuth grant");
                var bytes = SHA256.HashData(Encoding.ASCII.GetBytes(fields["code_verifier"]));
                Check(Convert.ToBase64String(bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_') ==
                    authorizeFields["code_challenge"], "verifier matches S256");
                return Json(new { access_token = "fake-access", refresh_token = "fake-refresh", token_type = "Bearer",
                    expires_in = 3600, scope = scopes });
            });
            wire.Add(Me, Json(new { account_id = account, id = "legacy-dont-use" }));
        }
        using var client = SpotifyPlaylistClient.CreateForTests(App, wire, Authorize, time);
        InitialGrant();
        await client.ConnectAsync();
        Check(client.AccountId == Owner && !client.IsInAppPlaybackAuthorized, "immutable id, no playback entitlement");

        wire.Add(Page(Index), Paged(0, 52, Page(Index, 50), Enumerable.Range(0, 50).Select(i => Header(i, i == 2)).ToArray()));
        wire.Add(Page(Index, 50), Paged(50, 52, null, new[] { Header(50), Header(51) }));
        var library = await client.ReadAsync();
        Check(library.AccountId == Owner && library.SavedTracks.Status == SpotifyReadStatus.NotRequested &&
            library.Playlists.Status == SpotifyReadStatus.Complete && library.Playlists.Items.Count == 52, "ordered multi-page index");
        var first = library.Playlists.Items[0];
        Check(first.SpotifyLink!.Host == "open.spotify.com" && first.Artwork!.Host == "i.scdn.co" &&
            first.Tracks.Total == 9 && first.Tracks.Status == SpotifyReadStatus.NotRequested, "safe attribution and lazy model");
        await FailAsync(SpotifyReadProblem.Unavailable, () => client.ReadPlaylistAsync("../../anything"));
        await FailAsync(SpotifyReadProblem.Unavailable, () => client.ReadPlaylistAsync(Id(222)));

        wire.Add(Page(Items(0)), Paged(0, 8, null, new object?[]
        {
            new { item = Track(7) }, null, new { item = (object?)null, track = Track(8) }, new { track = Track(7) },
            new { item = Track(8, restricted: true) }, new { item = Track(9, type: "episode") },
            new { is_local = true, item = new { type = "track", name = "Local source" } }, new { unrelated = true }
        }));
        var loaded = await client.ReadPlaylistAsync(Id(0));
        Check(loaded.Tracks.Items[0] is {Album:"Fixture album",AlbumArtwork.AbsoluteUri:"https://mosaic.scdn.co/300/fixture-medium"} &&
            loaded.Tracks.Items[0].AlbumId==Id(765) &&
            loaded.Tracks.Items[4].AlbumArtwork==null && loaded.Tracks.Items[4].AlbumId==null,
            "right-sized official art from same album and no artwork fetch capability for restricted tracks");
        var expected = new[] { SpotifyItemStatus.Listed, SpotifyItemStatus.Unavailable, SpotifyItemStatus.Unavailable,
            SpotifyItemStatus.Listed, SpotifyItemStatus.Restricted, SpotifyItemStatus.Unsupported, SpotifyItemStatus.LocalFile,
            SpotifyItemStatus.Unknown };
        Check(loaded.AccountId == Owner && loaded.Tracks.Status == SpotifyReadStatus.Complete &&
            loaded.Tracks.Items.Select(x => x.Position).SequenceEqual(Enumerable.Range(0, 8)) &&
            loaded.Tracks.Items.Select(x => x.Status).SequenceEqual(expected) &&
            loaded.Tracks.Items[0].Id == loaded.Tracks.Items[3].Id, "raw order, duplicates and aliases");
        wire.Add(Page(Items(2)), new(HttpStatusCode.NotFound));
        Check((await client.ReadPlaylistAsync(Id(2))).Tracks.Problem == SpotifyReadProblem.UnsupportedEditorial, "editorial 404");
        wire.Add(Page(Items(3)), new(HttpStatusCode.Forbidden));
        Check((await client.ReadPlaylistAsync(Id(3))).Tracks.Problem == SpotifyReadProblem.Restricted, "resource 403");
        wire.Add(Page(Index), Paged(0, 52, "https://api.spotify.com.bad.invalid/v1/me/playlists?limit=50&offset=50",
            Enumerable.Range(0, 50).Select(i => Header(i)).ToArray()));
        Check((await client.ReadAsync()).Playlists.Problem == SpotifyReadProblem.InvalidResponse, "never follow hostile cursor");
        wire.Add(Page(Index), Paged(0, 52, Page(Index, 50), Enumerable.Range(0, 50).Select(i => Header(i)).ToArray()));
        wire.Add(Page(Index, 50), new(HttpStatusCode.ServiceUnavailable));
        var partial = (await client.ReadAsync()).Playlists;
        Check(partial.Status == SpotifyReadStatus.Partial && partial.Items.Count == 50 && partial.Problem == SpotifyReadProblem.Network,
            "keep successful pages after server failure");

        var throttle = Json(new { error = new { reason = "QUOTA_EXCEEDED" } }, HttpStatusCode.TooManyRequests);
        throttle.Headers.RetryAfter = new RetryConditionHeaderValue(TimeSpan.FromMinutes(2));
        wire.Add(Page(Index), throttle);
        var quota = (await client.ReadAsync()).Playlists;
        Check(quota.Problem == SpotifyReadProblem.Quota && quota.RetryAfter == time.Now.AddMinutes(2), "report quota deadline");
        int sent = wire.Requests;
        Check((await client.ReadAsync()).Playlists.Problem == SpotifyReadProblem.Quota && wire.Requests == sent, "no early retry");
        time.Now = time.Now.AddMinutes(2);
        wire.Add(Page(Index), Paged(0, 1, null, new[] { Header(0) }));
        Check((await client.ReadAsync()).Playlists.Status == SpotifyReadStatus.Complete, "recover when retry deadline passes");

        time.Now = time.Now.AddHours(1);
        wire.Add(async (req, ct) =>
        {
            var fields = Query(await req.Content!.ReadAsStringAsync(ct));
            Check(req.RequestUri!.AbsoluteUri == Token && req.Headers.Authorization == null &&
                fields["grant_type"] == "refresh_token" && fields["refresh_token"] == "fake-refresh" &&
                fields["client_id"] == App, "refresh confirmed, no secret");
            return Json(new { access_token = "fake-new", token_type = "Bearer", expires_in = 3600 });
        });
        wire.Add(Me, Json(new { account_id = "DifferentAccount" }), "fake-new");
        Check((await client.ReadAsync()).Problem == SpotifyReadProblem.Reconnect && !client.IsConnected, "wrong-owner refresh rejected");
        wire.Empty();
        await CheckSpotifyArtworkAsync();

        InitialGrant(scopes: "playlist-read-collaborative");
        await client.ConnectAsync();
        Check((await client.ReadAsync()).Playlists.Problem == SpotifyReadProblem.MissingScope, "no fetch without a grant");
        client.Disconnect();
        Check(client.AccountId == null && (await client.ReadAsync()).Problem == SpotifyReadProblem.Reconnect, "disconnect clears identity");

        using var stale = SpotifyPlaylistClient.CreateForTests(App, wire, Authorize, time);
        InitialGrant();
        await stale.ConnectAsync();
        int baseline = wire.Requests;
        var pendingReply = new TaskCompletionSource<HttpResponseMessage>(TaskCreationOptions.RunContinuationsAsynchronously);
        wire.Add((_, _) => pendingReply.Task);
        var pending = stale.ReadAsync();
        Check(wire.Requests == baseline + 1, "pending synthetic transport");
        stale.Disconnect();
        pendingReply.SetResult(Paged(0, 1, null, new[] { Header(0) }));
        try { await pending; throw new InvalidOperationException("Stale sync published after disconnect."); }
        catch (OperationCanceledException) { Check(true, "stale sync invalidated"); }

        using var deniedClient = SpotifyPlaylistClient.CreateForTests(App, wire, (uri, ct) =>
        {
            var fields = Query(uri.Query);
            return Task.FromResult<string?>(fields["redirect_uri"] + "?error=access_denied&state=" + fields["state"]);
        }, time);
        await FailAsync(SpotifyReadProblem.Denied, () => deniedClient.ConnectAsync());
        using var limits = SpotifyPlaylistClient.CreateForTests(App, wire, Authorize, time);
        InitialGrant();
        await limits.ConnectAsync();
        for (int i = 0; i < 1_000; i += 50)
            wire.Add(Page(Index, i), Paged(i, 1_050, Page(Index, i + 50), Enumerable.Range(i, 50).Select(n => Header(n)).ToArray()));
        var capped = (await limits.ReadAsync()).Playlists;
        Check(capped.Status == SpotifyReadStatus.Truncated && capped.Items.Count == 1_000 && capped.Total == 1_050,
            "intentional cap isn't an empty or complete read");
        wire.Add(Page(Index), Paged(0, 51, Page(Index, 50), Enumerable.Range(0, 50).Select(i => Header(i)).ToArray()));
        wire.Add(Page(Index, 50), Paged(50, 52, null, new[] { Header(50), Header(51) }));
        var moving = (await limits.ReadAsync()).Playlists;
        Check(moving.Status == SpotifyReadStatus.Partial && moving.Items.Count == 50 && moving.Problem == SpotifyReadProblem.InvalidResponse,
            "moving total never authoritative");
        wire.Add(Page(Index), Paged(0, 2, null, new[] { Header(7), Header(7) }));
        var duplicate = (await limits.ReadAsync()).Playlists;
        Check(duplicate.Status == SpotifyReadStatus.Partial && duplicate.Items.Count == 1, "duplicate playlist header isn't complete");

        time.Now = time.Now.AddHours(1);
        wire.Add(async (req, ct) =>
        {
            var fields = Query(await req.Content!.ReadAsStringAsync(ct));
            Check(fields["grant_type"] == "refresh_token" && req.RequestUri!.AbsoluteUri == Token, "single proactive renewal");
            return Json(new { access_token = "new-but-rejected", token_type = "Bearer", expires_in = 3600 });
        });
        wire.Add(Me, Json(new { account_id = Owner }), "new-but-rejected");
        wire.Add(Page(Index), new(HttpStatusCode.Unauthorized), "new-but-rejected");
        Check((await limits.ReadAsync()).Problem == SpotifyReadProblem.Reconnect, "401 after proactive renew does not retry again");
        wire.Empty();
        Console.WriteLine($"PASS: {checks} Spotify playlist assertions / {wire.Requests} fixture messages; no browser, socket, user or network access.");
    }
}
#endif
