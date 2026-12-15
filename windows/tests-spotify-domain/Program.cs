using System.Diagnostics;
using Spotless.Core;

var clock = Stopwatch.StartNew();
int assertions = 0;
void Check(bool condition, string title)
{
    if (!condition) throw new InvalidOperationException(title);
    Interlocked.Increment(ref assertions);
}
static SpotifyCollection<T> Complete<T>(params T[] items) =>
    new(SpotifyReadStatus.Complete, items, items.Length);
static SpotifyCollection<T> Failure<T>(SpotifyReadProblem problem, int? total = null) =>
    new(SpotifyReadStatus.Unavailable, [], total, problem);
static SpotifyTrackSlot Slot(int position, string id = "same") => new(position, id, "சங்கீதம்", "हिन्दी",
    "Café", new Uri($"https://open.spotify.com/track/{id}"), SpotifyItemStatus.Listed, TimeSpan.FromMinutes(3));
static SpotifyPlaylist List(string id = "PL-1", string? account = null, string? stamp = "q-1",
    SpotifyCollection<SpotifyTrackSlot>? tracks = null) =>
    new(id, id, "owner display only", new Uri("https://open.spotify.com/playlist/" + id),
        new Uri("https://i.scdn.co/image/x"), tracks ?? SpotifyCollection<SpotifyTrackSlot>.NotRequested,
        stamp, account);
static SpotifyLibrarySnapshot Library(string account, params SpotifyPlaylist[] playlists) =>
    new(account, Complete(playlists), Complete<SpotifyTrackSlot>());
static SpotifyLibrarySnapshot Fault(SpotifyReadProblem problem, DateTimeOffset? retry = null) =>
    new("", Failure<SpotifyPlaylist>(problem), Failure<SpotifyTrackSlot>(problem), problem, retry);

void Pages()
{
    var tracks = new SpotifyPagedRead<SpotifyTrackSlot>();
    Check(tracks.ToCollection().Status == SpotifyReadStatus.NotRequested, "no response is not empty");
    Check(tracks.TryAppend(0, 4, [Slot(0), new SpotifyTrackSlot(1, null, null, null, null, null, SpotifyItemStatus.Unavailable)], 2),
        "keep raw unavailable slot");
    Check(tracks.ExpectedOffset == 2 && tracks.ToCollection().Status == SpotifyReadStatus.Partial, "cursor from raw rows");
    Check(tracks.TryAppend(2, 4, [Slot(2), Slot(3, "other")], null), "terminal page");
    var final = tracks.ToCollection();
    Check(final.Status == SpotifyReadStatus.Complete && final.Total == 4 && final.Items.Count == 4
        && final.Items[0].Id == final.Items[2].Id && final.Items[0].Position != final.Items[2].Position,
        "duplicate track occurrences retain raw positions");

    var empty = new SpotifyPagedRead<string>();
    Check(empty.TryAppend(0, 0, [], null) && empty.ToCollection().IsVerifiedEmpty, "known empty, not unavailable");
    var restricted = new SpotifyPagedRead<string>();
    restricted.Fail(SpotifyReadProblem.Restricted);
    Check(restricted.ToCollection() is { Status: SpotifyReadStatus.Unavailable, IsVerifiedEmpty: false, Total: null },
        "403 doesn't mean empty");
    var partial = new SpotifyPagedRead<string>();
    Check(partial.TryAppend(0, 6, ["a", "a"], 2), "two raw duplicate positions");
    partial.Fail(SpotifyReadProblem.Quota, new DateTimeOffset(2026, 12, 15, 7, 3, 0, TimeSpan.Zero));
    Check(partial.ToCollection() is { Status: SpotifyReadStatus.Partial, Problem: SpotifyReadProblem.Quota, RetryAfter: not null, Total: 6 }
        && partial.ToCollection().Items.Count == 2, "429 preserves verified portion, honors retry");
    var cap = new SpotifyPagedRead<string>(2);
    Check(cap.TryAppend(0, 5, ["a", "b", "c"], 3) && cap.ToCollection().Status == SpotifyReadStatus.Truncated
        && cap.ToCollection().Items.SequenceEqual(["a", "b"]) && !cap.TryAppend(3, 5, ["d", "e"], null), "intentional limit");
    var gaps = new SpotifyPagedRead<string>();
    Check(!gaps.TryAppend(0, 3, ["a"], 2) && gaps.ToCollection().Status == SpotifyReadStatus.Unavailable, "cursor gap");
    gaps = new SpotifyPagedRead<string>();
    Check(gaps.TryAppend(0, 3, ["a"], 1) && !gaps.TryAppend(0, 3, ["a"], 1)
        && gaps.ToCollection().Status == SpotifyReadStatus.Partial, "cursor loops");
    var moving = new SpotifyPagedRead<string>();
    Check(moving.TryAppend(0, 4, ["a"], 1) && !moving.TryAppend(1, 5, ["b"], 2) && moving.ToCollection().Items.Count == 1,
        "changing total not authoritative");
    var shortRead = new SpotifyPagedRead<string>();
    Check(!shortRead.TryAppend(0, 3, ["a"], null) && shortRead.ToCollection().Status == SpotifyReadStatus.Partial,
        "terminal with missing rows");
    var noAdvance = new SpotifyPagedRead<string>();
    Check(!noAdvance.TryAppend(0, 5, [], 0) && noAdvance.ToCollection().Status == SpotifyReadStatus.Unavailable, "no progress");

    var rng = new Random(86106);
    for (int n = 0; n < 4096; n++)
    {
        int total = rng.Next(300), capValue = rng.Next(1, 301), page = rng.Next(1, 40);
        var read = new SpotifyPagedRead<int>(capValue);
        for (int i = 0; ; i += page)
        {
            int count = Math.Min(total - i, page);
            Check(read.TryAppend(i, total, Enumerable.Range(i, count).ToArray(),
                count < total - i ? i + count : null), "foreach page accepted");
            if (read.IsFinished) break;
        }
        Check(read.ToCollection().Status == (total > capValue ? SpotifyReadStatus.Truncated : SpotifyReadStatus.Complete)
            && read.ToCollection().Items.SequenceEqual(Enumerable.Range(0, Math.Min(total, capValue))), "no gaps or duplicate offset");
    }
}

