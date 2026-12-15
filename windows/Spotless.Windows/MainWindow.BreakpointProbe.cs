using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using System.Text.Json;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // The hosted desktop normally clamps to ~1024px. Exercise real WinUI layout at
    // explicit DIP widths, not a pretended large physical display or DPI switch.
    private async Task ProbeLocalBreakpointsAsync(string evidence)
    {
        RequireUi(_smoke && Environment.GetEnvironmentVariable("RUNNER_ENVIRONMENT") == "github-hosted",
            "Synthetic layouts only on disposable runner.");
        var w = Shell.Width;
        var h = Shell.Height;
        var priorScreen = _screen;
        var priorKey = _key;
        var savedPlaylist=_state.Playlists.First();
        var observations=new List<object>();
        var notes=new List<string>();
        var shots=new Dictionary<string,string>();
        var hostWidth=Shell.ActualWidth;
        var hostHeight=Shell.ActualHeight;
        var ready=0;
        try
        {
            bool Has(string name) => FindSpotifyButton(Shell,name) is { IsEnabled:true, IsLoaded:true, ActualWidth:>0,ActualHeight:>0 };
            foreach(int width in new[]{428,649,650,879,880,1109,1110,1440})
            {
                Navigate("home",remember:false);
                Shell.Width = width;
                Shell.Height = width < 880 ? 620 : 900;
                await Task.Delay(150);
                Shell.UpdateLayout();
                await Task.Delay(65);
                var actual=Shell.ActualWidth;
                var layout=_layout;
                var expected=width<650?0:width<880?1:width<1110?2:3;
                if (Math.Abs(actual-width)>1 || expected!=layout)
                {
                    notes.Add($"Requested {width} DIP, actual {actual}, expected layout {expected}, observed {layout} (not exercised).");
                    continue;
                }
                ++ready;
                var homePlaylist=Has(savedPlaylist.Name)||Has("Playlists");
                var homeLiked=Has("Liked Songs");
                var toolSettings=Has("Settings & library")||Has("Settings");
                var openLibrary=Has("Library");
                var player=Has("Open player");
                var queue=Has("Queue");
                var wide=Has("Shuffle") && Has("Repeat");
                var upNext = FindSpotifyText(Shell,"Up next");
                if(width==1440)shots["wide-home"]=await CaptureAsync("wide-home",evidence);
                Navigate("library",remember:false);
                await Task.Delay(75);
                Shell.UpdateLayout();
                var localLibraryPlaylist=Has(savedPlaylist.Name)||Has("Playlists");
                var libraryLiked=Has("Liked Songs");
                var librarySpotify=Has("Open Spotify library");
                if(width==650)shots["narrow-library"]=await CaptureAsync("narrow-library",evidence);
                observations.Add(new {width,actual,layout,toolSettings,openLibrary,homePlaylist,homeLiked,
                    localLibraryPlaylist,libraryLiked,librarySpotify,player,queue,wide,upNext});
                if(!homePlaylist && !localLibraryPlaylist)
                    notes.Add($"No local playlist selector on Home or Library at {width} DIP");
                if(!homeLiked && !libraryLiked)
                    notes.Add($"No Liked Songs button on Home or Library at {width} DIP");
                if(!toolSettings || !openLibrary || !player || !queue || !librarySpotify)
                    notes.Add($"Missing primary control at {width} DIP");
                if(width>=1110 && (!upNext || !wide))
                    notes.Add($"Expected wide layout controls missing at {width} DIP");
                if(width==1440)
                {
                    Navigate("playlist",savedPlaylist.Id.ToString("D"),remember:false);
                    shots["wide-playlist"]=await CaptureAsync("wide-playlist",evidence);
                    _=CheckPlaylistBounds();
                    Navigate("player",remember:false);
                    shots["wide-player"]=await CaptureAsync("wide-player",evidence);
                }
            }
        }
        catch(Exception ex)
        {
            notes.Add("Probe incomplete: "+ex.GetType().Name+": "+ex.Message);
        }
        finally
        {
            Shell.Width=w;
            Shell.Height=h;
            await Task.Delay(180);
            Navigate(priorScreen,priorKey,remember:false);
            Shell.UpdateLayout();
            var json=JsonSerializer.Serialize(new {
                scope="Installed WinUI, explicit XAML root size; not a physical display, DPI switch or hardware test",
                hostWidth,hostHeight,dpiScale=Shell.XamlRoot.RasterizationScale,ready,observations,notes,shots
            });
            await File.WriteAllTextAsync(Path.Combine(evidence,"breakpoints.json"),json);
            File.AppendAllText(Path.Combine(evidence,"qa-phases.log"),"Breakpoints: "+json+Environment.NewLine);
        }
    }
}
