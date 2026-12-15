#if SPOTLESS_MUSIC_SOURCES
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.Web.WebView2.Core;
using Spotless.Windows.YouTube;
using Windows.System;
using Windows.Graphics;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private YouTubeVideoWindow? _youTubeWindow;

    private void ShowYouTube()
    {
        if (_closing || _closed) return;
        try
        {
            if (_youTubeWindow is null)
            {
                var window = new YouTubeVideoWindow(StopOtherAudioForExternalVideo);
                _youTubeWindow = window;
                window.Closed += (_, _) =>
                {
                    if (ReferenceEquals(window, _youTubeWindow)) _youTubeWindow = null;
                };
            }
            _youTubeWindow.BringForward();
        }
        catch (Exception)
        {
            StopYouTube();
            Notice("The video window couldn’t open", "Try reopening Spotless.", InfoBarSeverity.Warning);
        }
    }

    private void StopYouTube()
    {
        var previous = _youTubeWindow;
        _youTubeWindow = null;
        previous?.Shutdown();
    }
}

// A separate, fully visible in-app window. No audio is routed to the local
// engine and no playlist metadata, tokens or search terms enter this surface.
internal sealed class YouTubeVideoWindow : Window
{
    private readonly Func<Task> _beforeOpen;
    private readonly Grid _layout = Ui.Rows(Ui.Auto, Ui.Star, Ui.Auto);
    private readonly Grid _stage = new();
    private readonly TextBox _link = new()
    {
        FontFamily = Ui.BodyFont, FontSize = 14, PlaceholderText = "Paste a YouTube video link",
        MaxLength = YouTubeLink.MaxLength, IsSpellCheckEnabled = false, IsTextPredictionEnabled = false,
        CornerRadius = new CornerRadius(12), VerticalAlignment = VerticalAlignment.Center,
        HorizontalAlignment = HorizontalAlignment.Stretch, MinHeight = 42
    };
    private readonly CheckBox _consent = new()
    {
        Content = Ui.Text("I agree to this privacy policy and the YouTube Terms of Service.", 13, Ui.Ink, bold:true, wrap:true),
        HorizontalAlignment = HorizontalAlignment.Stretch
    };
    private readonly TextBlock _status = Ui.Text("Video stays in this window. Minimizing stops playback.", 12, Ui.Muted, wrap:true);
    private readonly FrameworkElement _intro, _heading, _titleRow, _footer;
    private readonly Button _load, _stop;
    private readonly HyperlinkButton _external;
    private WebView2? _web;
    private OverlappedPresenter? _presenter;
    private bool _closed, _fullscreen;
    private long _attempt;