async Task ExactSession()
{
    var session = new SpotifyLibrarySession();
    Check(session.View.Phase == SpotifySessionPhase.SignedOut && !await session.RefreshAsync(), "signed out by default");
    var source = new Source();
    var input = new[] { List("PL1"), List("PL2") };
    var snapshot = Library("acct-A", input);
    session.Connect(snapshot, source);
    input[0] = List("CHANGED");
    Check(session.View.Snapshot!.Playlists.Items[0].Id == "PL1" && session.View.Snapshot.SavedTracks.IsVerifiedEmpty, "freeze on connect");
    Check(!session.PinPlaylist("not present", true) && session.PinPlaylist("PL1", true)
        && session.View.PinnedPlaylistIds.SequenceEqual(["PL1"]), "scope pin to visible playlist");

    var slots = new[]
    {
        Slot(0), Slot(1), null!,
        new SpotifyTrackSlot(3, "fake-local", null, "Artist", null, new Uri("https://example.org/frame"),
            SpotifyItemStatus.LocalFile),
        Slot(4) with { Status = (SpotifyItemStatus)100, Duration = TimeSpan.FromSeconds(-1),
            SpotifyLink = new Uri("http://open.spotify.com/track/this") }
    };
    bool called = false;
    source.Detail = (id, ct) =>
    {
        called = true;
        Check(id == "PL1" && !ct.IsCancellationRequested, "only selected playlist requested");
        return Task.FromResult(List("PL1", "acct-A", tracks: Complete(slots)));
    };
    Check(!await session.RefreshPlaylistAsync("unknown") && !called, "do not fetch hidden playlist");
    Check(await session.RefreshPlaylistAsync("PL1") && called, "load visible playlist");
    slots[0] = Slot(0, "changed");
    var detail = session.View.Snapshot!.Playlists.Items[0].Tracks;
    Check(detail.Status == SpotifyReadStatus.Complete && detail.Items[0].Id == detail.Items[1].Id
        && detail.Items[2].Status == SpotifyItemStatus.Unavailable && detail.Items[2].Position == 2
        && detail.Items[3].Id == null && detail.Items[3].SpotifyLink == null
        && detail.Items[4] is { Status: SpotifyItemStatus.Unknown, Duration: null, SpotifyLink: null }, "details sanitized and copies frozen");

    source.Read = _ => Task.FromResult(Library("acct-A", List("PL1"), List("PL2")));
    Check(await session.RefreshAsync() && session.View.Snapshot!.Playlists.Items[0].Tracks.Items.Count == 5,
        "reuse detail only for unchanged confirmed snapshot");
    source.Read = _ => Task.FromResult(Library("acct-A", List("PL1", stamp: "new"), List("PL2")));
    Check(await session.RefreshAsync() && session.View.Snapshot!.Playlists.Items[0].Tracks.Status == SpotifyReadStatus.NotRequested,
        "new Spotify snapshot invalidates previous detail");
    source.Detail = (_, _) => Task.FromResult(List("PL1", tracks: Failure<SpotifyTrackSlot>(SpotifyReadProblem.Restricted, 120)));
    Check(await session.RefreshPlaylistAsync("PL1") &&
        session.View.Snapshot!.Playlists.Items[0].Tracks is { Status: SpotifyReadStatus.Unavailable, IsVerifiedEmpty: false, Problem: SpotifyReadProblem.Restricted },
        "known playlist 403 not empty");

    var retry = DateTimeOffset.UtcNow.AddMinutes(2);
    source.Read = _ => Task.FromResult(Fault(SpotifyReadProblem.Quota, retry));
    Check(await session.RefreshAsync() && session.View is { IsStale: true, IsRefreshing: false, Problem: SpotifyReadProblem.Quota }
        && session.View.RetryAfter == retry && session.View.Snapshot!.AccountId == "acct-A", "transient retry uses same account stale snapshot");
    source.Read = _ => Task.FromResult(Library("acct-A") with { Playlists = Failure<SpotifyPlaylist>(SpotifyReadProblem.MissingScope) });
    Check(await session.RefreshAsync() && session.View.Snapshot!.Playlists is { Items.Count: 0, IsVerifiedEmpty: false }
        && session.View.PinnedPlaylistIds.Count == 0, "new access denial clears prior list");
    source.Read = _ => Task.FromResult(Library("acct-B", List("INTRUDING")));
    Check(await session.RefreshAsync() && session.View.Snapshot == null && session.View.Problem == SpotifyReadProblem.Reconnect
        && !await session.RefreshAsync(), "source changed account fail closed");
    session.Connect("acct-A", source);
    source.Read = _ => Task.FromResult(Library("acct-A") with
    { SavedTracks = Failure<SpotifyTrackSlot>(SpotifyReadProblem.Reconnect) });
    Check(await session.RefreshAsync() && session.View.Snapshot == null && session.View.Problem == SpotifyReadProblem.Reconnect, "section token revocation");
    session.SignOut();
    Check(session.View is { Phase: SpotifySessionPhase.SignedOut, Snapshot: null, PinnedPlaylistIds.Count: 0, LoadingPlaylistIds.Count: 0 }, "disconnect reset");
}

