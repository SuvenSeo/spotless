using System.Net;
using System.Text;
using System.Text.Json;
using Spotless.Core;
using Spotless.Windows.SpotifyOfficial;
using static OfflineProtocol;

var runner = new Integration();
await runner.RunAsync();

internal sealed class Integration
{
    private static readonly TimeSpan TestDeadline = TimeSpan.FromSeconds(4);
    private int _checks;

    internal async Task RunAsync()
    {
        await Case("unconfigured and consent", TestConsent);
        await Case("index, lazy details, raw occurrences and official-link identity", TestOrder);
        await Case("incomplete data keeps last verified snapshot", TestPartial);
        await Case("one refresh, immutable account and reconnect", TestRefresh);
        await Case("bounded Retry-After without background retry", TestRetryAfter);
        await Case("disconnect/reconnect cancels both late auth and data", TestDisconnect);
        await Case("local library persistence remains independent", TestLocalIsolation);
        Console.WriteLine($"PASS: {_checks} assertions over the actual playlist adapter and session; no external I/O.");
    }

    private async Task Case(string name, Func<Task> test)
    {
        int before = _checks;
        await test().WaitAsync(TimeSpan.FromSeconds(20));
        Console.WriteLine($"PASS: {name} ({_checks - before} assertions).");
    }

    private void Check(bool condition, string message)
    {
        if (!condition) throw new InvalidOperationException(message);
        Interlocked.Increment(ref _checks);
    }

    private void Healthy(Environment fixture)
    {
        Check(fixture.Browser.Problem == null, fixture.Browser.Problem ?? "Unexpected browser call");
        var errors = fixture.Transport.Problems;
        Check(errors.Length == 0, errors.FirstOrDefault() ?? "Unexpected HTTP route");
    }

    private static async Task<T?> GetError<T>(Func<Task> action) where T : Exception
    {
        try { await action(); return null; }
        catch (T error) { return error; }
    }

    private async Task ExpectProblem(Func<Task> operation, SpotifyReadProblem expected, string description)
    {
        var error = await GetError<SpotifyLibraryException>(operation);
        Check(error?.Problem == expected, description);
        Check(!Sensitive(error?.ToString() ?? ""), "Service exception included sensitive material.");
    }

    private async Task TestConsent()
    {
        using (var client = SpotifyPlaylistClient.CreateUnconfigured())
        {
            Check(!client.IsConfigured && !client.IsConnected && !client.IsInAppPlaybackAuthorized,
                "The default build unexpectedly enables Spotify.");
            await ExpectProblem(() => client.ConnectAsync(), SpotifyReadProblem.NotConfigured,
                "Unconfigured Connect must not start a browser or a request.");
            Check((await client.ReadAsync()).Problem == SpotifyReadProblem.NotConfigured,
                "Unconfigured reads must be explicit; not a successful empty library.");
            await ExpectProblem(() => client.ReadPlaylistAsync(Playlist(1)), SpotifyReadProblem.NotConfigured,
                "Unconfigured Playlist cannot do any lookup.");
            client.Disconnect();
        }
        using (var unauthorized = SpotifyPlaylistClient.CreateAuthorized(new SpotifyLibraryRegistration(ClientId)))
        {
            Check(!unauthorized.IsConfigured, "An ID alone is not authorization to enable Spotify.");
        }

        foreach (var kind in new[] { CallbackKind.Cancel, CallbackKind.Reject, CallbackKind.WrongState, CallbackKind.Duplicate })
        {
            using var f = new Environment(kind);
            Check(f.Browser.Count == 0 && f.Transport.Calls.Length == 0 && !f.Client.IsConnected,
                "Constructing a configured fixture initiated work without a user action.");
            if (kind == CallbackKind.Cancel)
                Check(await GetError<OperationCanceledException>(() => f.Client.ConnectAsync()) != null,
                    "Closing auth must be a cancellation.");
            else
                await ExpectProblem(() => f.Client.ConnectAsync(), kind == CallbackKind.Reject ? SpotifyReadProblem.Denied
                    : SpotifyReadProblem.InvalidResponse, "Unexpected outcome from denied or invalid callback.");
            Check(f.Browser.Count == 1 && f.Transport.Calls.Length == 0 && !f.Client.IsConnected,
                "A rejected or canceled callback must never send a token request.");
            Healthy(f);
        }

        using (var f = new Environment())
        {
            f.Transport.Response = (call, _) => Task.FromResult(call.Path == Token
                ? Grant(scopes: RequestedScopes + " playlist-modify-private") : ScriptedHttp.Standard(call));
            await ExpectProblem(() => f.Client.ConnectAsync(), SpotifyReadProblem.InvalidResponse,
                "Unexpected granted scopes must not be accepted.");
            Check(f.Transport.Calls.Length == 1 && f.Client.AccountId == null,
                "Invalid grant reached profile or left a connected account.");
            Healthy(f);
        }

        using (var f = new Environment())
        {
            f.Transport.Response = (call, _) => Task.FromResult(call.Path == Me
                ? Json(new { id = "legacy-is-not-immutable", display_name = "Fixture" }) : ScriptedHttp.Standard(call));
            await ExpectProblem(() => f.Client.ConnectAsync(), SpotifyReadProblem.InvalidResponse,
                "Do not substitute legacy user id or display name for the timeline-safe account id.");
            Check(f.Client.AccountId == null && f.Transport.Calls.Length == 2, "An unverified profile must not read data.");
            Healthy(f);
        }

        using (var f = new Environment())
        {
            f.Transport.Response = (call, _) => Task.FromResult(call.Path == Token
                ? Grant(scopes: "playlist-read-collaborative") : ScriptedHttp.Standard(call));
            await f.Connect();
            var result = await f.Client.ReadAsync();
            Check(result.Playlists.Problem == SpotifyReadProblem.MissingScope && result.Playlists.Items.Count == 0 &&
                !result.Playlists.IsVerifiedEmpty && f.Transport.Calls.All(c => c.Path != MyPlaylists),
                "Missing a required scope must not trigger playlist requests or report an empty catalog.");
            Healthy(f);
        }
    }