    internal YouTubeVideoWindow(Func<Task> beforeOpen)
    {
        _beforeOpen = beforeOpen;
        Title = "YouTube  ·  Spotless";
        _layout.Background = Ui.Brush(Ui.Paper);
        _layout.RequestedTheme = ElementTheme.Light;
        _layout.Padding = new Thickness(24, 16, 24, 12);
        _layout.RowSpacing = 14;
        if (AppWindow.Presenter is OverlappedPresenter presenter)
        {
            _presenter = presenter;
            presenter.PreferredMinimumWidth = 592;
            presenter.PreferredMinimumHeight = 550;
        }
        _layout.Loaded += OnFirstLayout;
        _layout.SizeChanged += (_, _) => ApplyChrome();
        string icon = Path.Combine(AppContext.BaseDirectory, "Assets", "Ui", "Spotless.ico");
        if (File.Exists(icon)) StartupTrace.Optional("youtube:icon", () => AppWindow.SetIcon(icon));

        var head = Ui.VStack(12);
        _titleRow = Ui.Text("YouTube", 30, title:true);
        head.Children.Add(_titleRow);
        var controls = Ui.Grid(Ui.Star, Ui.Auto, Ui.Auto);
        controls.ColumnSpacing = 10;
        _load = Ui.Pill("Load video", "", async () => await LoadAsync());
        _load.IsEnabled = false;
        _stop = Ui.IconButton("close", "Stop video", () => Reset("Video stopped."), edge:Ui.Fine);
        _stop.IsEnabled = false;
        _link.KeyDown += async (_, args) =>
        {
            if (args.Key != VirtualKey.Enter) return;
            args.Handled = true;
            if (_load.IsEnabled) await LoadAsync();
            else if (_consent.IsChecked != true) _consent.Focus(FocusState.Keyboard);
        };
        AutomationProperties.SetName(_link, "YouTube video link");
        AutomationProperties.SetAutomationId(_link, "SpotlessYouTubeLink");
        AutomationProperties.SetAutomationId(_load, "SpotlessYouTubeLoad");
        AutomationProperties.SetAutomationId(_stop, "SpotlessYouTubeStop");
        Ui.Put(controls, _link);
        Ui.Put(controls, _load, 1);
        Ui.Put(controls, _stop, 2);
        head.Children.Add(controls);
        _heading = head;
        Ui.Put(_layout, head);

        var policy = Ui.VStack(13);
        policy.MaxWidth = 620;
        policy.HorizontalAlignment = HorizontalAlignment.Center;
        policy.Children.Add(Ui.Caption("Spotless privacy policy"));
        policy.Children.Add(Ui.Text("Before you watch", 27, title:true));
        policy.Children.Add(Ui.Text("Spotless uses YouTube API Services. Loading a video sends its ID, your IP address and browser information to YouTube. Google and its partners may use cookies or similar storage, serve ads and process playback activity.", 14, wrap:true));
        policy.Children.Add(Ui.Text("Spotless keeps the link and player status in memory for this window only. It doesn’t save a viewing history or share your library. The player uses an isolated InPrivate session. Closing the window ends that session.", 14, Ui.Muted, wrap:true));
        _consent.Checked += (_, _) => _load.IsEnabled = true;
        _consent.Unchecked += (_, _) =>
        {
            _load.IsEnabled = false;
            if (_stop.IsEnabled) Reset("Loading canceled.");
        };
        AutomationProperties.SetName(_consent, "Agree to Spotless privacy policy and YouTube Terms of Service");
        AutomationProperties.SetAutomationId(_consent, "SpotlessYouTubeConsent");
        var about = Ui.Scroll(policy);
        about.VerticalContentAlignment = VerticalAlignment.Center;
        // Keep the opt-in visible even when the privacy text needs scrolling.
        var intro = Ui.Rows(Ui.Star, Ui.Auto);
        intro.MaxWidth = 620;
        intro.RowSpacing = 12;
        Ui.Put(intro, about);
        Ui.Put(intro, _consent, row:1);
        _intro = Ui.Card(Ui.Brush("#F1EFEC"), 18, intro, pad:new Thickness(22));
        _stage.Children.Add(_intro);
        _stage.SizeChanged += (_, _) =>
        {
            if (_stop.IsEnabled && !Fits()) Reset(YouTubeLink.Status("small")!);
        };
        Ui.Put(_layout, _stage, row:1);

        var foot = Ui.VStack(5);
        AutomationProperties.SetAutomationId(_status, "SpotlessYouTubeStatus");
        AutomationProperties.SetLiveSetting(_status, Microsoft.UI.Xaml.Automation.Peers.AutomationLiveSetting.Polite);
        foot.Children.Add(_status);
        var links = Ui.HStack(11);
        var policyLink = Link("Player privacy", null);
        policyLink.Click += (_, _) => Reset("Review the policy here. Choose Load video to reopen a video.");
        links.Children.Add(policyLink);
        links.Children.Add(Link("YouTube Terms", new Uri(YouTubeLink.Terms)));
        links.Children.Add(Link("Google Privacy", new Uri(YouTubeLink.GooglePolicy)));
        _external = Link("Watch on YouTube", null);
        _external.Visibility = Visibility.Collapsed;
        links.Children.Add(_external);
        foot.Children.Add(Ui.Scroll(links, horizontal:true));
        _footer = foot;
        Ui.Put(_layout, foot, row:2);
        Content = _layout;
        AppWindow.Changed += (_, _) =>
        {
            if (!_closed && _stop.IsEnabled && !Showing()) Reset(YouTubeLink.Status("hidden")!);
        };
        VisibilityChanged += (_, e) =>
        {
            if (!_closed && !e.Visible && _stop.IsEnabled) Reset(YouTubeLink.Status("hidden")!);
        };
        Closed += (_, _) =>
        {
            _closed = true;
            ++_attempt;
            ReleaseWebView();
        };
    }

    private void OnFirstLayout(object sender, RoutedEventArgs args)
    {
        _layout.Loaded -= OnFirstLayout;
        if (_closed) return;
        // AppWindow measures physical pixels, unlike XAML. On a 200% display
        // an unscaled 920px window leaves less than 480 DIPs for the video.
        StartupTrace.Optional("youtube:size", () =>
        {
            var display = DisplayArea.GetFromWindowId(AppWindow.Id, DisplayAreaFallback.Nearest);
            if (display == null) return;
            var area = display.WorkArea;
            var scale = _layout.XamlRoot?.RasterizationScale ?? 1.0;
            int width = Math.Min(area.Width, (int)Math.Round(920 * scale));
            int height = Math.Min(area.Height, (int)Math.Round(700 * scale));
            if (width <= 0 || height <= 0) return;
            // WorkArea.X/Y are relative to the selected monitor, not the desktop.
            AppWindow.MoveAndResize(new RectInt32(area.X + (area.Width - width)/2,
                area.Y + (area.Height - height)/2, width, height), display);
        });
        ApplyChrome();
    }