async Task LastGood()
{
    var s = new SpotifyLibrarySession();
    var source = new Source();
    var seed = Library("A", List("one", tracks: Complete(Slot(0), Slot(1))), List("two")) with
    {
        SavedTracks = Complete(Slot(0), Slot(1), Slot(2))
    };
    s.Connect(seed, source);
    Check(s.PinPlaylist("two", true), "pin before failed refresh");
    var interrupted = seed with
    {
        Playlists = new SpotifyCollection<SpotifyPlaylist>(SpotifyReadStatus.Partial, [List("one")], 2,
            SpotifyReadProblem.Network),
        SavedTracks = new SpotifyCollection<SpotifyTrackSlot>(SpotifyReadStatus.Partial, [Slot(0)], 3,
            SpotifyReadProblem.Quota, DateTimeOffset.UtcNow.AddSeconds(30))
    };
    source.Read = _ => Task.FromResult(interrupted);
    Check(await s.RefreshAsync() && s.View is { IsStale: true, Snapshot.Playlists.IsStale: true, Snapshot.SavedTracks.IsStale: true }
        && s.View.Snapshot.Playlists.Status == SpotifyReadStatus.Partial
        && s.View.Snapshot.Playlists.Items.Count == 2 && s.View.Snapshot.SavedTracks.Items.Count == 3
        && s.View.PinnedPlaylistIds.SequenceEqual(["two"]), "transient partial index does not prune verified cache");
    Check(await s.RefreshAsync() && s.View.Snapshot!.Playlists.Items.Count == 2, "consecutive partial failures remain stale");
    source.Detail = (_, _) => Task.FromResult(List("one", "A", tracks:
        new SpotifyCollection<SpotifyTrackSlot>(SpotifyReadStatus.Partial, [Slot(0, "unconfirmed-new")], 3,
            SpotifyReadProblem.Network)));
    Check(await s.RefreshPlaylistAsync("one") && s.View.Snapshot!.Playlists.Items[0].Tracks is { Status: SpotifyReadStatus.Partial, IsStale: true }
        && s.View.Snapshot.Playlists.Items[0].Tracks.Items[0].Id == "same", "transient failure retains stale details distinctly");
    source.Read = _ => Task.FromResult(Library("A", List("one"), List("two")));
    Check(await s.RefreshAsync() && s.View.IsStale && s.View.Snapshot!.Playlists.Status == SpotifyReadStatus.Complete
        && !s.View.Snapshot.Playlists.IsStale && s.View.Snapshot.Playlists.Items[0].Tracks.IsStale,
        "clean index clears index-specific stale but does not claim a fresh detail");
    source.Detail = (_, _) => Task.FromResult(List("one", "A", tracks: Complete(Slot(0), Slot(1))));
    Check(await s.RefreshPlaylistAsync("one") && !s.View.IsStale && s.View.Snapshot!.Playlists.Items[0].Tracks.Items.Count == 2,
        "verified detail refresh clears detail-specific stale");
    source.Detail = (_, _) => Task.FromResult(List("one", "A", tracks: Failure<SpotifyTrackSlot>(SpotifyReadProblem.Restricted, 2)));
    Check(await s.RefreshPlaylistAsync("one") && s.View.Snapshot!.Playlists.Items[0].Tracks is { IsStale: false, Items.Count: 0, Problem: SpotifyReadProblem.Restricted },
        "read access restriction clears previously readable details");
    source.Read = _ => Task.FromResult(Library("A", List("one", stamp: "verified-new-index")));
    Check(await s.RefreshAsync() && !s.View.IsStale && s.View.Snapshot!.Playlists.Items.Count == 1
        && s.View.Snapshot.Playlists.Items[0].Tracks.Status == SpotifyReadStatus.NotRequested
        && s.View.PinnedPlaylistIds.Count == 0, "verified new index replaces the entire snapshot");
}