    private async Task TestOrder()
    {
        using var f = new Environment();
        var all = IndexRows();
        var occurrences = Enumerable.Range(0, 53).Select<int, object?>(i =>
            i switch
            {
                0 => Song(17, "Tamil title · தமிழ்"),
                1 => Removed(),
                2 => LocalFile(),
                3 => Unsupported(),
                4 => Song(4, "Country fixture", restricted: true),
                5 => null,
                50 => Song(17, "Tamil title · தமிழ்", legacy: true),
                _ => Song(100 + i, $"Fixture track {i}")
            }).ToArray();
        f.Transport.Response = (call, _) => Task.FromResult(call.Path switch
        {
            MyPlaylists => Paged(call, all),
            var p when p == Detail(Playlist(1)) => Paged(call, occurrences),
            var p when p == Detail(Playlist(2)) => Error(HttpStatusCode.NotFound),
            var p when p == Detail(Playlist(3)) => Error(HttpStatusCode.Forbidden),
            var p when p == Detail(Playlist(4)) => Paged(call, []),
            _ => ScriptedHttp.Standard(call)
        });
        await f.Connect();
        var source = await f.Client.ReadAsync();
        Check(source.AccountId == AccountA && f.Client.AccountId == AccountA, "Use verified account_id, not legacy profile id.");
        Check(source.Playlists is { Status: SpotifyReadStatus.Complete, Total: 52 } &&
            source.SavedTracks.Status == SpotifyReadStatus.NotRequested, "Complete playlist index, no Saved Tracks");
        Check(source.Playlists.Items.Select(x => x.Id).SequenceEqual(Enumerable.Range(1, 52).Select(Playlist)),
            "Provider playlist ordering changed or a page was missed.");
        Check(source.Playlists.Items[0].Name == PrivateName && source.Playlists.Items[0].SpotifyLink?.Host == "open.spotify.com",
            "Keep native-script title, Spotify link and identity.");
        Check(source.Playlists.Items.All(x => x.Tracks.Status == SpotifyReadStatus.NotRequested) &&
            f.Transport.Calls.Length == 4, "Consent and headers must not eagerly fetch 52 full playlists.");
        Check(f.Transport.Calls.Where(c => c.Path == MyPlaylists).Select(c => c.Offset).SequenceEqual(new[] { 0, 50 }),
            "The playlist list did not follow the raw index offset once.");

        var session = new SpotifyLibrarySession();
        session.Connect(source, f.Client);
        Check(await session.RefreshPlaylistAsync(Playlist(1)), "Detail did not settle.");
        var tracks = session.View.Snapshot!.Playlists.Items[0].Tracks;
        Check(tracks is { Status: SpotifyReadStatus.Complete, Total: 53 } && tracks.Items.Count == 53,
            "Do not drop raw positions while flattening playlist items.");
        Check(tracks.Items.Select(x => x.Position).SequenceEqual(Enumerable.Range(0, 53)),
            "Track positions must match raw occurrence slots across pages.");
        Check(tracks.Items[0].Id == Track(17) && tracks.Items[50].Id == Track(17) &&
            tracks.Items[0].Title == "Tamil title · தமிழ்" && tracks.Items[50].Title == tracks.Items[0].Title &&
            tracks.Items[0].Position != tracks.Items[50].Position, "A duplicate track is two occurrences, even across pages.");
        Check(tracks.Items[1].Status == SpotifyItemStatus.Unavailable && tracks.Items[1].Id == null &&
            tracks.Items[5].Status == SpotifyItemStatus.Unavailable, "An unavailable row may be null or contain an explicit null.");
        Check(tracks.Items[2].Status == SpotifyItemStatus.LocalFile && tracks.Items[2].SpotifyLink == null &&
            tracks.Items[2].Id == null, "Spotify local-file placeholder must never become a playable local file.");
        Check(tracks.Items[3].Status == SpotifyItemStatus.Unsupported && tracks.Items[4].Status == SpotifyItemStatus.Restricted,
            "Unsupported item and market restriction must not look playable.");
        Check(tracks.Items[0].SpotifyLink?.AbsolutePath == "/track/" + Track(17) &&
            tracks.Items[0].Duration == TimeSpan.FromMilliseconds(123_456),
            "Keep exact Spotify link and unmodified metadata.");
        Check(f.Transport.Calls.Where(c => c.Path == Detail(Playlist(1))).Select(c => c.Offset).SequenceEqual(new[] { 0, 50 }),
            "Items pagination used displayed count rather than raw offset.");
        Check(await session.RefreshPlaylistAsync(Playlist(2)), "Editorial result did not settle.");
        Check(session.View.Snapshot!.Playlists.Items[1].Tracks is { Status: SpotifyReadStatus.Unavailable,
            Problem: SpotifyReadProblem.UnsupportedEditorial }, "Spotify editorial 404 is not a verified empty playlist.");
        Check(await session.RefreshPlaylistAsync(Playlist(3)), "Restricted result did not settle.");
        Check(session.View.Snapshot!.Playlists.Items[2].Tracks is { Status: SpotifyReadStatus.Unavailable,
            Problem: SpotifyReadProblem.Restricted }, "Private/inaccessible 403 must remain distinct from empty or editorial 404.");
        Check(await session.RefreshPlaylistAsync(Playlist(4)) &&
            session.View.Snapshot!.Playlists.Items[3].Tracks.IsVerifiedEmpty, "A complete zero-item response is the only empty case.");
        Healthy(f);
    }