    private void ApplyChrome()
    {
        if (_closed) return;
        bool compact = _layout.ActualHeight < 510;
        _heading.Visibility = _footer.Visibility = _fullscreen ? Visibility.Collapsed : Visibility.Visible;
        _titleRow.Visibility = compact ? Visibility.Collapsed : Visibility.Visible;
        _layout.Padding = _fullscreen ? new Thickness(0)
            : compact ? new Thickness(12,2,12,2) : new Thickness(24,16,24,12);
        _layout.RowSpacing = _fullscreen ? 0 : compact ? 2 : 14;
    }

    private static HyperlinkButton Link(string label, Uri? target)
    {
        var control = new HyperlinkButton
        {
            FontFamily = Ui.BodyFont, FontSize = 12, Content = label, Padding = new Thickness(1,3,1,3)
        };
        if (target != null) control.NavigateUri = target;
        return control;
    }

    internal void BringForward()
    {
        if (_presenter?.State == OverlappedPresenterState.Minimized) _presenter.Restore();
        Activate();
    }

    internal void Shutdown()
    {
        if (_closed) return;
        _closed = true;
        ++_attempt;
        ReleaseWebView();
        try { Close(); } catch (System.Runtime.InteropServices.COMException) { }
    }

    private bool Showing() => !_closed && AppWindow.IsVisible &&
        AppWindow.Presenter is not OverlappedPresenter { State: OverlappedPresenterState.Minimized };

    private bool Fits() => _stage.ActualWidth >= 480 && _stage.ActualHeight >= 270;

    private void ReleaseWebView()
    {
        var previous = _web;
        _web = null;
        if (previous == null) return;
        try { previous.Close(); }
        catch (Exception e) when (e is System.Runtime.InteropServices.COMException or InvalidOperationException) { }
        if (!_closed) _stage.Children.Remove(previous);
    }

    private void FullScreen(bool enter)
    {
        if (_closed || _fullscreen == enter || _presenter == null) return;
        _fullscreen = enter;
        try
        {
            if (enter) AppWindow.SetPresenter(AppWindowPresenterKind.FullScreen);
            else AppWindow.SetPresenter(_presenter);
        }
        catch (Exception e) when (e is System.Runtime.InteropServices.COMException or InvalidOperationException or ArgumentException)
        {
            _fullscreen = false;
            _status.Text = "Windows couldn’t change the video window size.";
        }
        ApplyChrome();
    }

    private void Reset(string status)
    {
        if (_closed) return;
        ++_attempt;
        _stop.IsEnabled = false;
        ReleaseWebView();
        FullScreen(false);
        _intro.Visibility = Visibility.Visible;
        _load.IsEnabled = _consent.IsChecked == true;
        _status.Text = status;
    }

