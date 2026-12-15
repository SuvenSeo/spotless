using System.Diagnostics;
using System.Security.Cryptography;
using System.Text.Json;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Spotless.Windows.Playback;
using global::Windows.Graphics.Imaging;
using global::Windows.Storage.Streams;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Test only the explicitly requested, isolated CI profile. No desktop captures,
    // external accounts, user music or production library are read by this harness.
    private partial void StartSmokeIfRequested()
    {
        if (!_smoke) return;
        if (Environment.GetEnvironmentVariable("RUNNER_TEMP") is not { Length: > 0 } temp ||
            !Path.IsPathFullyQualified(temp) || Environment.GetEnvironmentVariable("GITHUB_ACTIONS") != "true")
        {
            Environment.Exit(2);
            return;
        }
        _ = RunSmokeAsync(Path.Combine(temp, "SpotlessQA"));
    }

    private static void RequireUi(bool condition, string detail)
    {
        if (!condition) throw new InvalidOperationException(detail);
    }

    private static FrameworkElement? FindUi(DependencyObject root, string id)
    {
        if (root is FrameworkElement element && AutomationProperties.GetAutomationId(element) == id) return element;
        for (int i = 0; i < VisualTreeHelper.GetChildrenCount(root); ++i)
            if (FindUi(VisualTreeHelper.GetChild(root, i), id) is { } match) return match;
        return null;
    }

    private static IEnumerable<T> VisibleUi<T>(DependencyObject node) where T : FrameworkElement
    {
        if(node is T item && item.IsLoaded && item.ActualWidth>0 && item.ActualHeight>0 &&
            item.Visibility==Visibility.Visible)yield return item;
        for(int i=0;i<VisualTreeHelper.GetChildrenCount(node);i++)
            foreach(var child in VisibleUi<T>(VisualTreeHelper.GetChild(node,i)))yield return child;
    }

    private object CheckTypeRoles()
    {
        var themeFont=Application.Current.Resources["ContentControlThemeFontFamily"] as FontFamily;
        RequireUi(themeFont?.Source==Ui.BodyFont.Source, "Application default control typography did not load.");
        var family=VisibleUi<TextBlock>(_motionFrame!).Where(t=>!string.IsNullOrWhiteSpace(t.Text))
            .Select(t=>t.FontFamily.Source).ToArray();
        int display=family.Count(f=>f==Ui.DisplayFont.Source), body=family.Count(f=>f==Ui.BodyFont.Source);
        RequireUi(display>0 && body>0,$"Missing display/body roles on {_screen}: {display}/{body}.");
        if(_screen=="search")RequireUi(_searchBox?.FontFamily.Source==Ui.BodyFont.Source,"Search input did not use Plus Jakarta.");
        return new { display,body };
    }

    private object CheckNarrowSpotlight()
    {
        var hero=FindUi(Shell,"SpotlessSpotlightHero") ?? throw new InvalidOperationException("Missing Home Spotlight.");
        var cover=FindUi(hero,"SpotlessSpotlightArtwork") ?? throw new InvalidOperationException("Missing Spotlight cover.");
        var bounds=cover.TransformToVisual(hero).TransformBounds(
            new global::Windows.Foundation.Rect(0,0,cover.ActualWidth,cover.ActualHeight));
        RequireUi(bounds.Width>=80 && bounds.Height>=80 && bounds.X>=0 && bounds.Y>=0 &&
            bounds.Right<=hero.ActualWidth+.5 && bounds.Bottom<=hero.ActualHeight+.5,
            $"Compact Spotlight art clips at {Shell.ActualWidth} DIP: {bounds} within {hero.ActualWidth}x{hero.ActualHeight}.");
        bool settingsReachable=_layout!=0 || FindUi(Shell,"SpotlessCompactSettings") is { ActualWidth:>=32,ActualHeight:>=32 };
        RequireUi(settingsReachable,"Compact Home lost keyboard/touch access to Settings.");
        return new { artworkWidth=bounds.Width,artworkRight=bounds.Right,settingsReachable };
    }

    private object CheckPlaylistBounds()
    {
        var hero = FindUi(Shell, "SpotlessCollectionHero") ?? throw new InvalidOperationException("Missing playlist hero.");
        var play = FindUi(hero, "SpotlessCollectionPlay") ?? throw new InvalidOperationException("Missing playlist Play.");
        var bounds = play.TransformToVisual(hero).TransformBounds(
            new global::Windows.Foundation.Rect(0, 0, play.ActualWidth, play.ActualHeight));
        // Reserve the internal 16 DIP bottom inset. Checking only the outside edge
        // misses a button that fits the outer card but is clipped inside its content.
        RequireUi(bounds.Width >= 40 && bounds.Height >= 40 && bounds.Left >= 0 && bounds.Top >= 0 &&
            bounds.Right <= hero.ActualWidth + .5 && bounds.Bottom <= hero.ActualHeight - 15,
            $"Clipped Play at {Shell.ActualWidth} DIP: {bounds}, hero {hero.ActualWidth} x {hero.ActualHeight}.");
        var visibleBars = _waveBars.Count(b => b.ActualWidth > 0 && b.ActualHeight > 0);
        RequireUi(visibleBars >= 8, $"Collapsed player waveform at {Shell.ActualWidth} DIP: {visibleBars} bars.");
        return new { hero.ActualWidth, hero.ActualHeight, bounds.X, bounds.Y, bounds.Width, bounds.Height, visibleBars };
    }

    private async Task RunSmokeAsync(string root)
    {
        var evidence = Path.Combine(root, "evidence");
        var restart = Environment.GetCommandLineArgs().Contains("--verify-restart", StringComparer.Ordinal);
        var report = Path.Combine(evidence, restart ? "restart.json" : "ui.json");
        void Stage(string name) => File.AppendAllText(Path.Combine(evidence, "qa-phases.log"),
            $"{DateTimeOffset.UtcNow:O} {name}{Environment.NewLine}");
        try
        {
            Directory.CreateDirectory(evidence);
            Stage(restart ? "Waiting for restored XAML" : "Waiting for first XAML");
            await _ready.Task.WaitAsync(TimeSpan.FromSeconds(30));
            Stage("Library initialized");
            RequireUi(Shell.IsLoaded, "App did not load its XAML root.");
            foreach(var font in new[]{"cal_sans.ttf","plus_jakarta_sans.ttf"})
                RequireUi(File.Exists(Path.Combine(AppContext.BaseDirectory,"Assets","Ui",font)),"Installed font asset missing: "+font);
            RequireUi(!Ui.Motion,"Screenshot smoke must keep animations disabled.");
            if (restart)
            {
                RequireUi(_screen == "home" && _state.Settings.GetValueOrDefault(WelcomeCompletedKey) == "yes",
                    "Reinstall lost first-run completion.");
                RequireUi(_tracks.Count >= 5 && Current is { } current && _state.Favorites.Contains(current.Id)
                    && _queue.Items.Count == _tracks.Count + 1 && _state.Playlists.Count > 0,
                    "Reinstall lost the seeded library, saved queue, favorite or playlist.");
                RequireUi(!_audio.IsPlaying && !_audio.WantsPlay, "Unexpected playback after restarting.");
                await CheckSpotifyDisabledAfterRestartAsync();
                await File.WriteAllTextAsync(report, JsonSerializer.Serialize(new { restart = "passed", tracks = _tracks.Count }));
                Close();
                return;
            }
            RequireUi(_tracks.Count == 0 && _state.Playlists.Count == 0, "CI requires a blank isolated test profile.");
            Stage("Capture empty library");
            var emptyHash = await CaptureAsync("empty", evidence);
            Stage("Pearl welcome");
            OpenWelcome();
            RequireUi(_screen == "welcome" && Shell.Children.Count > 0 && !_state.Settings.ContainsKey(WelcomeCompletedKey),
                "Pearl welcome missing or completed before import.");
            var welcomeHash = await CaptureAsync("welcome", evidence);
            RequireUi(welcomeHash != emptyHash, "Welcome rendered the empty library instead.");
            Stage("Import demo");
            await LoadDemoAsync();
            RequireUi(_screen == "home" && _state.Settings.GetValueOrDefault(WelcomeCompletedKey) == "yes",
                "Demo import did not complete first run and return to Home.");
            RequireUi(_tracks.Count >= 5 && _state.Playlists.Count == 1 && Current != null,
                "Demo import/playlist did not complete.");
            var first = Current!;
            ToggleFavorite(first);
            AddToQueue(first, true);
            RequireUi(_state.Favorites.Contains(first.Id) && _queue.Items[1].TrackId == first.Id &&
                _queue.Items[1].Id != _queue.Current?.Id, "Favorite or distinct duplicate queue occurrence missing.");
            var before = _queue.Items.ToArray();
            ToggleShuffle();
            ToggleShuffle();
            CycleRepeat();
            CycleRepeat();
            CycleRepeat();
            RequireUi(!_queue.Shuffle && _queue.Items.SequenceEqual(before) &&
                _queue.Repeat == Spotless.Core.RepeatMode.Off, "Shuffle/repeat cycle changed the queue.");

            Stage("Compositor interruption, accessibility and transport identity");
            var motion = await CheckMotionUiAsync(first);
            var buttonMotion = await ButtonMotion.VerifyInstalledAsync(Shell);
            RequireUi(!Ui.Motion, "Motion test override leaked into still captures.");
            string[] screens = ["home", "library", "album", "artist", "playlist", "player", "lyrics", "queue", "mini", "search", "settings"];
            var captures = new Dictionary<string, string>();
            var typography = new Dictionary<string, object>();
            foreach (var screen in screens)
            {
                Stage("Navigate and capture: " + screen);
                string? key = screen switch
                {
                    "album" => first.Id, "artist" => first.Artist,
                    "playlist" => _state.Playlists[0].Id.ToString("D"), _ => null
                };
                if (screen == "home") Rebuild();
                Navigate(screen, key);
                if (screen == "lyrics")
                {
                    var clock = Stopwatch.StartNew();
                    while (_lyricLines.Count == 0 && clock.Elapsed < TimeSpan.FromSeconds(6)) await Task.Delay(50);
                    RequireUi(_lyricTrack == first.Id && _lyricLines.Count > 1, "Sidecar lyrics failed to appear.");
                }
                if (screen == "search")
                {
                    // A user cannot type until the new TextBox has a template and is on screen.
                    // Wait for the real TextChanged handler AND the debounced results, not a fixed delay.
                    var clock = Stopwatch.StartNew();
                    while (_searchBox is not { IsLoaded: true, ActualWidth: > 0 } && clock.Elapsed < TimeSpan.FromSeconds(5))
                        await Task.Delay(25);
                    RequireUi(_searchBox is { IsLoaded: true, ActualWidth: > 0 }, "Search field did not load.");
                    var box = _searchBox!;
                    box.Text = first.Title;
                    var resultCount = Spotless.Core.LibraryIndex.Search(_tracks, first.Title).Take(100).Count();
                    bool HasResults() => ReferenceEquals(_searchBox, box) && box.Text == first.Title && _query == first.Title
                        && resultCount > 0 && _searchHost?.Children.Count == resultCount + 1;
                    clock.Restart();
                    while (!HasResults() && clock.Elapsed < TimeSpan.FromSeconds(5)) await Task.Delay(25);
                    RequireUi(HasResults(), $"Search changed={_query == first.Title}, text={box.Text == first.Title}, " +
                        $"same field={ReferenceEquals(_searchBox, box)}, children={_searchHost?.Children.Count}, expected={resultCount + 1}.");
                }
                RequireUi(_screen == screen && Shell.Children.Count > 0 && _motionFrame?.Children.Count > 0,
                    "Missing screen: " + screen);
                captures[screen] = await CaptureAsync(screen, evidence);
                typography[screen] = CheckTypeRoles();
            }
            RequireUi(captures.Values.Distinct().Count() == screens.Length, "Two routes rendered identical frames.");
            GoBack();
            RequireUi(_screen == "search", "Back navigation.");
            GoBack(reverse: true);
            RequireUi(_screen == "settings", "Forward navigation.");

            int transitions = 0;
            var originalSize = AppWindow.Size;
            var viewports = new List<object>();
            foreach (var (width, height) in new[] { (620, 750), (810, 780), (1040, 810), (1390, 915) })
            {
                Stage($"Resize {width}x{height}");
                AppWindow.Resize(new global::Windows.Graphics.SizeInt32(width, height));
                await Task.Delay(240);
                var actualWidth = Shell.ActualWidth;
                var actualHeight = Shell.ActualHeight;
                var layout = _layout;
                Stage($"Actual XAML size {actualWidth}x{actualHeight} DIP · layout {layout}");
                var resized = new Dictionary<string,string>();
                object? bounds = null;
                foreach (var screen in screens)
                {
                    Navigate(screen, screen switch
                    {
                        "album" => first.Id, "artist" => first.Artist,
                        "playlist" => _state.Playlists[0].Id.ToString("D"), _ => null
                    });
                    await Task.Delay(20);
                    RequireUi(_screen == screen && Shell.Children.Count > 0 && Shell.ActualHeight > 0 &&
                        Shell.ActualWidth > 0 && Current?.Id == first.Id, "Resize/navigation: " + screen);
                    if (screen == "playlist")
                    {
                        resized[screen] = await CaptureAsync($"{screen}-{width}", evidence);
                        bounds = CheckPlaylistBounds();
                        Stage("Playlist bounds " + JsonSerializer.Serialize(bounds));
                    }
                    ++transitions;
                }
                Navigate("home");
                resized["home"] = await CaptureAsync("home-" + width, evidence);
                var compact = layout<=1 ? CheckNarrowSpotlight() : null;
                viewports.Add(new { width, height, actualWidth, actualHeight, layout, resized, bounds, compact });
            }
            AppWindow.Resize(originalSize);
            await Task.Delay(240);
            await CheckExtendedUiAsync(first, evidence);
            Stage("Reopen welcome and return to Home");
            OpenWelcome();
            RequireUi(_screen == "welcome" && Shell.Children.Count > 0, "Missing returning-user welcome.");
            GoBack();
            RequireUi(_screen == "home" && Current?.Id == first.Id, "Welcome replaced the user's queue or return route.");
            Stage("Installed playback, import, queue, lyrics, handoff, and complete demo PCM");
            await CheckInstalledPlaybackAsync(root);
            Stage("Spotify playlist UI offline and isolated");
            var spotify = await CheckSpotifyNativeAsync(evidence);
            await SaveAsync();
            await File.WriteAllTextAsync(report, JsonSerializer.Serialize(new
            {
                ui = "passed", tracks = _tracks.Count, screens, transitions, captures, typography, welcomeSha256 = welcomeHash, viewports, spotify, motion, buttonMotion,
                capture = "Rendered WinUI XAML, not the desktop. Animations disabled for captures; compositor exercised separately."
            }));
            Stage("Windows decoder and transport");
            var audio = await AudioSelfTest.RunAsync(Path.Combine(root, "fixtures")).WaitAsync(TimeSpan.FromSeconds(120));
            await File.WriteAllTextAsync(Path.Combine(evidence, "audio.json"), audio);
            Stage("Closing after audio test");
            Close();
        }
        catch (Exception ex)
        {
            // The workflow archives only the isolated QA directory, never a user profile.
            try { await File.WriteAllTextAsync(Path.Combine(evidence, "failure.txt"), ex.ToString()); }
            finally { Environment.Exit(1); }
        }
    }

    private async Task<string> CaptureAsync(string name, string evidence)
    {
        await Task.Delay(350);
        Shell.UpdateLayout();
        var frame = new RenderTargetBitmap();
        await frame.RenderAsync(Shell);
        RequireUi(frame.PixelWidth > 250 && frame.PixelHeight > 250, "Invalid XAML frame: " + name);
        var pixels = await frame.GetPixelsAsync();
        using var reader = DataReader.FromBuffer(pixels);
        var rgba = new byte[checked((int)reader.UnconsumedBufferLength)];
        reader.ReadBytes(rgba);
        RequireUi(rgba.Length == frame.PixelWidth * frame.PixelHeight * 4, "Bad pixel count: " + name);
        int min = 255, max = 0;
        for (int i = 0; i < rgba.Length; i += 4 * 11)
        {
            if (rgba[i + 3] < 100) continue;
            min = Math.Min(min, rgba[i + 1]);
            max = Math.Max(max, rgba[i + 1]);
        }
        RequireUi(max - min >= 24, "Blank capture: " + name);
        using var stream = new InMemoryRandomAccessStream();
        var encoder = await BitmapEncoder.CreateAsync(BitmapEncoder.PngEncoderId, stream);
        encoder.SetPixelData(BitmapPixelFormat.Bgra8, BitmapAlphaMode.Premultiplied, (uint)frame.PixelWidth,
            (uint)frame.PixelHeight, 96, 96, rgba);
        await encoder.FlushAsync();
        stream.Seek(0);
        using var input = new DataReader(stream);
        var size = checked((uint)stream.Size);
        RequireUi(await input.LoadAsync(size) == size, "Short PNG read.");
        var bytes = new byte[checked((int)size)];
        input.ReadBytes(bytes);
        await File.WriteAllBytesAsync(Path.Combine(evidence, name + ".png"), bytes);
        return Convert.ToHexString(SHA256.HashData(bytes));
    }
}