    private async Task TestPartial()
    {
        using var f = new Environment();
        var index = IndexRows();
        var realItems = Enumerable.Range(0, 52).Select<int, object?>(i => Song(i + 1, "Old song " + i)).ToArray();
        bool partialDetails = false, partialIndex = false, hostileNext = false, shortLastPage = false;
        f.Transport.Response = (call, _) => Task.FromResult(call.Path switch
        {
            MyPlaylists when hostileNext => Page(call.Path, 0, 2, [Card(1, "unverified replacement")],
                "https://wrong.invalid/v1/me/playlists?offset=1&limit=50", 50),
            MyPlaylists when partialIndex && call.Offset != 0 => Error(HttpStatusCode.ServiceUnavailable),
            MyPlaylists when shortLastPage && call.Offset != 0 =>
                Json(new { offset = 50, limit = 50, total = 52, items = new[] { Card(51) }, next = (string?)null }),
            MyPlaylists when partialIndex => Paged(call, index.Select((r, i) => i == 0 ? Card(1, "Unverified replacement") : r).ToArray()),
            MyPlaylists => Paged(call, index),
            var p when p == Detail(Playlist(1)) && partialDetails && call.Offset != 0 => Error(HttpStatusCode.ServiceUnavailable),
            var p when p == Detail(Playlist(1)) && partialDetails =>
                Paged(call, realItems.Select((r, i) => i == 0 ? Song(19, "Unverified candidate") : r).ToArray()),
            var p when p == Detail(Playlist(1)) => Paged(call, realItems),
            _ => ScriptedHttp.Standard(call)
        });
        await f.Connect();
        var session = new SpotifyLibrarySession();
        session.Connect(f.Client.AccountId!, f.Client);
        Check(await session.RefreshAsync() && await session.RefreshPlaylistAsync(Playlist(1)) &&
            session.PinPlaylist(Playlist(52), true), "Seed a verified index and detail and pin the last-page playlist.");
        var initial = session.View.Snapshot!;
        Check(initial.Playlists.Items[0].Tracks.Items.Count == 52 &&
            initial.Playlists.Items[0].Tracks.Items[0].Title == "Old song 0", "Baseline details are not verified.");

        partialDetails = true;
        Check(await session.RefreshPlaylistAsync(Playlist(1)), "Detail failure did not settle.");
        var lastGoodDetail = session.View.Snapshot!.Playlists.Items[0].Tracks;
        Check(lastGoodDetail.Items.Count == 52 && lastGoodDetail.Items[0].Title == "Old song 0" &&
            (lastGoodDetail.Status != SpotifyReadStatus.Complete || session.View.IsStale),
            "Interrupted detail replaced last verified rows or advertised them as fresh.");

        partialIndex = true;
        Check(await session.RefreshAsync(), "Index failure did not settle.");
        var stale = session.View;
        Check(stale.IsStale && stale.Snapshot?.Playlists.Items.Count == 52 &&
            stale.Snapshot.Playlists.Items[0].Name == PrivateName && stale.PinnedPlaylistIds.SequenceEqual(new[] { Playlist(52) }),
            "An interrupted index must not replace/delete last known-good playlist headers or clear valid pins.");

        // A page cursor establishes an offset, never a new host or endpoint to send a bearer token to.
        hostileNext = true;
        int pre = f.Transport.Calls.Length;
        Check(await session.RefreshAsync(), "Invalid cursor did not settle.");
        Check(f.Transport.Calls.Length == pre + 1 && session.View.IsStale &&
            session.View.Snapshot!.Playlists.Items[0].Name == PrivateName, "Foreign next link caused replay or unverified data.");
        hostileNext = false;
        partialIndex = false;
        shortLastPage = true;
        Check(await session.RefreshAsync() && session.View.IsStale && session.View.Snapshot!.Playlists.Items.Count == 52,
            "Terminal next=null with fewer raw slots than total is not authoritative.");
        shortLastPage = false;
        partialDetails = false;
        Check(await session.RefreshAsync() && session.View.Snapshot!.Playlists is
            { Status: SpotifyReadStatus.Complete, IsStale: false } && session.View.Snapshot.Playlists.Items.Count == 52,
            "A complete same-account index refresh should clear the index's stale state.");
        Check(await session.RefreshPlaylistAsync(Playlist(1)) && !session.View.IsStale &&
            session.View.Snapshot!.Playlists.Items[0].Tracks is { Status: SpotifyReadStatus.Complete, IsStale: false },
            "A successfully retried detail should clear its stale state too.");
        Healthy(f);
    }

