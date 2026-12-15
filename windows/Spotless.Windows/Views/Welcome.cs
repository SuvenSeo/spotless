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
using Windows.Foundation;
using Windows.UI.ViewManagement;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private const string WelcomeCompletedKey = "welcome-pearl-completed";
    private bool _welcomeBusy;
    private bool _welcomeAnimateArrival;

    // The caller only invokes this after a profile was successfully loaded.
    private void PrepareFirstRunWelcome()
    {
        if (_closed || _closing || _smoke || _screen != "home" || _tracks.Count != 0 ||
            _state.Folders.Count != 0 || _state.Files.Count != 0 ||
            (_state.Settings.TryGetValue("demo", out var demo) && demo == "on") ||
            (_state.Settings.TryGetValue(WelcomeCompletedKey, out var done) && done == "yes"))
            return;

        _welcomeAnimateArrival = true;
        _screen = "welcome";
    }

    // Successful folder/file import, drag-and-drop, and the original local demo
    // all use the normal library refresh path. Merely opening or cancelling a
    // picker never writes the completion flag.
    private bool AdvanceWelcomeOnLibraryReady()
    {
        if (_closed || _closing || _screen != "welcome" || _tracks.Count == 0) return false;
        _screen = "home";
        _key = null;
        _welcomeAnimateArrival = false;
        _state.Settings[WelcomeCompletedKey] = "yes";
        SaveSoon();
        return true;
    }

    private void OpenWelcome()
    {
        if (_closed || _closing || _screen == "welcome") return;
        _welcomeAnimateArrival = true;
        Navigate("welcome");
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
        var connect = WelcomeButton("Connect Spotify", "", highContrast, pending: true);
        AutomationProperties.SetHelpText(connect, "Spotify sign-in is not available in this preview.");
        // The prototype does not request tokens, passwords, or accounts.
        connect.IsEnabled = false;
        var add = WelcomeButton("Add local music", "folder", highContrast);
        ToolTipService.SetToolTip(add, "Choose a folder of audio files");
        add.IsEnabled = !_welcomeBusy;
        actions.Children.Add(connect);
        actions.Children.Add(add);
        content.Children.Add(actions);

        var unavailable = Ui.Text("Spotify sign-in isn’t available in this preview.", 13, "#514950", wrap: true);
        if (highContrast) unavailable.Foreground = typeBrush;
        unavailable.HorizontalAlignment = HorizontalAlignment.Center;
        unavailable.TextAlignment = TextAlignment.Center;
        unavailable.TextTrimming = TextTrimming.None;
        unavailable.Margin = new Thickness(0, 14, 0, 0);
        content.Children.Add(unavailable);

        var demoLabel = Ui.HStack(8);
        var demoText = Ui.Text("Try the demo", 15, "#393237", bold: true, wrap: true);
        if (highContrast) demoText.Foreground = typeBrush;
        demoText.TextTrimming = TextTrimming.None;
        demoLabel.Children.Add(demoText);
        if (!highContrast) demoLabel.Children.Add(Ui.Icon("forward", "#393237", 17));
        var demo = Ui.Action("Try the demo", demoLabel, radius: 21, padding: new Thickness(16, 8, 16, 8));
        demo.HorizontalAlignment = HorizontalAlignment.Center;
        demo.Margin = new Thickness(0, 7, 0, 0);
        demo.MinHeight = demo.MinWidth = 48;
        demo.IsEnabled = !_welcomeBusy;
        content.Children.Add(demo);

        async Task StartAsync(Func<Task> action)
        {
            if (_closed || _closing || _welcomeBusy || _loadingLibrary) return;
            _welcomeBusy = true;
            add.IsEnabled = demo.IsEnabled = false;
            try { await action(); }
            finally
            {
                _welcomeBusy = false;
                if (!_closed && !_closing && _screen == "welcome")
                {
                    add.IsEnabled = demo.IsEnabled = true;
                    // A resize can replace the view while the picker is open.
                    // Restore the new controls as well, without replaying the intro.
                    if (!add.IsLoaded) Rebuild();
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

    private static Button WelcomeButton(string label, string icon, bool highContrast, bool pending = false)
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
        string ink = pending ? "#324D40" : "#222024";
        Ui.Put(line, pending ? new SymbolIcon(Symbol.Link) { Foreground = Ui.Brush(ink), Width = 21, Height = 21 } : Ui.Icon(icon, ink, 21));
        var labelText = Ui.Text(label, 16, ink, bold: true, wrap: true);
        labelText.TextTrimming = TextTrimming.None;
        // Natural wrap when Windows text is enlarged.
        line.ColumnDefinitions[1].Width = Ui.Star;
        Ui.Put(line, labelText, 1);
        var button = Ui.Action(label, line, radius: 31, edge: "#FFFAF9", padding: new Thickness(15, 11, 15, 11));
        var glass = pending
            ? Ui.Gradient(("#EBF8EF", 0), ("#C6E5D2", .52), ("#DCEEE2", 1))
            : Ui.Gradient(("#FFFDFA", 0), ("#EBE5E3", .49), ("#F9F4F3", 1));
        button.Background = glass;
        button.MinWidth = 60;
        button.MinHeight = 60;
        if (pending)
        {
            // The disabled face intentionally looks muted and never accepts input.
            button.Resources["ButtonBackgroundDisabled"] = glass;
            button.Resources["ButtonBorderBrushDisabled"] = Ui.Brush("#B9FFFCFC");
            button.Resources["ButtonForegroundDisabled"] = Ui.Brush(ink);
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
