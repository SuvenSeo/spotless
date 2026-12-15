namespace Spotless.Core;

/// <summary>Read-only metadata states. None of these values indicates local playback.</summary>
public enum SpotifyReadStatus
{
    NotRequested,
    Complete,
    Partial,      // interrupted/inconsistent page sequence, never authoritative
    Truncated,    // intentional client limit, never authoritative
    Unavailable
}

public enum SpotifyReadProblem
{
    None,
    NotConfigured,
    Denied,
    Reconnect,
    MissingScope,
    Restricted,
    UnsupportedEditorial,
    Unavailable,
    Busy,
    Quota,
    InvalidResponse,
    Network
}

public enum SpotifyItemStatus
{
    Unknown,
    Listed,      // catalog metadata only, not a guarantee that Spotify will play it
    Unavailable,
    Restricted,
    LocalFile,   // Spotify's "local file" placeholder, not a path on this PC
    Unsupported
}

public sealed record SpotifyCollection<T>(
    SpotifyReadStatus Status,
    IReadOnlyList<T> Items,
    int? Total = null,
    SpotifyReadProblem Problem = SpotifyReadProblem.None,
    DateTimeOffset? RetryAfter = null,
    bool IsStale = false)
{
    public static SpotifyCollection<T> NotRequested { get; } = new(SpotifyReadStatus.NotRequested, []);
    public bool IsVerifiedEmpty => !IsStale && Status == SpotifyReadStatus.Complete && Items.Count == 0 && Total == 0;
}

/// <summary>Position is a zero-based raw occurrence, not the Spotify ID or a local queue ID.</summary>
public sealed record SpotifyTrackSlot(
    int Position,
    string? Id,
    string? Title,
    string? Artist,
    string? Album,
    Uri? SpotifyLink,
    SpotifyItemStatus Status,
    TimeSpan? Duration = null,
    DateTimeOffset? AddedAt = null,
    Uri? AlbumArtwork = null,
    string? AlbumId = null);

/// <summary>Policy for image URLs explicitly returned in Spotify metadata; no searching or cross-service artwork.</summary>
public static class SpotifyArtworkUri
{
    public static bool IsAllowed(Uri? uri) => uri is
        {
            IsAbsoluteUri: true, IsDefaultPort: true, UserInfo.Length: 0, Fragment.Length: 0
        } &&
        uri.Scheme == Uri.UriSchemeHttps &&
        uri.IdnHost is "i.scdn.co" or "mosaic.scdn.co" or "image-cdn-ak.spotifycdn.com" or "image-cdn-fa.spotifycdn.com" &&
        uri.OriginalString.Length <= 2048 &&
        uri.OriginalString.StartsWith("https://" + uri.IdnHost + "/", StringComparison.Ordinal) &&
        !uri.OriginalString.Any(c => char.IsWhiteSpace(c) || char.IsControl(c) || c == '\\');

    public static bool IsCatalogId(string? value) =>
        value is { Length: 22 } && value.All(char.IsAsciiLetterOrDigit);
}

/// <summary>The official API exposes a flat index; no Spotify folder hierarchy is inferred.</summary>
public sealed record SpotifyPlaylist(
    string Id,
    string Name,
    string? OwnerName,
    Uri? SpotifyLink,
    Uri? Artwork,
    SpotifyCollection<SpotifyTrackSlot> Tracks,
    string? SnapshotId = null,
    string? AccountId = null);

/// <summary>Independent from the local catalogue, favorites, playlists and playback queue.</summary>
public sealed record SpotifyLibrarySnapshot(
    string AccountId,
    SpotifyCollection<SpotifyPlaylist> Playlists,
    SpotifyCollection<SpotifyTrackSlot> SavedTracks,
    SpotifyReadProblem Problem = SpotifyReadProblem.None,
    DateTimeOffset? RetryAfter = null);

/// <summary>
/// An already-authorized, official metadata source. The account identifier is the verified
/// immutable ID, not a display name, email or user-supplied label. No credentials or
/// audio leave this adapter. Detail success must carry the verified account ID.
/// </summary>
public interface ISpotifyLibrarySource
{
    Task<SpotifyLibrarySnapshot> ReadAsync(CancellationToken ct = default);
    Task<SpotifyPlaylist> ReadPlaylistAsync(string id, CancellationToken ct = default);
}

public enum SpotifySessionPhase { SignedOut, Loading, Ready, Unavailable }

/// <summary>
/// A replace-only, read-only view. IsStale refers to a transient refresh failure in
/// the same verified session. Never render references retained from a prior session.
/// </summary>
public sealed record SpotifyLibraryViewState(
    SpotifySessionPhase Phase,
    SpotifyLibrarySnapshot? Snapshot,
    bool IsRefreshing)
{
    public SpotifyReadProblem Problem { get; init; }
    public DateTimeOffset? RetryAfter { get; init; }
    public bool IsStale { get; init; }
    public IReadOnlyList<string> PinnedPlaylistIds { get; init; } = [];
    public IReadOnlyList<string> LoadingPlaylistIds { get; init; } = [];
}