    private async Task TestRefresh()
    {
        using (var f = new Environment())
        {
            f.Transport.Response = (call, _) => Task.FromResult(call switch
            {
                { Path: Token, GrantType: "refresh_token" } => Grant(Rotated, refresh: null, scopes: null),
                { Path: MyPlaylists, TokenKind: "A" } => Error(HttpStatusCode.Unauthorized),
                _ => ScriptedHttp.Standard(call)
            });
            await f.Connect();
            var snapshot = await f.Client.ReadAsync();
            Check(snapshot.Playlists.Status == SpotifyReadStatus.Complete && snapshot.AccountId == AccountA,
                "A single authorized refresh did not recover from 401.");
            var calls = f.Transport.Calls.Skip(2).ToArray();
            Check(calls.Select(x => x.Path).SequenceEqual(new[] { MyPlaylists, Token, Me, MyPlaylists }) &&
                calls[1].GrantType == "refresh_token" && calls[2].TokenKind == "A rotated" && calls[3].TokenKind == "A rotated",
                "Refresh must revalidate immutable owner and retry only the failed read.");
            Check(f.Browser.Count == 1, "A token refresh launched a new browser.");
            Healthy(f);
        }

        using (var f = new Environment())
        {
            f.Transport.Response = (call, _) => Task.FromResult(call switch
            {
                { Path: Token, GrantType: "refresh_token" } => Grant(Rotated, refresh: null),
                { Path: MyPlaylists } => Error(HttpStatusCode.Unauthorized),
                _ => ScriptedHttp.Standard(call)
            });
            await f.Connect();
            Check((await f.Client.ReadAsync()).Problem == SpotifyReadProblem.Reconnect && !f.Client.IsConnected,
                "Repeated 401 must end with reconnect, not retention of an invalid credential.");
            Check(f.Transport.Calls.Count(c => c.GrantType == "refresh_token") == 1 &&
                f.Transport.Calls.Count(c => c.Path == MyPlaylists) == 2, "Repeated 401 exhausted more than one refresh/retry.");
            Healthy(f);
        }

        using (var f = new Environment())
        {
            bool denied = false;
            f.Transport.Response = (call, _) => Task.FromResult(call switch
            {
                { Path: Token, GrantType: "refresh_token" } => Grant(Rotated, refresh: null),
                { Path: MyPlaylists, TokenKind: "A" } when denied => Error(HttpStatusCode.Unauthorized),
                { Path: Me, TokenKind: "A rotated" } => Profile(AccountB),
                _ => ScriptedHttp.Standard(call)
            });
            await f.Connect();
            var session = new SpotifyLibrarySession();
            session.Connect(await f.Client.ReadAsync(), f.Client);
            Check(session.PinPlaylist(Playlist(1), true), "Initial account pin missing.");
            denied = true;
            Check(await session.RefreshAsync() && session.View.Snapshot == null && session.View.Problem == SpotifyReadProblem.Reconnect &&
                session.View.PinnedPlaylistIds.Count == 0 && !f.Client.IsConnected, "A renewed token from another account exposed A.");
            Check(f.Transport.Calls.All(c => c.Path != MyPlaylists || c.TokenKind != "A rotated"),
                "Unverified renewed account reached playlist data.");
            Healthy(f);
        }

        using (var f = new Environment())
        {
            f.Transport.Response = (call, _) => Task.FromResult(call switch
            {
                { Path: Token, GrantType: "refresh_token" } => Grant(Rotated, refresh: null),
                { Path: Token } => Grant(seconds: 65),
                { Path: MyPlaylists } => Error(HttpStatusCode.Unauthorized),
                _ => ScriptedHttp.Standard(call)
            });
            await f.Connect();
            f.Clock.Advance(TimeSpan.FromSeconds(65));
            Check((await f.Client.ReadAsync()).Problem == SpotifyReadProblem.Reconnect &&
                f.Transport.Calls.Count(c => c.GrantType == "refresh_token") == 1 &&
                f.Transport.Calls.Count(c => c.Path == MyPlaylists) == 1,
                "An expired token that renewed once must not retry renewal again if the fresh grant returns 401.");
            Healthy(f);
        }
    }

