using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using System.Text.Json;
using Spotless.Core;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Installed disposable-CI test only; reuse the real WinUI peers and the existing
    // fixture profile. Do not send global input, open user files or make API calls.
    private async Task CheckExtendedUiAsync(Track first, string evidence)
    {
        RequireUi(_smoke && Environment.GetEnvironmentVariable("RUNNER_ENVIRONMENT") == "github-hosted", "Isolated CI only.");
        var originalSize = AppWindow.Size;
        var previousQuery = _query;
        var originalItems = _queue.Items.ToArray();
        var originalId = _queue.Current?.Id;
        var originalVolume = _audio.Volume;
        var originalArtistTab = _showArtists;
        var actions = new List<string>();
        var sizes = new List<object>();
        var scrolls = new List<object>();
        var geometry = new List<object>();
        var images = new Dictionary<string,string>();
        var probes = new List<string>();
        var focusCount = 0;
        var seen = new HashSet<string>(StringComparer.Ordinal);
        void Mark(string message) => File.AppendAllText(Path.Combine(evidence,"qa-phases.log"), "Deep UI: "+message+Environment.NewLine);
        async Task Settle(int milliseconds = 65)
        {
            await Task.Delay(milliseconds);
            Shell.UpdateLayout();
        }
        async Task Resize(int width, int height)
        {
            AppWindow.Resize(new global::Windows.Graphics.SizeInt32(width, height));
            await Settle(280);
            sizes.Add(new { width, height, actualDipWidth=Shell.ActualWidth, actualDipHeight=Shell.ActualHeight,
                dpiScale=Shell.XamlRoot.RasterizationScale, layout=_layout });
        }
        async Task Press(string label, Func<bool> arrived, bool content = false)
        {
            Button? Get() => FindSpotifyButton(content ? _motionFrame : Shell, label);
            await WaitSpotifyUiAsync(() => Get() is { IsLoaded:true, IsEnabled:true, ActualWidth:>0, ActualHeight:>0 },
                "Deep UI button not ready on "+_screen+": "+label);
            var button = Get()!;
            RequireUi(button.IsTabStop && button.Focus(FocusState.Keyboard) && button.FocusState==FocusState.Keyboard,
                "Native keyboard focus failed on "+_screen+": "+label);
            ++focusCount;
            var from = _screen;
            InvokeSpotifyButton(button);
            await WaitSpotifyUiAsync(arrived, "Native action missing from "+from+": "+label);
            await Settle(30);
            actions.Add(from+" / "+label+" -> "+_screen);
        }
        async Task Scroll(string label, DependencyObject source)
        {
            await Settle(120);
            ScrollViewer? Find() => VisibleUi<ScrollViewer>(source).Where(x=>x.VerticalScrollMode!=ScrollMode.Disabled)
                .OrderByDescending(x=>x.ScrollableHeight).FirstOrDefault();
            await WaitSpotifyUiAsync(() => Find() is { ScrollableHeight:>8, ActualHeight:>16 }, "No usable scroll range for "+label);
            var viewer = Find()!;
            var end = viewer.ScrollableHeight;
            viewer.ChangeView(null, end, null, true);
            await WaitSpotifyUiAsync(() => viewer.VerticalOffset>=end-2, label+" would not scroll to end");
            var offset = viewer.VerticalOffset;
            viewer.ChangeView(null, 0, null, true);
            await WaitSpotifyUiAsync(() => viewer.VerticalOffset<2, label+" would not scroll back to the start");
            scrolls.Add(new {label, end, offset, viewport=viewer.ViewportHeight});
        }
        // Inspect touchable content outside scrolling containers. Compare button
        // geometry to its page, not the original requested desktop resolution.
        void Bounds(string label, FrameworkElement control, FrameworkElement area)
        {
            var box = control.TransformToVisual(area).TransformBounds(
                new global::Windows.Foundation.Rect(0,0,control.ActualWidth,control.ActualHeight));
            var clipped = box.Y < -1 || box.X < -1 || box.Right > area.ActualWidth+1 || box.Bottom > area.ActualHeight+1;
            geometry.Add(new {label,box.X,box.Y,box.Width,box.Height,areaWidth=area.ActualWidth,areaHeight=area.ActualHeight,clipped});
            if (clipped) probes.Add(label+" outside page at "+Shell.ActualWidth+"x"+Shell.ActualHeight+" DIP");
        }
        async Task Shot(string label) => images[label] = await CaptureAsync(label,evidence);

        try
        {
            Mark("short welcome, CTA focus and scroll, rapid carousel wrap");
            Navigate("home");
            await Resize(500,460);
            await Press("Settings & library",()=>_screen=="settings");
            await Scroll("settings", _motionFrame!);
            await Press("Open Welcome",()=>_screen=="welcome",true);
            await Shot("deep-welcome-short");
            await Scroll("welcome", Shell);
            RequireUi(_welcomeConnectButton is { IsEnabled:false } && _welcomeAddButton is { IsEnabled:true } &&
                _welcomeDemoButton is { IsEnabled:true } && _welcomeSkipButton is { IsEnabled:true },
                "Sign-in configuration disabled local setup or allowed a phantom connection.");
            if (!Ui.HighContrast)
            {
                _motion.SetSmokeEffects(true);
                for (int pass=0;pass<10;pass++)
                {
                    int expected=(_welcomeGallerySelection+1)%WelcomeCovers.Length;
                    await Press("Next album cover",()=>_welcomeGallerySelection==expected);
                    var cards=Enumerable.Range(0,WelcomeCovers.Length)
                        .Select(i=>FindUi(Shell,"SpotlessWelcomeCover"+i) as Button).ToArray();
                    RequireUi(cards.All(c=>c is {IsLoaded:true}) && cards.Count(c=>c!.IsTabStop)==1 &&
                        cards[expected]!.IsTabStop && AutomationProperties.GetItemStatus(cards[expected]!)=="Selected" &&
                        FindUi(Shell,"SpotlessWelcomeCoverCredit") is HyperlinkButton credit &&
                        AutomationProperties.GetName(credit).StartsWith(WelcomeCovers[expected].Title,StringComparison.Ordinal),
                        "Selection, credits and keyboard tab stop diverged during rapid carousel input.");
                    seen.Add(WelcomeCovers[expected].Title);
                }
                _motion.SetSmokeEffects(false);
                await Settle(370);
                foreach(int i in Enumerable.Range(0,WelcomeCovers.Length))
                {
                    var card = (Button)FindUi(Shell,"SpotlessWelcomeCover"+i)!;
                    await WaitSpotifyUiAsync(()=> VisibleUi<Border>(card).Any(b=>b.Background is ImageBrush
                        { ImageSource:BitmapImage { PixelWidth:>0, PixelHeight:>0 } }),
                        "Welcome cover did not decode: "+i);
                }
            }
            await Press("Continue without Spotify",()=>_screen=="home");
            await Scroll("home",_motionFrame!);

            Mark("short local library, artist, album, real Back and debounced search");
            await Press("Library",()=>_screen=="library");
            await Scroll("albums",_motionFrame!);
            await Press("Artists",()=>_showArtists,true);
            var artist=_artists.First(a=>a.Tracks.Any(t=>t.Id==first.Id));
            await Press(artist.Name,()=>_screen=="artist"&&_key==artist.Name,true);
            await Settle();
            RequireUi(FindUi(Shell,"SpotlessCollectionHero") is { IsLoaded:true } &&
                FindSpotifyButton(_motionFrame,"Play "+first.Title)!=null,"Artist was not the expected detail page.");
            await Press("Back",()=>_screen=="library"&&_showArtists);
            await Press("Albums",()=>!_showArtists,true);
            var album=_albums.First(a=>a.Tracks.Any(t=>t.Id==first.Id));
            await Press(album.Title,()=>_screen=="album"&&_key==album.Tracks[0].Id,true);
            RequireUi(FindSpotifyText(Shell,"Tracklist") && FindSpotifyButton(_motionFrame,"Play "+first.Title)!=null,
                "Album track list or requested occurrence missing.");
            await Scroll("album",_motionFrame!);
            await Press("Back",()=>_screen=="library");
            await Press("Search",()=>_screen=="search" && _searchBox is {IsLoaded:true});
            var input=_searchBox!;
            RequireUi(input.Focus(FocusState.Keyboard) && AutomationProperties.GetName(input)=="Search your music","Unlabeled search or no focus.");
            input.Text="nothing-முயற்சி-231";
            await WaitSpotifyUiAsync(()=>FindSpotifyText(Shell,"No matches in your local library."),"Empty native-script search result missing.");
            for(int i=0;i<20;i++)input.Text=i%2==0 ? "no-results-" + i : first.Title;
            await WaitSpotifyUiAsync(()=>FindSpotifyButton(_searchHost,"Play "+first.Title) is { IsLoaded:true },
                "Search did not settle on the final input.");
            await Press("Back",()=>_screen=="library");
            await Resize(810,490);
            await Press("Forward",()=>_screen=="search" && _searchBox?.Text==first.Title);
            await WaitSpotifyUiAsync(()=>FindSpotifyButton(_searchHost,"Play "+first.Title)!=null, "Forward lost the search result.");
            await Press("Back",()=>_screen=="library");
            Mark("player, lyrics, queue, compact and motion cancellation");
            _motion.SetSmokeEffects(true);
            await Press("Open player",()=>_screen=="player");
            await Press("Queue",()=>_screen=="queue");
            _motion.SetSmokeEffects(false);
            RequireUi(!_motion.HasOwner && !Ui.Motion,"In-flight queue transition failed to settle.");
            await Scroll("queue",_motionFrame!);
            await Press("Lyrics",()=>_screen=="lyrics" && _lyricScroll is {IsLoaded:true});
            await Scroll("lyrics",_motionFrame!);
            _followLyrics=false; // Manual-scroll state, without operating an OS mouse.
            await Press("Follow current line",()=>_followLyrics,true);
            await Press("Now Playing",()=>_screen=="player");
            await Press("Compact player",()=>_screen=="mini");
            await Press("Return to full player",()=>_screen=="player");
            await Press("Spotless home",()=>_screen=="home");

            Mark("short landscape clipping probes");
            await Resize(978,460);
            await Press("View album",()=>_screen=="album"&&_key==first.Id,true);
            await Shot("deep-album-short");
            if (_layout>=2)
            {
                foreach (var label in new[]{"Play","Shuffle"})
                    if(FindSpotifyButton(_motionFrame,label) is { } b) Bounds("Album "+label,b,_motionFrame!);
            }
            await Press("Open player",()=>_screen=="player");
            await Press("Queue",()=>_screen=="queue");
            await Shot("deep-queue-short");
            if(FindSpotifyButton(_motionFrame,"Like this track") is { } favorite)
                Bounds("Queue favorite",favorite,_motionFrame!);
            await Press("Lyrics",()=>_screen=="lyrics" && _lyricScroll is {IsLoaded:true});
            await Shot("deep-lyrics-short");
            if(FindSpotifyButton(_motionFrame,"Like this track") is { } like)
                Bounds("Lyrics favorite",like,_motionFrame!);
            await Press("Spotless home",()=>_screen=="home");
            RequireUi(_queue.Items.SequenceEqual(originalItems) && _queue.Current?.Id == originalId &&
                !_audio.IsPlaying && !_audio.WantsPlay && Math.Abs(_audio.Volume-originalVolume)<.0005,
                "Visual exploration changed queue occurrence, audio or volume.");
            Mark("scoped UI checks completed");
        }
        finally
        {
            _motion.SetSmokeEffects(null);
            _showArtists=originalArtistTab;
            _query=previousQuery;
            AppWindow.Resize(originalSize);
            await Settle(250);
            Navigate("home",remember:false);
            await File.WriteAllTextAsync(Path.Combine(evidence,"deep-ui.json"),JsonSerializer.Serialize(new {
                actions,focusCount, sizes, scrolls, distinctCovers=seen.Count,geometry, probes,images,
                actualDpiScale=Shell.XamlRoot.RasterizationScale,
                limits="Disposable installed Windows UI Automation and XAML; not physical mouse, keyboard, pointer gestures, multi-monitor DPI changes, audio or account access."
            }));
        }
    }
}

