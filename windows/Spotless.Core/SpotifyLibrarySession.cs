namespace Spotless.Core;

/// <summary>
/// Replace-only account boundary for official Spotify metadata. A request owns its
/// cancellation and must still be current when it completes. Disconnect never
/// waits for the network, and data never falls back to a different account.
/// Separate from local playback and persistence.
/// </summary>
public sealed class SpotifyLibrarySession
{
    private static readonly SpotifyLibraryViewState SignedOut = new(SpotifySessionPhase.SignedOut, null, false);
    private readonly object _gate = new();
    private readonly List<string> _pins = [];
    private readonly Dictionary<string, Request> _details = new(StringComparer.Ordinal);
    private SpotifyLibraryViewState _view = SignedOut;
    private Request? _refresh;
    private ISpotifyLibrarySource? _source;
    private string? _account;

    public SpotifyLibraryViewState View
    {
        get { lock (_gate) return _view; }
    }

    public void Connect(string accountId, ISpotifyLibrarySource source) => Bind(accountId, source, null);

    public void Connect(SpotifyLibrarySnapshot snapshot, ISpotifyLibrarySource source)
    {
        ArgumentNullException.ThrowIfNull(snapshot);
        Bind(snapshot.AccountId, source, snapshot);
    }

    private void Bind(string accountId, ISpotifyLibrarySource source, SpotifyLibrarySnapshot? initial)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(accountId);
        ArgumentNullException.ThrowIfNull(source);
        var snapshot = initial == null ? null : SpotifyLibraryIntegrity.Freeze(initial);
        List<Request> retired;
        lock (_gate)
        {
            retired = DetachRequests();
            _pins.Clear();
            _source = source;
            _account = accountId;
            _view = snapshot == null
                ? new SpotifyLibraryViewState(SpotifySessionPhase.Ready, null, false)
                : Present(snapshot);
            if (snapshot is { } && NeedsReauthorization(snapshot.Problem))
                Revoke(snapshot.Problem);
        }
        Cancel(retired);
    }

    public void SignOut()
    {
        List<Request> retired;
        lock (_gate)
        {
            retired = DetachRequests();
            _pins.Clear();
            _source = null;
            _account = null;
            _view = SignedOut;
        }
        Cancel(retired);
    }

    /// <summary>Temporary pin of a real visible playlist, scoped to the current account.</summary>
    public bool PinPlaylist(string playlistId, bool pinned)
    {
        lock (_gate)
        {
            if (_source is null || PlaylistAt(_view.Snapshot, playlistId) < 0) return false;
            int index = _pins.IndexOf(playlistId);
            if (pinned && index < 0) _pins.Add(playlistId);
            else if (!pinned && index >= 0) _pins.RemoveAt(index);
            ApplyPins();
            return true;
        }
    }

    /// <returns>True if a completed result or diagnosed failure was published for this request.</returns>
    public async Task<bool> RefreshAsync(CancellationToken ct = default)
    {
        if (ct.IsCancellationRequested) return false;
        Request request;
        List<Request> retired;
        lock (_gate)
        {
            if (_source == null || _account == null) return false;
            retired = DetachRequests();
            _refresh = request = new Request(_account, _source, ct);
            _view = _view with
            {
                IsRefreshing = true,
                Phase = _view.Snapshot == null ? SpotifySessionPhase.Loading : SpotifySessionPhase.Ready,
                LoadingPlaylistIds = []
            };
        }
        Cancel(retired);
        try
        {
            SpotifyLibrarySnapshot result;
            try
            {
                result = await request.Source.ReadAsync(request.Token).ConfigureAwait(false);
            }
            catch (Exception error) when (SourceProblem(error, request.Token) is { } problem)
            {
                result = FailedSnapshot(problem);
            }

            // Freeze only active results, but never hold the lock doing large copies.
            lock (_gate) if (!IsCurrent(request, _refresh)) return false;
            result = SpotifyLibraryIntegrity.Freeze(result ?? FailedSnapshot(SpotifyReadProblem.InvalidResponse));
            lock (_gate)
            {
                if (!IsCurrent(request, _refresh)) return false;
                _refresh = null;

                if (NeedsReauthorization(result.Problem) ||
                    (result.AccountId.Length != 0 && result.AccountId != request.Account))
                {
                    Revoke(NeedsReauthorization(result.Problem) ? result.Problem : SpotifyReadProblem.Reconnect);
                    return true;
                }
                if (result.AccountId != request.Account || result.Problem != SpotifyReadProblem.None)
                {
                    var problem = result.Problem == SpotifyReadProblem.None ? SpotifyReadProblem.InvalidResponse : result.Problem;
                    if (Transient(problem) && _view.Snapshot != null)
                        _view = _view with
                        {
                            Phase = SpotifySessionPhase.Ready,
                            Problem = problem,
                            RetryAfter = result.RetryAfter,
                            IsRefreshing = false,
                            IsStale = true
                        };
                    else
                        _view = new SpotifyLibraryViewState(SpotifySessionPhase.Unavailable, null, false)
                        { Problem = problem, RetryAfter = result.RetryAfter };
                    return true;
                }

                var previous = _view.Snapshot;
                if (previous != null && previous.AccountId == result.AccountId)
                    result = result with
                    {
                        Playlists = KeepVerified(result.Playlists, previous.Playlists),
                        SavedTracks = KeepVerified(result.SavedTracks, previous.SavedTracks)
                    };
                var items = result.Playlists.Items;
                if (result.Playlists.Status is SpotifyReadStatus.Complete or SpotifyReadStatus.Partial or SpotifyReadStatus.Truncated
                    && !result.Playlists.IsStale && previous != null && previous.Playlists.Items.Count > 0 && items.Count > 0)
                {
                    // An unchanged, verified Spotify snapshot can reuse the already
                    // fetched details when this index only requested playlist headers.
                    // Cache freshness stays specific to the read that produced it.
                    var byId = previous.Playlists.Items.ToDictionary(item => item.Id, StringComparer.Ordinal);
                    var consistent = items.Select(item =>
                        item.Tracks.Status == SpotifyReadStatus.NotRequested
                        && item.SnapshotId is { Length: > 0 } snapshotId
                        && byId.TryGetValue(item.Id, out var old)
                        && old.SnapshotId == snapshotId
                        && (old.Tracks.Status == SpotifyReadStatus.Complete || old.Tracks.IsStale)
                            ? item with { Tracks = old.Tracks }
                            : item).ToArray();
                    result = result with { Playlists = result.Playlists with { Items = Array.AsReadOnly(consistent) } };
                }
                _view = Present(result);
                ApplyPins();
                return true;
            }
        }
        catch (OperationCanceledException) when (request.Token.IsCancellationRequested) { return false; }
        finally
        {
            lock (_gate)
            {
                if (ReferenceEquals(_refresh, request))
                {
                    _refresh = null;
                    _view = _view with
                    {
                        IsRefreshing = false,
                        Phase = _view.Snapshot != null ? SpotifySessionPhase.Ready
                            : _view.Problem == SpotifyReadProblem.None ? SpotifySessionPhase.Ready : SpotifySessionPhase.Unavailable
                    };
                }
            }
            request.Dispose();
        }
    }

    /// <summary>Read one visible playlist, without treating an access denial as empty.</summary>
    public async Task<bool> RefreshPlaylistAsync(string playlistId, CancellationToken ct = default)
    {
        if (ct.IsCancellationRequested) return false;
        Request request;
        Request? retired;
        lock (_gate)
        {
            if (_source == null || _account == null || _refresh != null || PlaylistAt(_view.Snapshot, playlistId) < 0)
                return false;
            _details.TryGetValue(playlistId, out retired);
            _details[playlistId] = request = new Request(_account, _source, ct);
            ApplyPins();
        }
        retired?.Cancel();
        List<Request> revokedDetails = [];
        try
        {
            SpotifyPlaylist? result = null;
            SpotifyReadProblem failure = SpotifyReadProblem.None;
            try
            {
                result = await request.Source.ReadPlaylistAsync(playlistId, request.Token).ConfigureAwait(false);
                if (result == null) failure = SpotifyReadProblem.InvalidResponse;
            }
            catch (Exception error) when (SourceProblem(error, request.Token) is { } problem) { failure = problem; }

            lock (_gate) if (!IsCurrentDetail(playlistId, request)) return false;
            if (result != null) result = SpotifyLibraryIntegrity.Freeze(result);
            lock (_gate)
            {
                if (!IsCurrentDetail(playlistId, request)) return false;
                _details.Remove(playlistId);
                if (NeedsReauthorization(failure) || (result != null
                    && (NeedsReauthorization(result.Tracks.Problem)
                        || (result.AccountId is { Length: > 0 } && result.AccountId != request.Account))))
                {
                    revokedDetails = DetachRequests();
                    Revoke(SpotifyReadProblem.Reconnect);
                    return true;
                }

                var snapshot = _view.Snapshot!;
                int index = PlaylistAt(snapshot, playlistId);
                if (index < 0) return false;
                var items = snapshot.Playlists.Items.ToArray();
                var current = items[index];
                if (failure == SpotifyReadProblem.None && result != null && result.Id == playlistId
                    && (result.AccountId == request.Account || (result.AccountId == null
                        && result.Tracks.Status == SpotifyReadStatus.Unavailable
                        && result.Tracks.Problem != SpotifyReadProblem.None)))
                {
                    // Retain the verified playlist header if a scoped denial returned
                    // no data. It remains a known playlist with unreadable items.
                    var content = result.AccountId == request.Account
                        ? result.Tracks
                        : new SpotifyCollection<SpotifyTrackSlot>(SpotifyReadStatus.Unavailable, [], null,
                            result.Tracks.Problem, result.Tracks.RetryAfter);
                    items[index] = current with
                    {
                        Tracks = KeepVerified(content, current.Tracks),
                        SnapshotId = result.SnapshotId ?? current.SnapshotId
                    };
                }
                else
                {
                    items[index] = current with
                    {
                        Tracks = KeepVerified(new SpotifyCollection<SpotifyTrackSlot>(SpotifyReadStatus.Unavailable, [],
                            null, failure == SpotifyReadProblem.None ? SpotifyReadProblem.InvalidResponse : failure), current.Tracks)
                    };
                }
                snapshot = snapshot with { Playlists = snapshot.Playlists with { Items = Array.AsReadOnly(items) } };
                _view = _view with { Snapshot = snapshot, IsStale = _view.Problem != SpotifyReadProblem.None || HasStale(snapshot) };
                ApplyPins();
                return true;
            }
        }
        catch (OperationCanceledException) when (request.Token.IsCancellationRequested) { return false; }
        finally
        {
            lock (_gate)
            {
                if (_details.TryGetValue(playlistId, out var existing) && ReferenceEquals(existing, request))
                {
                    _details.Remove(playlistId);
                    ApplyPins();
                }
            }
            request.Dispose();
            Cancel(revokedDetails);
        }
    }

    private void ApplyPins()
    {
        var known = _view.Snapshot?.Playlists.Items.Select(p => p.Id).ToHashSet(StringComparer.Ordinal);
        _view = _view with
        {
            PinnedPlaylistIds = known == null ? [] : Array.AsReadOnly(_pins.Where(known.Contains).ToArray()),
            LoadingPlaylistIds = Array.AsReadOnly(_details.Keys.ToArray())
        };
    }

    private static int PlaylistAt(SpotifyLibrarySnapshot? snapshot, string id)
    {
        if (snapshot == null) return -1;
        for (int i = 0; i < snapshot.Playlists.Items.Count; i++)
            if (snapshot.Playlists.Items[i].Id == id) return i;
        return -1;
    }

    private static SpotifyLibraryViewState Present(SpotifyLibrarySnapshot snapshot) =>
        new(snapshot.Problem == SpotifyReadProblem.None ? SpotifySessionPhase.Ready : SpotifySessionPhase.Unavailable,
            snapshot.Problem == SpotifyReadProblem.None ? snapshot : null, false)
        { Problem = snapshot.Problem, RetryAfter = snapshot.RetryAfter, IsStale = HasStale(snapshot) };

    private static bool HasStale(SpotifyLibrarySnapshot snapshot) => snapshot.Playlists.IsStale
        || snapshot.SavedTracks.IsStale || snapshot.Playlists.Items.Any(playlist => playlist.Tracks.IsStale);

    private static SpotifyCollection<T> KeepVerified<T>(SpotifyCollection<T> latest, SpotifyCollection<T> prior)
    {
        // Preserve only an earlier authoritative collection in this account, and
        // label it stale. Scope denial/removal never falls back to cached metadata.
        if (prior.Status != SpotifyReadStatus.Complete && !prior.IsStale) return latest;
        if ((latest.Status is SpotifyReadStatus.Partial or SpotifyReadStatus.Truncated
                && (latest.Problem == SpotifyReadProblem.None || Transient(latest.Problem)))
            || (latest.Status == SpotifyReadStatus.Unavailable && Transient(latest.Problem)))
            return latest with { Items = prior.Items, Total = prior.Total, IsStale = true };
        return latest;
    }

    private static bool NeedsReauthorization(SpotifyReadProblem problem) =>
        problem is SpotifyReadProblem.Reconnect or SpotifyReadProblem.Denied;

    private static bool Transient(SpotifyReadProblem problem) =>
        problem is SpotifyReadProblem.Network or SpotifyReadProblem.Busy or SpotifyReadProblem.Quota
            or SpotifyReadProblem.InvalidResponse;

    private void Revoke(SpotifyReadProblem reason)
    {
        _source = null;
        _account = null;
        _pins.Clear();
        _view = new SpotifyLibraryViewState(SpotifySessionPhase.Unavailable, null, false) { Problem = reason };
    }

    private static SpotifyLibrarySnapshot FailedSnapshot(SpotifyReadProblem problem) => new(
        "", SpotifyCollection<SpotifyPlaylist>.NotRequested, SpotifyCollection<SpotifyTrackSlot>.NotRequested, problem);

    private List<Request> DetachRequests()
    {
        var requests = _details.Values.ToList();
        if (_refresh != null) requests.Add(_refresh);
        _refresh = null;
        _details.Clear();
        return requests;
    }

    private bool IsCurrent(Request chosen, Request? active) => ReferenceEquals(chosen, active)
        && !chosen.Token.IsCancellationRequested && chosen.Account == _account && ReferenceEquals(chosen.Source, _source);

    private bool IsCurrentDetail(string playlistId, Request chosen) =>
        _details.TryGetValue(playlistId, out var active) && IsCurrent(chosen, active);

    private static SpotifyReadProblem? SourceProblem(Exception error, CancellationToken token) => error switch
    {
        OperationCanceledException => token.IsCancellationRequested ? null : SpotifyReadProblem.Network,
        UnauthorizedAccessException => SpotifyReadProblem.Reconnect,
        InvalidDataException or FormatException => SpotifyReadProblem.InvalidResponse,
        IOException or TimeoutException => SpotifyReadProblem.Network,
        _ => null
    };

    private static void Cancel(IEnumerable<Request> requests)
    {
        foreach (var request in requests) request.Cancel();
    }

    private sealed class Request : IDisposable
    {
        private readonly CancellationTokenSource _cancellation;
        private readonly object _cancelGate = new();
        private Task? _canceling;
        private bool _disposed;

        public Request(string account, ISpotifyLibrarySource source, CancellationToken external)
        {
            Account = account;
            Source = source;
            _cancellation = CancellationTokenSource.CreateLinkedTokenSource(external);
            Token = _cancellation.Token;
        }

        public string Account { get; }
        public ISpotifyLibrarySource Source { get; }
        public CancellationToken Token { get; }

        public void Cancel()
        {
            lock (_cancelGate)
            {
                if (_disposed || _canceling != null) return;
                // Signal synchronously, run any adapter callbacks asynchronously.
                _canceling = _cancellation.CancelAsync();
            }
        }

        public void Dispose()
        {
            Task? canceling;
            lock (_cancelGate)
            {
                if (_disposed) return;
                _disposed = true;
                canceling = _canceling;
            }
            if (canceling == null) _cancellation.Dispose();
            else _ = DisposeWhenCanceled(canceling);
        }

        private async Task DisposeWhenCanceled(Task canceling)
        {
            try { await canceling.ConfigureAwait(false); }
            catch (AggregateException) { } // adapter callbacks never block disconnect
            finally { _cancellation.Dispose(); }
        }
    }
}