    private async Task TestRetryAfter()
    {
        foreach (var (reason, seconds, expected) in new (string?, int, SpotifyReadProblem)[]
        {
            (null, 7, SpotifyReadProblem.Busy),
            ("QUOTA_EXCEEDED", 86400, SpotifyReadProblem.Quota)
        })
        {
            using var f = new Environment();
            int deny = 0;
            f.Transport.Response = (call, _) => Task.FromResult(call.Path == MyPlaylists && Interlocked.Exchange(ref deny, 1) == 0
                ? Error(HttpStatusCode.TooManyRequests, seconds, reason) : ScriptedHttp.Standard(call));
            await f.Connect();
            var first = await f.Client.ReadAsync();
            var expectedTime = TestClock.Base.AddSeconds(seconds);
            Check(first.Playlists is { Status: SpotifyReadStatus.Unavailable } &&
                first.Playlists.Problem == expected && first.Playlists.RetryAfter == expectedTime,
                "Retry-After and the documented quota/short-rate distinction must be retained.");
            int atLimit = f.Transport.Calls.Length;
            f.Clock.Advance(TimeSpan.FromSeconds(seconds - 1));
            for (int i = 0; i < 16; i++)
            {
                var blocked = await f.Client.ReadAsync();
                Check(blocked.Playlists.Problem == expected && blocked.Playlists.RetryAfter == expectedTime,
                    "Retry request inside cooldown failed to retain the same retry deadline.");
            }
            Check(f.Transport.Calls.Length == atLimit, "No automatic or caller retry should reach the provider before Retry-After.");
            f.Clock.Advance(TimeSpan.FromSeconds(1));
            Check((await f.Client.ReadAsync()).Playlists.Status == SpotifyReadStatus.Complete &&
                f.Transport.Calls.Count(c => c.Path == MyPlaylists) == 2,
                "After the deadline, an explicit retry may resume; long windows may need token renewal.");
            Healthy(f);
        }
    }

