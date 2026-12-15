using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Call on the installed CI runner after capture of an already loaded synthetic Spotify route.
    // Synthetic fixtures intentionally never contact Spotify's CDN.
    private object CheckSpotifyArtworkLayoutSmoke()
    {
        if (!_smoke || !_spotifyFixture || _screen!="spotify")
            throw new InvalidOperationException("Spotify artwork layout smoke requires the isolated Spotify fixture.");
        if (_key==null)
        {
            var rows=FindSpotifyControls(Shell,"SpotlessSpotifyPlaylistRow");
            var covers=FindSpotifyControls(Shell,"SpotlessSpotifyPlaylistArtwork");
            RequireUi(rows.Length>=2&&rows.Length==covers.Length&&covers.All(x=>x.IsLoaded&&x.ActualHeight>=95),
                "The playlist index lacks its responsive cover cards.");
            return new { playlistCards=rows.Length, artwork="local placeholder geometry only" };
        }
        var hero=FindUi(Shell,"SpotlessSpotifyPlaylistHero")??throw new InvalidOperationException("Missing Spotify hero.");
        var heroCover=FindUi(hero,"SpotlessSpotifyHeroArtwork")??throw new InvalidOperationException("Missing Spotify hero cover.");
        var rowsDetail=FindSpotifyControls(Shell,"SpotlessSpotifyTrackRow");
        var coversDetail=FindSpotifyControls(Shell,"SpotlessSpotifyTrackArtwork");
        var heroBounds=heroCover.TransformToVisual(hero).TransformBounds(new global::Windows.Foundation.Rect(
            0,0,heroCover.ActualWidth,heroCover.ActualHeight));
        RequireUi(heroCover.ActualWidth>=120&&heroBounds.Left>=0&&heroBounds.Right<=hero.ActualWidth+.5&&
            rowsDetail.Length>0&&rowsDetail.Length==coversDetail.Length&&coversDetail.All(x=>x.ActualHeight>=30),
            "Spotify hero or cover rows are clipped or missing.");
        return new{heroWidth=heroCover.ActualWidth,tracks=rowsDetail.Length,artwork="local placeholder geometry only"};
    }
}