async Task Races()
{
    var session = new SpotifyLibrarySession();
    var sourceA = new Source();
    var sourceB = new Source();
    for (var i = 0; i < 2048; i++)
    {
        var pending = new TaskCompletionSource<SpotifyLibrarySnapshot>(TaskCreationOptions.RunContinuationsAsynchronously);
        var delayedDetail = new TaskCompletionSource<SpotifyPlaylist>(TaskCreationOptions.RunContinuationsAsynchronously);
        session.Connect(Library("acct-A", List("shared")), sourceA);
        sourceA.Read = _ => pending.Task; // intentionally ignores cancellation
        sourceA.Detail = (_, _) => delayedDetail.Task;
        if ((i & 1) == 0)
        {
            var read = session.RefreshAsync();
            Check(session.View.IsRefreshing, "refresh observable");
            session.SignOut();
            if ((i & 2) != 0) session.Connect(Library("acct-B", List("shared")), sourceB);
            pending.SetResult(Library("acct-A", List("private")));
            Check(!await read && !session.View.IsRefreshing && session.View.Snapshot?.AccountId != "acct-A"
                && session.View.Snapshot?.Playlists.Items.Any(item => item.Id == "private") != true,
                "old full response suppressed after logout/rebind");
        }
        else
        {
            var read = session.RefreshPlaylistAsync("shared");
            Check(session.View.LoadingPlaylistIds.SequenceEqual(["shared"]), "detail loading observable");
            session.SignOut();
            session.Connect(Library("acct-B", List("shared")), sourceB);
            delayedDetail.SetResult(List("shared", "acct-A", tracks: Complete(Slot(0, "private"))));
            Check(!await read && session.View.Snapshot!.Playlists.Items.Single().Tracks.Status == SpotifyReadStatus.NotRequested,
                "old detail response suppressed even with same playlist id");
        }
    }
    session.Connect(Library("acct-A", List("PL1")), sourceA);
    var stale = new TaskCompletionSource<SpotifyLibrarySnapshot>(TaskCreationOptions.RunContinuationsAsynchronously);
    var current = new TaskCompletionSource<SpotifyLibrarySnapshot>(TaskCreationOptions.RunContinuationsAsynchronously);
    sourceA.Read = _ => stale.Task;
    var one = session.RefreshAsync();
    sourceA.Read = _ => current.Task;
    var two = session.RefreshAsync();
    stale.SetResult(Library("acct-A", List("stale")));
    Check(!await one && session.View.IsRefreshing, "older refresh cannot discard ongoing newer refresh");
    current.SetResult(Library("acct-A", List("fresh")));
    Check(await two && session.View.Snapshot!.Playlists.Items.Single().Id == "fresh", "newer refresh owns view");

    session.Connect(Library("acct-A", List("PL1")), sourceA);
    var canceled = new TaskCompletionSource<SpotifyLibrarySnapshot>(TaskCreationOptions.RunContinuationsAsynchronously);
    using var cancellation = new CancellationTokenSource();
    sourceA.Read = _ => canceled.Task;
    var task = session.RefreshAsync(cancellation.Token);
    cancellation.Cancel();
    canceled.SetResult(Library("acct-A", List("discard")));
    Check(!await task && !session.View.IsRefreshing && session.View.Snapshot!.Playlists.Items.Single().Id == "PL1",
        "external cancellation preserves previous snapshot");

    // Cancellation callbacks can be expensive. Sign-out must still clear its view without waiting.
    using var callbackEntered = new ManualResetEventSlim();
    using var releaseCallback = new ManualResetEventSlim();
    var stuck = new TaskCompletionSource<SpotifyLibrarySnapshot>(TaskCreationOptions.RunContinuationsAsynchronously);
    sourceA.Read = token =>
    {
        _ = token.Register(() => { callbackEntered.Set(); releaseCallback.Wait(); });
        return stuck.Task;
    };
    task = session.RefreshAsync();
    var signOutResult = Task.Run(session.SignOut);
    try
    {
        await signOutResult.WaitAsync(TimeSpan.FromSeconds(2));
        Check(callbackEntered.Wait(TimeSpan.FromSeconds(2)) && session.View.Snapshot == null,
            "logout before blocked callback ends");
        stuck.SetResult(Library("acct-A", List("private")));
        Check(!await task, "callback must not allow stale view republish");
    }
    finally { releaseCallback.Set(); }
}

Pages();
await ExactSession();
await LastGood();
await Races();
Console.WriteLine($"PASS {assertions:N0} local-only Spotify domain assertions in {clock.ElapsedMilliseconds} ms.");
Console.WriteLine("4,096 generated page sequences; 2,048 stale account/detail results; repeat entries; cursor gaps; transient vs revoked access; cancellation.");

sealed class Source : ISpotifyLibrarySource
{
    public Func<CancellationToken, Task<SpotifyLibrarySnapshot>> Read = _ => throw new NotSupportedException();
    public Func<string, CancellationToken, Task<SpotifyPlaylist>> Detail = (_, _) => throw new NotSupportedException();
    public Task<SpotifyLibrarySnapshot> ReadAsync(CancellationToken ct = default) => Read(ct);
    public Task<SpotifyPlaylist> ReadPlaylistAsync(string id, CancellationToken ct = default) => Detail(id, ct);
}