    private async Task TestDisconnect()
    {
        // Browser return arrives after the user cancels a sign-in.
        var browser = new TestBrowser();
        using (var transport = new ScriptedHttp(browser))
        {
            var entered = new TaskCompletionSource<CancellationToken>(TaskCreationOptions.RunContinuationsAsynchronously);
            var finish = new TaskCompletionSource<string?>(TaskCreationOptions.RunContinuationsAsynchronously);
            using var client = SpotifyPlaylistClient.CreateForTests(ClientId, transport, (uri, ct) =>
            {
                _ = browser.Accept(uri, ct); // Validates request; defer the synthetic response.
                entered.TrySetResult(ct);
                return finish.Task;
            }, new TestClock());
            var connecting = client.ConnectAsync();
            var ct = await entered.Task.WaitAsync(TestDeadline);
            client.Disconnect();
            try
            {
                Check(ct.IsCancellationRequested && !client.IsConnected, "Disconnect didn't cancel pending consent.");
            }
            finally { finish.TrySetResult(null); }
            Check(await GetError<OperationCanceledException>(() => connecting) != null && transport.Calls.Length == 0,
                "Late consent issued a request or changed authorization after disconnect.");
        }

        using var f = new Environment();
        bool accountB = false, holdA = false;
        var started = new TaskCompletionSource<CancellationToken>(TaskCreationOptions.RunContinuationsAsynchronously);
        var release = new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        f.Transport.Response = async (call, ct) =>
        {
            if (call is { Path: MyPlaylists, TokenKind: "A" } && holdA)
            {
                started.TrySetResult(ct);
                // Simulate a transport that returns anyway after cancellation.
                await release.Task.WaitAsync(TestDeadline);
                return Page(call.Path, 0, 1, [Card(17, "A arrived late")]);
            }
            return call switch
            {
                { Path: Token } when accountB => Grant(SecretB, RefreshB),
                { Path: Me, TokenKind: "B" } => Profile(AccountB),
                { Path: MyPlaylists, TokenKind: "B" } => Page(call.Path, 0, 1, [Card(52, BPrivateName, AccountB)]),
                _ => ScriptedHttp.Standard(call)
            };
        };
        await f.Connect();
        var session = new SpotifyLibrarySession();
        session.Connect(await f.Client.ReadAsync(), f.Client);
        Check(session.PinPlaylist(Playlist(1), true), "Baseline owner pin was not set.");
        holdA = true;
        var late = session.RefreshAsync();
        var request = await started.Task.WaitAsync(TestDeadline);
        try
        {
            session.SignOut();
            f.Client.Disconnect();
            Check(request.IsCancellationRequested && session.View is { Phase: SpotifySessionPhase.SignedOut, Snapshot: null,
                IsRefreshing: false } && session.View.PinnedPlaylistIds.Count == 0,
                "Sign-out must synchronously clear metadata and signal in-flight cancellation.");
            accountB = true;
            await f.Client.ConnectAsync().WaitAsync(TestDeadline);
            Check(f.Client.AccountId == AccountB, "Account B failed to verify.");
            session.Connect(f.Client.AccountId!, f.Client);
        }
        finally { release.TrySetResult(); }
        Check(!await late.WaitAsync(TestDeadline) && session.View.Snapshot == null,
            "A delayed Account A response published after Account B was verified.");
        Check(await session.RefreshAsync() && session.View.Snapshot!.AccountId == AccountB &&
            session.View.Snapshot.Playlists.Items.Count == 1 &&
            session.View.Snapshot.Playlists.Items[0].Name == BPrivateName &&
            session.View.PinnedPlaylistIds.Count == 0, "Reconnect leaked old rows or pins.");
        Check(!await session.RefreshPlaylistAsync(Playlist(1)), "A previous account's playlist remained navigable.");
        Healthy(f);
    }

