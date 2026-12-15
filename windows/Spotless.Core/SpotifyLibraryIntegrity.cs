namespace Spotless.Core;

internal static class SpotifyLibraryIntegrity
{
    private const int CollectionLimit = 100_000;

    public static SpotifyLibrarySnapshot Freeze(SpotifyLibrarySnapshot snapshot)
    {
        var source = snapshot.Playlists;
        var ids = new HashSet<string>(StringComparer.Ordinal);
        bool malformed = false;
        var playlistRows = new List<SpotifyPlaylist>();
        int visited = 0;
        if (MayContainItems(source?.Status))
            foreach (var playlist in source!.Items ?? [])
            {
                if (visited++ == CollectionLimit) { malformed = true; break; }
                if (playlist == null || string.IsNullOrWhiteSpace(playlist.Id) || !ids.Add(playlist.Id)
                    || (playlist.AccountId is { Length: > 0 } && playlist.AccountId != snapshot.AccountId))
                    malformed = true;
                else playlistRows.Add(Freeze(playlist));
            }

        var lists = Build(source, playlistRows, malformed);
        var saved = Freeze(snapshot.SavedTracks);
        var global = CleanProblem(snapshot.Problem);
        if (global == SpotifyReadProblem.None)
        {
            // A source may detect expired authorization while fetching a section,
            // after it had successfully checked the account. Fail closed.
            if (lists.Problem is SpotifyReadProblem.Reconnect or SpotifyReadProblem.Denied) global = lists.Problem;
            else if (saved.Problem is SpotifyReadProblem.Reconnect or SpotifyReadProblem.Denied) global = saved.Problem;
        }
        return new SpotifyLibrarySnapshot(snapshot.AccountId ?? "", lists, saved,
            global, snapshot.RetryAfter);
    }

    public static SpotifyPlaylist Freeze(SpotifyPlaylist playlist) => playlist with
    {
        SpotifyLink = SpotifyServiceLink(playlist.SpotifyLink),
        Artwork = SpotifyArtworkUri.IsAllowed(playlist.Artwork) ? playlist.Artwork : null,
        Tracks = Freeze(playlist.Tracks)
    };

    private static SpotifyCollection<SpotifyTrackSlot> Freeze(SpotifyCollection<SpotifyTrackSlot>? source)
    {
        bool malformed = false;
        var items = new List<SpotifyTrackSlot>();
        if (MayContainItems(source?.Status))
            foreach (var slot in source!.Items ?? [])
            {
                if (items.Count == CollectionLimit) { malformed = true; break; }
                if (slot == null)
                {
                    // Explicit null slot from Spotify is not a dropped row; keep its occurrence.
                    items.Add(new SpotifyTrackSlot(items.Count, null, null, null, null, null, SpotifyItemStatus.Unavailable));
                    continue;
                }
                if (slot.Position != items.Count) { malformed = true; break; }
                var status = Enum.IsDefined(slot.Status) ? slot.Status : SpotifyItemStatus.Unknown;
                if (status == SpotifyItemStatus.Listed && string.IsNullOrWhiteSpace(slot.Id)) status = SpotifyItemStatus.Unknown;
                items.Add(slot with
                {
                    Id = status == SpotifyItemStatus.LocalFile ? null : slot.Id,
                    Status = status,
                    SpotifyLink = status == SpotifyItemStatus.LocalFile ? null : SpotifyServiceLink(slot.SpotifyLink),
                    AlbumId = status == SpotifyItemStatus.Listed && SpotifyArtworkUri.IsCatalogId(slot.AlbumId) ? slot.AlbumId : null,
                    AlbumArtwork = status == SpotifyItemStatus.Listed && SpotifyArtworkUri.IsAllowed(slot.AlbumArtwork)
                        ? slot.AlbumArtwork : null,
                    Duration = slot.Duration < TimeSpan.Zero ? null : slot.Duration
                });
            }
        return Build(source, items, malformed);
    }

    private static SpotifyCollection<T> Build<T>(SpotifyCollection<T>? source, List<T> items, bool malformed)
    {
        var status = source?.Status ?? SpotifyReadStatus.Unavailable;
        var problem = CleanProblem(source?.Problem ?? SpotifyReadProblem.InvalidResponse);
        var total = source?.Total;
        if (total < 0) { total = null; malformed = true; }
        if (!Enum.IsDefined(status)) { status = SpotifyReadStatus.Unavailable; malformed = true; }
        if (status == SpotifyReadStatus.Complete)
        {
            if (source?.Items == null || (total != null && total != items.Count)) malformed = true;
            else total ??= items.Count;
        }
        else if (total < items.Count) malformed = true;
        if (malformed)
        {
            status = items.Count == 0 ? SpotifyReadStatus.Unavailable : SpotifyReadStatus.Partial;
            if (problem == SpotifyReadProblem.None) problem = SpotifyReadProblem.InvalidResponse;
        }
        if (status == SpotifyReadStatus.Complete && problem != SpotifyReadProblem.None)
            status = items.Count == 0 ? SpotifyReadStatus.Unavailable : SpotifyReadStatus.Partial;
        if (problem is SpotifyReadProblem.Reconnect or SpotifyReadProblem.Denied or SpotifyReadProblem.MissingScope)
        {
            status = SpotifyReadStatus.Unavailable;
            items.Clear();
        }
        return new SpotifyCollection<T>(status, items.AsReadOnly(), total, problem, source?.RetryAfter);
    }

    private static bool MayContainItems(SpotifyReadStatus? status) =>
        status is SpotifyReadStatus.Complete or SpotifyReadStatus.Partial or SpotifyReadStatus.Truncated;

    private static SpotifyReadProblem CleanProblem(SpotifyReadProblem problem) =>
        Enum.IsDefined(problem) ? problem : SpotifyReadProblem.InvalidResponse;

    private static bool IsSafeHttps(Uri? uri) => uri is { IsAbsoluteUri: true, IsDefaultPort: true, UserInfo.Length: 0 }
        && uri.Scheme == Uri.UriSchemeHttps;

    private static Uri? SpotifyServiceLink(Uri? uri) =>
        IsSafeHttps(uri) && uri!.IdnHost == "open.spotify.com" ? uri : null;

}