    private async Task LoadAsync()
    {
        if (_closed || !_load.IsEnabled || _consent.IsChecked != true) return;
        if (YouTubeLink.Parse(_link.Text) is not { } video)
        {
            _status.Text = "Paste an HTTPS link to one YouTube video, not a playlist or channel.";
            _link.Focus(FocusState.Keyboard);
            return;
        }
        if (!Showing() || !Fits()) { Reset(YouTubeLink.Status("small")!); return; }

        long attempt = ++_attempt;
        ReleaseWebView();
        _load.IsEnabled = false;
        _stop.IsEnabled = true;
        _status.Text = "Opening the YouTube player…";
        _link.Text = video.Watch.AbsoluteUri;
        _external.NavigateUri = video.Watch;
        _external.Visibility = Visibility.Visible;
        bool Current() => attempt == _attempt && !_closed;
        try
        {
            await _beforeOpen();
            if (!Current()) return;
            if (!Showing() || !Fits()) { Reset(YouTubeLink.Status("hidden")!); return; }
            string folder = Path.Combine(AppContext.BaseDirectory, "Assets", "YouTube");
            if (!File.Exists(Path.Combine(folder, "player.html")) ||
                !File.Exists(Path.Combine(folder, "player.js")) ||
                !File.Exists(Path.Combine(folder, "player.css")))
            {
                Reset("The video player files are missing. Repair Spotless with the same installer.");
                return;
            }
            string profile = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "Spotless", "YouTubeWebView");
            var env = await CoreWebView2Environment.CreateWithOptionsAsync("", profile, new CoreWebView2EnvironmentOptions());
            if (!Current()) return;
            var options = env.CreateCoreWebView2ControllerOptions();
            options.IsInPrivateModeEnabled = true;
            var view = new WebView2();
            _web = view;
            AutomationProperties.SetName(view, "YouTube video player");
            AutomationProperties.SetAutomationId(view, "SpotlessYouTubeVideo");
            _intro.Visibility = Visibility.Collapsed;
            _stage.Children.Add(view);
            await view.EnsureCoreWebView2Async(env, options);
            if (!Current()) return;
            var core = view.CoreWebView2 ?? throw new InvalidOperationException("Missing video runtime.");
            core.Settings.AreHostObjectsAllowed = false;
            core.Settings.IsWebMessageEnabled = true;
            core.Settings.AreDevToolsEnabled = false;
            // The top-level document is a packaged asset under the app’s own
            // HTTPS identity. The browser supplies its real origin as Referer.
            core.SetVirtualHostNameToFolderMapping(YouTubeLink.AppHost, folder, CoreWebView2HostResourceAccessKind.Deny);
            core.PermissionRequested += (_, a) =>
            {
                if (a.PermissionKind is CoreWebView2PermissionKind.Camera or CoreWebView2PermissionKind.Microphone
                    or CoreWebView2PermissionKind.Geolocation or CoreWebView2PermissionKind.Notifications
                    or CoreWebView2PermissionKind.ClipboardRead)
                    a.State = CoreWebView2PermissionState.Deny;
            };
            core.DownloadStarting += (_, a) => a.Cancel = true;
            core.NavigationStarting += (sender, a) =>
            {
                if (Current() && a.Uri == video.Page) return;
                a.Cancel = true;
                if (Current()) _ = OpenExternalAsync(a.IsUserInitiated, a.Uri);
            };
            core.NewWindowRequested += (sender, a) =>
            {
                a.Handled = true;
                if (Current()) _ = OpenExternalAsync(a.IsUserInitiated, a.Uri);
            };
            void StopAfterEvent(string reason) => DispatcherQueue.TryEnqueue(() =>
            {
                if (Current()) Reset(reason);
            });
            core.ProcessFailed += (_, a) =>
            {
                if (a.ProcessFailedKind is CoreWebView2ProcessFailedKind.BrowserProcessExited
                    or CoreWebView2ProcessFailedKind.RenderProcessExited)
                    StopAfterEvent("The video player closed unexpectedly. Choose Load video to try again.");
            };
            core.ContainsFullScreenElementChanged += (_, _) =>
            {
                if (!Current()) return;
                try { FullScreen(core.ContainsFullScreenElement); }
                catch (System.Runtime.InteropServices.COMException)
                { StopAfterEvent("Windows couldn’t switch the video to full screen. Choose Load video to retry."); }
            };
            core.NavigationCompleted += (_, a) =>
            {
                if (!a.IsSuccess && a.WebErrorStatus != CoreWebView2WebErrorStatus.OperationCanceled)
                    StopAfterEvent("The YouTube player didn’t load. Choose Load video to retry.");
            };
            core.WebMessageReceived += (_, a) =>
            {
                if (!Current() || (a.Source != video.Page && a.Source != YouTubeLink.LocalPage)) return;
                string message;
                try { message = a.TryGetWebMessageAsString(); }
                catch (Exception e) when (e is ArgumentException or System.Runtime.InteropServices.COMException) { return; }
                if (YouTubeLink.Status(message) is not { } status) return;
                if (message is "hidden" or "small" or "timeout") StopAfterEvent(status);
                else _status.Text = status;
            };
            if (!Showing() || !Fits()) { Reset(YouTubeLink.Status("small")!); return; }
            core.Navigate(video.Page);
            _load.IsEnabled = true;
        }
        catch (Exception)
        {
            if (Current()) Reset("Couldn’t start YouTube. Check Microsoft Edge WebView2 Runtime and try again.");
        }
    }

    private async Task OpenExternalAsync(bool userInitiated, string address)
    {
        if (_closed || YouTubeLink.ExternalTarget(userInitiated, address) is not { } target) return;
        try
        {
            if (await Launcher.LaunchUriAsync(target)) return;
        }
        catch (Exception) { }
        if (!_closed) _status.Text = "Windows couldn’t open that link in your browser.";
    }
}

#endif