    private async Task TestLocalIsolation()
    {
        using var f = new Environment();
        var home = Directory.CreateTempSubdirectory("spotless-readonly-isolation-");
        try
        {
            var file = Path.Combine(home.FullName, "User-owned.flac");
            byte[] marker = "not a real music file; marker must survive"u8.ToArray();
            await File.WriteAllBytesAsync(file, marker);
            var store = new LibraryStore(home.FullName);
            var original = new LibraryState
            {
                Files = [file], Favorites = [file], Playlists = [new Playlist { Name = "Local only", TrackIds = [file, file] }],
                Settings = new() { ["keep"] = "unchanged" }
            };
            var queue = new PlaybackQueue();
            queue.Replace([file, file]);
            queue.Repeat = RepeatMode.One;
            original.Queue = queue.Snapshot();
            await store.SaveAsync(original);
            string data = Path.Combine(home.FullName, "library.json");
            byte[] baseline = await File.ReadAllBytesAsync(data);
            var before = Directory.EnumerateFiles(home.FullName).Order().ToArray();
            await f.Connect();
            var session = new SpotifyLibrarySession();
            session.Connect(await f.Client.ReadAsync(), f.Client);
            Check(await session.RefreshPlaylistAsync(Playlist(1)) && session.PinPlaylist(Playlist(1), true),
                "Playlist and pin did not load in the separate metadata session.");
            Check(session.View.Snapshot!.Playlists.Items[0].Name == PrivateName, "Private canary was never exercised.");
            Check(!Sensitive(JsonSerializer.Serialize(session.View)), "Tokens, callback, raw profile or API error data appeared in the view model.");
            session.SignOut();
            f.Client.Disconnect();
            var current = await new LibraryStore(home.FullName).LoadAsync();
            Check(Directory.EnumerateFiles(home.FullName).Order().SequenceEqual(before) &&
                baseline.SequenceEqual(await File.ReadAllBytesAsync(data)) &&
                marker.SequenceEqual(await File.ReadAllBytesAsync(file)), "Spotify operations wrote to local library, files, or metadata.");
            Check(current.Playlists.Count == 1 && current.Playlists[0].Name == "Local only" &&
                current.Playlists[0].TrackIds.SequenceEqual(new[] { file, file }) &&
                current.Favorites.SetEquals([file]) && current.Queue.Items.SequenceEqual(original.Queue.Items) &&
                current.Queue.Repeat == RepeatMode.One && !Encoding.UTF8.GetString(baseline).Contains(PrivateName, StringComparison.Ordinal),
                "Local files, duplicate rows, favorites or queue affected by Spotify session.");
            Healthy(f);
        }
        finally { home.Delete(recursive: true); }
    }

    private static object?[] IndexRows() => Enumerable.Range(1, 52).Select<int, object?>(i =>
        Card(i, i == 1 ? PrivateName : null, owner: i == 2 ? "spotify" : AccountA, total: i == 1 ? 53 : 0)).ToArray();

    private static HttpResponseMessage Paged(Call c, IReadOnlyList<object?> all) =>
        Page(c.Path, c.Offset, all.Count, all.Skip(c.Offset).Take(c.Limit).ToArray(), responseLimit: c.Limit);

    private static bool Sensitive(string text) =>
        new[] { SecretA, SecretB, Rotated, RefreshA, RefreshB, Code, SensitiveError, "must-not-be-retained@" }
            .Any(marker => text.Contains(marker, StringComparison.Ordinal));

    private sealed class Environment : IDisposable
    {
        internal TestBrowser Browser { get; }
        internal ScriptedHttp Transport { get; }
        internal TestClock Clock { get; } = new();
        internal SpotifyPlaylistClient Client { get; }

        internal Environment(CallbackKind mode = CallbackKind.Approve)
        {
            Browser = new TestBrowser(mode);
            Transport = new ScriptedHttp(Browser);
            Client = SpotifyPlaylistClient.CreateForTests(ClientId, Transport, Browser.Accept, Clock);
        }

        internal Task Connect() => Client.ConnectAsync().WaitAsync(TestDeadline);
        public void Dispose() => Client.Dispose();
    }
}
