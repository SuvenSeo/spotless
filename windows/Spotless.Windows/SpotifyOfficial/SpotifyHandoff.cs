using System.Runtime.InteropServices;

namespace Spotless.Windows.SpotifyOfficial;

internal enum SpotifyHandoffKind { Playlist, Track, Album }
internal enum SpotifyHandoffResult { NativeHandlerOpened, OfficialLinkOpened, Failed }

/// <summary>
/// Construct a pair only from verified catalog metadata. Opening the link does not
/// control playback, alter account settings, or report that Spotify played anything.
/// </summary>
internal sealed class SpotifyHandoff
{
    internal Uri NativeLink { get; }
    internal Uri OfficialLink { get; }

    private SpotifyHandoff(string type,string id)
    {
        NativeLink = new Uri("spotify:" + type + ":" + id, UriKind.Absolute);
        OfficialLink = new Uri("https://open.spotify.com/" + type + "/" + id, UriKind.Absolute);
    }

    internal static SpotifyHandoff? ForVerifiedLink(Uri? official, SpotifyHandoffKind kind, string? verifiedId)
    {
        if (verifiedId is not { Length:22 } || !verifiedId.All(char.IsAsciiLetterOrDigit) ||
            official is not { IsAbsoluteUri:true }) return null;
        string? type = kind switch
        {
            SpotifyHandoffKind.Playlist => "playlist", SpotifyHandoffKind.Track => "track", SpotifyHandoffKind.Album => "album", _ => null
        };
        if (type == null) return null;
        var pair = new SpotifyHandoff(type, verifiedId);
        // The source generated this exact public URI from the validated metadata ID.
        // A scheme, path alias, redirect, trailing slash, query, or different ID cannot change it.
        return string.Equals(official.OriginalString,pair.OfficialLink.OriginalString,StringComparison.Ordinal) ? pair : null;
    }

    internal async Task<SpotifyHandoffResult> OpenAsync(Func<Uri,Task<bool>> nativeSupported, Func<Uri,Task<bool>> launch)
    {
        // Keep the caller's UI context for Windows Launcher.
        if (await MayOpenAsync(nativeSupported,NativeLink) && await MayOpenAsync(launch,NativeLink))
            return SpotifyHandoffResult.NativeHandlerOpened;
        return await MayOpenAsync(launch,OfficialLink)
            ? SpotifyHandoffResult.OfficialLinkOpened : SpotifyHandoffResult.Failed;
    }

    private static async Task<bool> MayOpenAsync(Func<Uri,Task<bool>> operation,Uri target)
    {
        try { return await operation(target); }
        catch(Exception e) when(e is COMException or UnauthorizedAccessException or NotSupportedException)
        { return false; }
    }
}
