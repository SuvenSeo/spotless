using System;
using System.IO;
using System.Numerics;
using System.Threading.Tasks;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Hosting;
using Microsoft.UI.Xaml.Media;
using Spotless.Core;
using Windows.Foundation;
using Windows.UI.ViewManagement;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private const string WelcomeCompletedKey = "welcome-pearl-completed";
    private const string WelcomeSpotifySeenKey = "welcome-spotify-enrollment-seen";
    private bool _welcomeBusy;
    private bool _welcomeAnimateArrival;
    private bool _welcomeEnrollmentArrival, _welcomeSpotifyCanceled;
    private Button? _welcomeConnectButton, _welcomeAddButton, _welcomeDemoButton, _welcomeCancelButton, _welcomeSkipButton;
    private TextBlock? _welcomeSpotifyStatus;
    private ProgressRing? _welcomeSpotifySpinner;

    // The caller only invokes this after a profile was successfully loaded.
    private void PrepareFirstRunWelcome()
    {
        if (_closed || _closing || _smoke || _screen != "home") return;
        bool newSpotifyAccess = CanConnectSpotify && _state.Settings.GetValueOrDefault(WelcomeSpotifySeenKey) != "yes";
        bool freshLocalSetup = _tracks.Count == 0 && _state.Folders.Count == 0 && _state.Files.Count == 0 &&
            _state.Settings.GetValueOrDefault("demo") != "on" &&
            _state.Settings.GetValueOrDefault(WelcomeCompletedKey) != "yes";
        if (!newSpotifyAccess && !freshLocalSetup) return;

        // Existing demo/folder indices must not dismiss the newly enabled
        // welcome prompt while the initial startup scan runs.
        _welcomeEnrollmentArrival = newSpotifyAccess && !freshLocalSetup;
        _welcomeAnimateArrival = true;
        _screen = "welcome";
    }

    // Successful folder/file import, drag-and-drop, and the original local demo
    // all use the normal library refresh path. Merely opening or cancelling a
    // picker never writes the completion flag.
    private bool AdvanceWelcomeOnLibraryReady()
    {
        if (_closed || _closing || _screen != "welcome" || _tracks.Count == 0 || (_welcomeEnrollmentArrival && !_welcomeBusy))
            return false;
        _screen = "home";
        _key = null;
        _welcomeAnimateArrival = false;
        FinishWelcome();
        return true;
    }

    private void OpenWelcome()
    {
        if (_closed || _closing || _screen == "welcome") return;
        _welcomeAnimateArrival = true;
        Navigate("welcome");
    }

    private void FinishWelcome()
    {
        _welcomeEnrollmentArrival = false;
        _state.Settings[WelcomeCompletedKey] = "yes";
        SaveSoon();
    }

    private async Task ConnectSpotifyFromWelcomeAsync()
    {
        if (_closed || _closing || _screen != "welcome" || _welcomeBusy || _spotifyOperation != null ||
            !CanConnectSpotify || !SpotifyRetryAllowed()) return;
        _welcomeSpotifyCanceled = false;
        if (SpotifyOfficialClient.IsConnected && _spotifySession.View.Snapshot != null)
        {
            FinishWelcome();
            OpenSpotifyLibrary();
            return;
        }
        await ConnectOfficialSpotifyAsync(fromWelcome: true);
    }

    private void RenderWelcomeSpotifyStatus()
    {
        if (_closed || _closing || _screen != "welcome" || _welcomeConnectButton == null ||
            _welcomeSpotifyStatus == null || _welcomeSpotifySpinner == null || _welcomeCancelButton == null) return;
        bool configured = CanConnectSpotify;
        bool pending = _spotifyConnecting && _spotifyOperation != null;
        bool localActions = !_welcomeBusy && !pending;
        _welcomeConnectButton.IsEnabled = configured && localActions && _spotifyOperation == null && SpotifyRetryAllowed();
        if (_welcomeAddButton != null) _welcomeAddButton.IsEnabled = localActions;
        if (_welcomeDemoButton != null) _welcomeDemoButton.IsEnabled = localActions;
        if (_welcomeSkipButton != null) _welcomeSkipButton.IsEnabled = localActions;
        _welcomeSpotifySpinner.IsActive = pending;
        _welcomeSpotifySpinner.Visibility = pending ? Visibility.Visible : Visibility.Collapsed;
        _welcomeCancelButton.Visibility = pending ? Visibility.Visible : Visibility.Collapsed;
        _welcomeCancelButton.IsEnabled = pending && _spotifyOperation?.IsCancellationRequested == false;
        _welcomeSpotifyStatus.Text = !configured ? "Spotify sign-in isn’t configured in this installation." :
            pending ? (_spotifyOperation?.IsCancellationRequested == true
                ? "Canceling sign-in…" : "Continue in your browser. Spotless never sees your password.") :
            _welcomeSpotifyCanceled ? "Sign-in canceled. You can close the browser tab and try again." :
            _spotifySignInTimedOut ? "Sign-in didn’t finish. Connect Spotify to try again." :
            _spotifyProblem != SpotifyReadProblem.None ? SpotifyNoticeText(_spotifyProblem, _spotifyRetryAfter) :
            SpotifyOfficialClient.IsConnected && _spotifySession.View.Snapshot != null
                ? "Your Spotify library is connected." : "No music folder needed. Sign in to browse your playlists and open them in Spotify.";
        AutomationProperties.SetHelpText(_welcomeConnectButton, !configured
            ? "Spotify sign-in is not enabled in this installation."
            : "Opens Spotify’s consent screen in your system browser.");
    }

    private void DrawWelcome()
    {
        var highContrast = Ui.HighContrast;
        StartupTrace.Optional("chrome:welcome-colors", () => SetCaption(immersed: false));

        Brush pageBrush = highContrast
            ? WelcomeSystemBrush(UIColorType.Background, "#000000")
            : Ui.Gradient(new Point(.47, 0), new Point(.48, 1),
                ("#C3AD9B", 0), ("#DED1C6", .36), ("#EFE7E1", .71), ("#F7F4F2", 1));
        Brush typeBrush = highContrast ? WelcomeSystemBrush(UIColorType.Foreground, "#FFFFFF") : Ui.Brush("#211E20");
        var page = Ui.Rows(Ui.Px(64), Ui.Star);
        page.Background = pageBrush;
        if (!highContrast)
        {
            // The wash is only gradients and the fan's five local, bounded images:
            // no desktop capture, offscreen refraction loops, or network images.
            var wash = new Grid { IsHitTestVisible = false };
            Grid.SetRowSpan(wash, 2);
            wash.Children.Add(new Grid { Background = PearlGlow(.50, .02, .50, .79, "#867C76B2") });
            wash.Children.Add(new Grid { Background = PearlGlow(.02, .44, .61, .71, "#A5FBDFB3") });
            wash.Children.Add(new Grid { Background = PearlGlow(.97, .43, .57, .75, "#687B879F") });
            wash.Children.Add(new Grid { Background = PearlGlow(.54, .39, .46, .50, "#429D5D38") });
            page.Children.Add(wash);
        }

        var titleBar = new Grid { Background = Ui.Brush("#00FFFFFF") };
        var brand = Ui.HStack(10);
        brand.HorizontalAlignment = HorizontalAlignment.Left;
        brand.Margin = new Thickness(29, 0, 0, 0);
        brand.Children.Add(Ui.Artwork("ms-appx:///Assets/Ui/Spotless.png", 36, 10));
        var wordmark = Ui.Text("Spotless", 25, title: true, bold: true);
        wordmark.Foreground = typeBrush;
        brand.Children.Add(wordmark);
        titleBar.Children.Add(brand);
        titleBar.Loaded += (_, _) =>
        {
            if (!_closed && _screen == "welcome" && ExtendsContentIntoTitleBar)
                StartupTrace.Optional("chrome:welcome-drag-region", () => SetTitleBar(titleBar));
        };
        Ui.Put(page, titleBar);

        var frame = new Grid { Margin = new Thickness(23, 12, 23, 48) };
        var content = Ui.VStack();
        content.HorizontalAlignment = HorizontalAlignment.Stretch;
        content.VerticalAlignment = VerticalAlignment.Center;
        if (!highContrast) content.Children.Add(WelcomePearlFan());

        var title = Ui.Text("Welcome to Spotless", 74, title: true, bold: true, wrap: true);
        title.TextTrimming = TextTrimming.None;
        title.Foreground = typeBrush;
        title.HorizontalAlignment = HorizontalAlignment.Center;
        title.TextAlignment = TextAlignment.Center;
        title.MaxWidth = 1080;
        title.Margin = new Thickness(0, highContrast ? 13 : 24, 0, 0);
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level1);
        content.Children.Add(title);

        var actions = Ui.HStack(16);
        actions.HorizontalAlignment = HorizontalAlignment.Center;
        actions.Margin = new Thickness(0, 31, 0, 0);
        var connect = _welcomeConnectButton = WelcomeButton("Connect Spotify", "", highContrast, spotify: true);
        AutomationProperties.SetAutomationId(connect, "SpotlessWelcomeConnect");
        connect.Click += async (_, _) => await ConnectSpotifyFromWelcomeAsync();
        var add = WelcomeButton("Add local music", "folder", highContrast);
        _welcomeAddButton = add;
        ToolTipService.SetToolTip(add, "Choose a folder of audio files");
        add.IsEnabled = !_welcomeBusy;
        actions.Children.Add(connect);
        actions.Children.Add(add);
        content.Children.Add(actions);

        var status = _welcomeSpotifyStatus = Ui.Text("", 13, "#514950", wrap: true);
        if (highContrast) status.Foreground = typeBrush;
        status.HorizontalAlignment = HorizontalAlignment.Center;
        status.TextAlignment = TextAlignment.Center;
        status.TextTrimming = TextTrimming.None;
        status.MaxWidth = 540;
        status.Margin = new Thickness(0, 14, 0, 0);
        AutomationProperties.SetAutomationId(status, "SpotlessWelcomeSpotifyStatus");
        AutomationProperties.SetLiveSetting(status, AutomationLiveSetting.Polite);
        content.Children.Add(status);

        var progress = Ui.HStack(8);
        progress.HorizontalAlignment = HorizontalAlignment.Center;
        var spinner = _welcomeSpotifySpinner = new ProgressRing { Width = 22, Height = 22 };
        AutomationProperties.SetName(spinner, "Spotify sign-in in progress");
        progress.Children.Add(spinner);
        var cancel = _welcomeCancelButton = Ui.Pill("Cancel sign-in", "close", () =>
        {
            if (_spotifyOperation == null) return;
            _welcomeSpotifyCanceled = true;
            _spotifyOperation.Cancel();
            RenderWelcomeSpotifyStatus();
        });
        AutomationProperties.SetAutomationId(cancel, "SpotlessWelcomeCancel");
        progress.Children.Add(cancel);
        content.Children.Add(progress);

        var demoLabel = Ui.HStack(8);
        var demoText = Ui.Text("Try the demo", 15, "#393237", bold: true, wrap: true);
        if (highContrast) demoText.Foreground = typeBrush;
        demoText.TextTrimming = TextTrimming.None;
        demoLabel.Children.Add(demoText);
        if (!highContrast) demoLabel.Children.Add(Ui.Icon("forward", "#393237", 17));
        var demo = Ui.Action("Try the demo", demoLabel, radius: 21, padding: new Thickness(16, 8, 16, 8));
        _welcomeDemoButton = demo;
        demo.HorizontalAlignment = HorizontalAlignment.Center;
        demo.Margin = new Thickness(0, 7, 0, 0);
        demo.MinHeight = demo.MinWidth = 48;
        demo.IsEnabled = !_welcomeBusy;
        content.Children.Add(demo);
        var skipText = Ui.Text("Continue without Spotify", 13, "#514950", wrap: true);
        if (highContrast) skipText.Foreground = typeBrush;
        var skip = _welcomeSkipButton = Ui.Action("Continue without Spotify", skipText, () =>
            {
                if (_spotifyOperation != null || _welcomeBusy) return;
                FinishWelcome();
                Navigate("home");
            }, radius: 15, padding: new Thickness(13, 7, 13, 7));
        skip.HorizontalAlignment = HorizontalAlignment.Center;
        AutomationProperties.SetAutomationId(skip, "SpotlessWelcomeSkipSpotify");
        content.Children.Add(skip);
        RenderWelcomeSpotifyStatus();

        async Task StartAsync(Func<Task> action)
        {
            if (_closed || _closing || _welcomeBusy || _loadingLibrary || _spotifyOperation != null) return;
            _welcomeBusy = true;
            RenderWelcomeSpotifyStatus();
            try { await action(); }
            finally
            {
                _welcomeBusy = false;
                if (!_closed && !_closing && _screen == "welcome")
                {
                    // Uses the currently attached controls if a resize or DPI change rebuilt them.
                    RenderWelcomeSpotifyStatus();
                }
            }
        }
        add.Click += async (_, _) => await StartAsync(PickFolderAsync);
        demo.Click += async (_, _) => await StartAsync(LoadDemoAsync);

        frame.Children.Add(content);
        var scroll = Ui.Scroll(frame);
        Ui.Put(page, scroll, row: 1);
        _motionFrame = null; // Rebuild must never animate the previous screen after it has been detached.
        Shell.Children.Add(page);

        void Fit(double width, double height)
        {
            // Scale the decoration but keep all actions comfortably tappable.
            bool pair = width >= 622;
            actions.Orientation = pair ? Orientation.Horizontal : Orientation.Vertical;
            actions.Spacing = pair ? 16 : 10;
            double buttonWidth = pair ? 260 : Math.Clamp(width - 58, 125, 300);
            add.Width = connect.Width = buttonWidth;
            title.FontSize = width >= 1130 ? 74 : width >= 870 ? 62 : width >= 650 ? 53 : width >= 500 ? 45 : 39;
            frame.MinHeight = Math.Max(0, height - 61);
        }
        Fit(Shell.ActualWidth > 0 ? Shell.ActualWidth : 1400, Math.Max(0, Shell.ActualHeight - 64));
        scroll.SizeChanged += (_, e) => Fit(e.NewSize.Width, e.NewSize.Height);

        page.Loaded += (_, _) =>
        {
            if (_screen == "welcome" && !_smoke && !_closed && !_closing && CanConnectSpotify &&
                _state.Settings.GetValueOrDefault(WelcomeSpotifySeenKey) != "yes")
            {
                _state.Settings[WelcomeSpotifySeenKey] = "yes";
                SaveSoon();
            }
            if (!_welcomeAnimateArrival || _screen != "welcome" || _closed || _closing) return;
            _welcomeAnimateArrival = false;
            if (!Ui.Motion || highContrast) return;
            StartupTrace.Optional("welcome:arrive", () =>
            {
                var visual = ElementCompositionPreview.GetElementVisual(content);
                var compositor = visual.Compositor;
                var ease = compositor.CreateCubicBezierEasingFunction(new Vector2(.18f, .78f), new Vector2(.22f, 1f));
                var opacity = compositor.CreateScalarKeyFrameAnimation();
                opacity.InsertKeyFrame(0, .1f);
                opacity.InsertKeyFrame(1, 1f, ease);
                opacity.Duration = TimeSpan.FromMilliseconds(350);
                visual.StartAnimation("Opacity", opacity);
            });
        };
    }

    private static Brush WelcomeSystemBrush(UIColorType type, string fallback)
    {
        try { return Ui.Brush(new UISettings().GetColorValue(type)); }
        catch (System.Runtime.InteropServices.COMException) { return Ui.Brush(fallback); }
    }

    private static RadialGradientBrush PearlGlow(double x, double y, double rx, double ry, string tint)
    {
        var grad = new RadialGradientBrush
        {
            Center = new Point(x, y), GradientOrigin = new Point(x, y),
            RadiusX = rx, RadiusY = ry
        };
        var color = Ui.C(tint);
        grad.GradientStops.Add(new GradientStop { Offset = 0, Color = color });
        grad.GradientStops.Add(new GradientStop { Offset = 1, Color = global::Windows.UI.Color.FromArgb(0, color.R, color.G, color.B) });
        return grad;
    }

    private static FrameworkElement WelcomePearlFan()
    {
        const double size = 359;
        var fan = new Grid
        {
            Width = 1168, Height = 446, IsHitTestVisible = false
        };
        AutomationProperties.SetAccessibilityView(fan, AccessibilityView.Raw);
        fan.Children.Add(new Grid
        {
            Background = PearlGlow(.5, .79, .48, .24, "#6C453129"),
            IsHitTestVisible = false
        });
        (string Folder, double X, double Y, double Angle, double Scale)[] cards =
        [
            ("mint", -395, 57, -13, .82),
            ("prism", 395, 57, 13, .82),
            ("noir", -215, 22, -7, .94),
            ("ocean", 215, 22, 7, .94),
            ("warm", 0, 1, 0, 1),
        ];

        foreach (var (folder, x, y, angle, scale) in cards)
        {
            var layers = new Grid { Width = size, Height = size, IsHitTestVisible = false };
            layers.Children.Add(Ui.Card(Ui.Brush("#66463129"), 37));
            layers.Children[0].RenderTransform = new TranslateTransform { Y = 8 };
            var sleeveGlass = Ui.Gradient(new Point(.12, 0), new Point(.88, 1),
                ("#FFFFFFFF", 0), ("#85FFF9F7", .45), ("#60FFFAF6", .78), ("#D4FFFFFF", 1));
            var cover = Ui.Artwork(Path.Combine(AppContext.BaseDirectory, "Assets", "Demo", folder, "cover.jpg"),
                size - 16, 28);
            var tile = Ui.Card(sleeveGlass, 35, cover, "#F3FFF9F5", new Thickness(7));
            layers.Children.Add(tile);
            layers.Children.Add(Ui.Card(
                Ui.Gradient(new Point(0, 0), new Point(1, .88),
                    ("#20FFFFFF", 0), ("#06FFFFFF", .31), ("#00FFFFFF", .59), ("#1EFFFFFF", 1)), 35));
            layers.HorizontalAlignment = HorizontalAlignment.Center;
            layers.VerticalAlignment = VerticalAlignment.Top;
            layers.Margin = new Thickness(0, 19, 0, 0);
            layers.RenderTransformOrigin = new Point(.5, .5);
            layers.RenderTransform = new CompositeTransform
            {
                ScaleX = scale, ScaleY = scale, TranslateX = x, TranslateY = y, Rotation = angle
            };
            fan.Children.Add(layers);
        }
        return new Viewbox
        {
            Child = fan, Stretch = Stretch.Uniform, StretchDirection = StretchDirection.DownOnly,
            MaxWidth = 1168, HorizontalAlignment = HorizontalAlignment.Center,
            IsHitTestVisible = false
        };
    }

    private static Button WelcomeButton(string label, string icon, bool highContrast, bool spotify = false)
    {
        if (highContrast)
        {
            var native = new Button
            {
                Content = new TextBlock { Text = label, TextWrapping = TextWrapping.Wrap,
                    TextAlignment = TextAlignment.Center, FontSize = 16 },
                MinHeight = 54, Padding = new Thickness(9)
            };
            AutomationProperties.SetName(native, label);
            return native;
        }

        var line = Ui.Grid(Ui.Auto, Ui.Auto);
        line.ColumnSpacing = 10;
        string ink = spotify ? "#324D40" : "#222024";
        Ui.Put(line, spotify ? new SymbolIcon(Symbol.Link) { Foreground = Ui.Brush(ink), Width = 21, Height = 21 } : Ui.Icon(icon, ink, 21));
        var labelText = Ui.Text(label, 16, ink, bold: true, wrap: true);
        labelText.TextTrimming = TextTrimming.None;
        // Natural wrap when Windows text is enlarged.
        line.ColumnDefinitions[1].Width = Ui.Star;
        Ui.Put(line, labelText, 1);
        var button = Ui.Action(label, line, radius: 31, edge: "#FFFAF9", padding: new Thickness(15, 11, 15, 11));
        var glass = spotify
            ? Ui.Gradient(("#EBF8EF", 0), ("#C6E5D2", .52), ("#DCEEE2", 1))
            : Ui.Gradient(("#FFFDFA", 0), ("#EBE5E3", .49), ("#F9F4F3", 1));
        button.Background = glass;
        button.MinWidth = 60;
        button.MinHeight = 60;
        if (spotify)
        {
            button.Resources["ButtonBackgroundDisabled"] = glass;
            button.Resources["ButtonBorderBrushDisabled"] = Ui.Brush("#B9FFFCFC");
            button.Resources["ButtonForegroundDisabled"] = Ui.Brush(ink);
            button.Resources["ButtonBackgroundPointerOver"] = Ui.Gradient(("#F8FFFA", 0), ("#D7ECDD", 1));
            button.Resources["ButtonBorderBrushPointerOver"] = Ui.Brush("#537461");
            button.Resources["ButtonBackgroundPressed"] = Ui.Brush("#B4D4C0");
        }
        else
        {
            button.Resources["ButtonBackgroundPointerOver"] = Ui.Gradient(("#FFFFFF", 0), ("#FFF9F4", 1));
            button.Resources["ButtonBorderBrushPointerOver"] = Ui.Brush("#7B6258");
            button.Resources["ButtonBackgroundPressed"] = Ui.Brush("#E2DAD5");
        }
        return button;
    }
}
