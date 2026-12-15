#if SPOTLESS_MUSIC_SOURCES
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Spotless.Core.Sources;
using global::Windows.Storage.Streams;
using global::Windows.System;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private const string NavProvider = "Navidrome";
    private NavidromeSession? _navSession;
    private NavidromePageResult? _navResults;
    private CancellationTokenSource? _navBrowse, _navPlay, _navImages;
    private bool _navMoving;
    private TextBlock? _navStatus;
    private Border? _navPanel;
    private ScrollViewer? _navPageScroll;
    private string _navAddress = "", _navQuery = "", _navMessage = "";
    private bool _navMessageError;
    private object? _navSelection;
    private Button? _navCancel;

    private void ShowNavidrome() => Navigate("navidrome");

    private void LeaveNavidrome()
    {
        _navBrowse?.Cancel();
        _navBrowse = null;
        // An explicit row click is abandoned on navigation, but an existing player's
        // Next/Previous callback has its own lifetime and may continue off this page.
        if (!_navMoving) CancelNavidromePlay();
        _navImages?.Cancel();
        _navImages?.Dispose();
        _navImages = null;
        _navPanel = null;
        _navPageScroll = null;
        _navStatus = null;
        _navCancel = null;
        _navMessage = "";
        _navMessageError = false;
    }

    private void CancelNavidromePlay()
    {
        _navPlay?.Cancel();
        _navPlay = null;
        _navMoving = false;
    }

    private void CloseNavidrome()
    {
        LeaveNavidrome();
        CancelNavidromePlay();
        _navSession?.Dispose();
        _navSession = null;
        _navResults = null;
        _navSelection = null;
        _navAddress = _navQuery = "";
        if (!_closed) StopExternalAudio(NavProvider);
    }

    private FrameworkElement NavidromePage()
    {
        _navPanel = new Border();
        _navPageScroll = Ui.Scroll(_navPanel);
        DrawNavidrome();
        return _navPageScroll;
    }

    private void NavStatus(string message, bool error = false)
    {
        if (_closed || _closing) return;
        _navMessage = message;
        _navMessageError = error;
        if (_navStatus is { } status)
        {
            status.Text = message;
            status.Foreground = Ui.Brush(error ? "#91332D" : Ui.Muted);
            status.Visibility = message.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
        }
        if (_navCancel is { } cancel)
            cancel.Visibility = _navBrowse != null || _navPlay != null ? Visibility.Visible : Visibility.Collapsed;
    }

    private void DrawNavidrome()
    {
        if (_closed || _closing || _screen != "navidrome" || _navPanel == null) return;
        _navImages?.Cancel();
        _navImages?.Dispose();
        _navImages = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
        var body = Ui.VStack(13);
        _navPanel.Child = body;
        var heading = Ui.Grid(Ui.Star, Ui.Auto);
        var headingText = Ui.VStack(3);
        headingText.Children.Add(Ui.Caption("Your music server"));
        headingText.Children.Add(Ui.Text(NavProvider, _layout > 1 ? 40 : 31, title: true, bold: true));
        Ui.Put(heading, headingText);
        body.Children.Add(heading);
        _navStatus = Ui.Text("", 13, Ui.Muted, wrap: true);
        AutomationProperties.SetAutomationId(_navStatus, "NavidromeStatus");
        AutomationProperties.SetLiveSetting(_navStatus, AutomationLiveSetting.Polite);
        var feedback = Ui.Grid(Ui.Star, Ui.Auto);
        Ui.Put(feedback, _navStatus);
        _navCancel = Ui.IconButton("close", "Cancel request", () =>
        {
            _navBrowse?.Cancel();
            CancelNavidromePlay();
            NavStatus("Cancelled.");
        }, Ui.Ink, Ui.White, 34);
        AutomationProperties.SetAutomationId(_navCancel, "NavidromeCancel");
        Ui.Put(feedback, _navCancel, 1);
        NavStatus(_navMessage, _navMessageError);

        if (_navSession is not { } session || _navResults is not { } page)
        {
            var form = Ui.VStack(12);
            form.Children.Add(Ui.Text("Listen to your own library", 24, title: true, bold: true, wrap: true));
            form.Children.Add(Ui.Text("Use a Navidrome server you trust. In its user menu, create a key under Players & API keys. It stays in memory until you disconnect or quit.", 14, Ui.Muted, wrap: true));
            var server = new TextBox
            {
                Header = "Server address", Text = _navAddress, PlaceholderText = "https://music.example.com",
                FontFamily = Ui.BodyFont, MaxLength = 1024, CornerRadius = new CornerRadius(10),
                IsSpellCheckEnabled = false, IsTextPredictionEnabled = false
            };
            var key = new PasswordBox
            {
                Header = "Navidrome API key", PlaceholderText = "nds_…", MaxLength = 128,
                PasswordRevealMode = PasswordRevealMode.Hidden, CornerRadius = new CornerRadius(10)
            };
            AutomationProperties.SetAutomationId(server, "NavidromeAddress");
            AutomationProperties.SetAutomationId(key, "NavidromeKey");
            key.Unloaded += (_, _) => key.Password = "";
            server.TextChanged += (_, _) => { _navAddress = server.Text; key.Password = ""; };
            form.Children.Add(server);
            form.Children.Add(key);
            form.Children.Add(feedback);
            var connect = Ui.Pill("Connect", "library", async () => await ConnectAsync());
            connect.IsEnabled = _navBrowse == null;
            AutomationProperties.SetAutomationId(connect, "NavidromeConnect");
            form.Children.Add(connect);
            key.KeyDown += async (_, e) => { if (e.Key == VirtualKey.Enter) { e.Handled = true; await ConnectAsync(); } };
            server.KeyDown += (_, e) => { if (e.Key == VirtualKey.Enter) { e.Handled = true; key.Focus(FocusState.Keyboard); } };
            async Task ConnectAsync()
            {
                if (_navBrowse != null || _closed || _screen != "navidrome") return;
                var supplied = key.Password;
                key.Password = "";
                NavidromeSession candidate;
                try { candidate = new NavidromeSession(server.Text, supplied); }
                catch (NavidromeError ex) { NavStatus(ex.Message, true); return; }
                server.IsEnabled = key.IsEnabled = false;
                try { await BrowseNavidromeAsync(candidate, "", 0, true); }
                finally
                {
                    if (!ReferenceEquals(candidate, _navSession)) candidate.Dispose();
                    if (!_closed) server.IsEnabled = key.IsEnabled = true;
                }
            }
            var card = Ui.Card(Ui.Gradient(("#EDF3EF", 0), ("#F5F1E9", 1)), 22, form, pad: new Thickness(_layout > 0 ? 22 : 15));
            card.MaxWidth = 640;
            card.HorizontalAlignment = HorizontalAlignment.Left;
            body.Children.Add(card);
            return;
        }

        var disconnect = Ui.IconButton("close", "Disconnect Navidrome", () =>
        {
            CloseNavidrome();
            if (!_closed && _screen == "navidrome") Rebuild();
        }, Ui.Ink, "#ECEAE6", 39);
        AutomationProperties.SetAutomationId(disconnect, "NavidromeDisconnect");
        Ui.Put(heading, disconnect, 1);
        body.Children.Add(Ui.Text(session.Host + "  •  Buffers one original file before playback. It isn’t added to your local library.",
            13, Ui.Muted, wrap: true));
        var search = Ui.Grid(Ui.Star, Ui.Auto);
        search.ColumnSpacing = 9;
        var box = new TextBox
        {
            Text = _navQuery, PlaceholderText = "Search songs, artists or albums", MaxLength = 256,
            FontFamily = Ui.BodyFont, CornerRadius = new CornerRadius(11), IsSpellCheckEnabled = false
        };
        AutomationProperties.SetName(box, "Search Navidrome");
        AutomationProperties.SetAutomationId(box, "NavidromeSearch");
        box.TextChanged += (_, _) => _navQuery = box.Text;
        box.KeyDown += async (_, e) =>
        {
            if (e.Key == VirtualKey.Enter) { e.Handled = true; await BrowseNavidromeAsync(session, box.Text, 0); }
        };
        Ui.Put(search, box);
        var submit = Ui.IconButton("search", "Search server", async () => await BrowseNavidromeAsync(session, box.Text, 0), Ui.White, Ui.Dark, 40);
        AutomationProperties.SetAutomationId(submit, "NavidromeSubmit");
        Ui.Put(search, submit, 1);
        body.Children.Add(search);
        body.Children.Add(feedback);
        if (page.Songs.Count == 0)
            body.Children.Add(Ui.Text(page.Query.Length == 0 ? "No songs on this server yet." : "No matches. Try a different title or artist.", 16, Ui.Muted, wrap: true));

        var art = new Dictionary<string, Task<byte[]?>>(StringComparer.Ordinal);
        for (int i = 0; i < page.Songs.Count; ++i)
        {
            int row = i;
            var song = page.Songs[i];
            var line = Ui.Grid(Ui.Auto, Ui.Star, Ui.Auto);
            line.ColumnSpacing = 13;
            var picture = NavidromeCover(session, song, _navImages.Token, art);
            Ui.Put(line, picture);
            var labels = Ui.VStack(3);
            labels.Children.Add(Ui.Text(song.Title, 15, title: true, bold: true));
            labels.Children.Add(Ui.Text(string.Join("  ·  ", new[] { song.Artist, song.Album }.Where(t => !string.IsNullOrWhiteSpace(t))), 12.5, Ui.Muted));
            Ui.Put(line, labels, 1);
            var play = Ui.IconButton("play", $"Play {song.Title} by {song.Artist}", async () =>
                await PlayNavidromeAsync(session, page, row, null), Ui.Ink, "#E6EFE7", 41);
            AutomationProperties.SetAutomationId(play, $"NavidromePlay{row}");
            if (!song.Supported)
            {
                play.IsEnabled = false;
                labels.Children.Add(Ui.Text("Unsupported format", 12, Ui.Muted));
            }
            Ui.Put(line, play, 2);
            body.Children.Add(line);
        }
        var paging = Ui.HStack(12);
        if (page.Offset > 0)
            paging.Children.Add(Ui.IconButton("back", "Previous results", async () =>
                await BrowseNavidromeAsync(session, page.Query, Math.Max(0, page.Offset - NavidromeSession.PageSize)), Ui.Ink, Ui.White, 38));
        if (page.Songs.Count > 0)
            paging.Children.Add(Ui.Text($"{page.Offset + 1}–{page.Offset + page.Songs.Count}", 13, Ui.Muted));
        if (page.NextOffset is { } next)
            paging.Children.Add(Ui.IconButton("forward", "Next results", async () =>
                await BrowseNavidromeAsync(session, page.Query, next), Ui.Ink, Ui.White, 38));
        body.Children.Add(paging);
    }

    private static FrameworkElement NavidromeCover(NavidromeSession session, NavidromeSong song, CancellationToken token,
        Dictionary<string, Task<byte[]?>> art)
    {
        var tile = Ui.Card(Ui.Gradient(("#EAE1DC", 0), ("#DCE4DA", 1)), 8, Ui.Icon("disc", Ui.Muted, 20));
        tile.Width = tile.Height = 48;
        if (!song.HasArt) return tile;
        bool requested = false;
        tile.EffectiveViewportChanged += async (_, args) =>
        {
            var region = args.EffectiveViewport;
            if (requested || token.IsCancellationRequested || region.Width <= 0 || region.Height <= 0 ||
                region.Right <= 0 || region.Bottom <= 0 || region.Left >= 48 || region.Top >= 48) return;
            requested = true;
            try
            {
                if (!art.TryGetValue(song.ArtworkKey, out var fetch))
                    art[song.ArtworkKey] = fetch = session.CoverAsync(song, token);
                var bytes = await fetch;
                if (bytes == null || token.IsCancellationRequested) return;
                using var stream = new InMemoryRandomAccessStream();
                using (var writer = new DataWriter(stream))
                {
                    writer.WriteBytes(bytes);
                    await writer.StoreAsync();
                    writer.DetachStream();
                }
                stream.Seek(0);
                var bitmap = new BitmapImage { DecodePixelWidth = 120 };
                await bitmap.SetSourceAsync(stream);
                if (token.IsCancellationRequested) return;
                tile.Child = null;
                tile.Background = new ImageBrush { ImageSource = bitmap, Stretch = Stretch.UniformToFill };
            }
            catch (Exception e) when (e is OperationCanceledException or NavidromeError or IOException or
                System.Runtime.InteropServices.COMException or InvalidOperationException or ArgumentException)
            { /* A cover error never blocks original audio. */ }
        };
        return tile;
    }

    private async Task BrowseNavidromeAsync(NavidromeSession session, string query, int offset, bool connecting = false)
    {
        if (_closed || _closing || _screen != "navidrome" || !connecting && !ReferenceEquals(session, _navSession)) return;
        _navBrowse?.Cancel();
        using var operation = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
        _navBrowse = operation;
        bool CurrentRequest() => !operation.IsCancellationRequested && !_closed && !_closing &&
            _screen == "navidrome" && ReferenceEquals(_navBrowse, operation);
        NavStatus(connecting ? "Connecting…" : "Searching…");
        bool redraw = false;
        try
        {
            var results = await session.SearchAsync(query, offset, operation.Token);
            if (!CurrentRequest()) return;
            _navSession = session;
            _navQuery = results.Query;
            _navResults = results;
            NavStatus("");
            redraw = true;
        }
        catch (OperationCanceledException) { }
        catch (NavidromeError ex) { if (CurrentRequest()) NavStatus(ex.Message, true); }
        catch (Exception) { if (CurrentRequest()) NavStatus("Couldn’t open this music library.", true); }
        finally
        {
            if (ReferenceEquals(_navBrowse, operation))
            {
                _navBrowse = null;
                if (redraw)
                {
                    DrawNavidrome();
                    _navPageScroll?.ChangeView(null, 0, null, true);
                }
                else if (connecting && !_closed && !_closing) DrawNavidrome();
                else NavStatus(_navMessage, _navMessageError);
            }
        }
    }

    private async Task<bool> PlayNavidromeAsync(NavidromeSession session, NavidromePageResult page, int index, object? selection)
    {
        bool moving = selection != null;
        bool StillSelected() => !_closed && !_closing && ReferenceEquals(_navSession, session) &&
            (moving ? ReferenceEquals(_navSelection, selection) && IsExternalAudioMoveCurrent(NavProvider) : _screen == "navidrome");
        if (!StillSelected() || (moving && _navPlay != null && !_navMoving)) return false;
        CancelNavidromePlay();
        using var request = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
        _navPlay = request;
        _navMoving = moving;
        var before = _sourcePlayer;
        long intent = moving ? _externalAudioIntent : ClaimExternalAudioIntent();
        bool Wanted() => !request.IsCancellationRequested && ReferenceEquals(request, _navPlay) && StillSelected() && IsExternalAudioIntentCurrent(intent);
        void Problem(string detail)
        {
            if (!Wanted()) return;
            NavStatus(detail, true);
            Notice("Navidrome", detail, InfoBarSeverity.Warning);
        }
        try
        {
            if (index == -1 && page.Offset > 0)
            {
                page = await session.SearchAsync(page.Query, Math.Max(0, page.Offset - NavidromeSession.PageSize), request.Token);
                if (!Wanted()) return false;
                index = page.Songs.Count - 1;
            }
            else if (index == page.Songs.Count && page.NextOffset is { } next)
            {
                page = await session.SearchAsync(page.Query, next, request.Token);
                if (!Wanted()) return false;
                index = 0;
            }
            if (index < 0 || index >= page.Songs.Count)
            {
                NavStatus(index < 0 ? "Start of the list." : "End of the list.");
                return false;
            }
            var song = page.Songs[index];
            NavStatus("Buffering " + song.Title + "…");
            var progress = new Progress<int>(n => { if (Wanted()) NavStatus($"Buffering {song.Title} · {n}%"); });
            using var buffer = await session.BufferAsync(song, request.Token, progress);
            if (!Wanted()) return false;
            // The native transport owns the file from this point, including supersession and failure.
            var identity = _navSelection = new object();
            _navPlay = null;
            _navMoving = false;
            NavStatus("");
            if (!IsExternalAudioIntentCurrent(intent)) return false;
            bool opened = await PlayExternalAudioAsync(buffer.TransferOwnership(), song.Title, song.Artist, NavProvider,
                previous => PlayNavidromeAsync(session, page, index + (previous ? -1 : 1), identity));
            return opened && ReferenceEquals(identity, _navSelection) && IsExternalAudioActive(NavProvider);
        }
        catch (OperationCanceledException) { return false; }
        catch (NavidromeError ex) { Problem(ex.Message); return false; }
        catch (Exception) { Problem("Couldn’t open this track. Try again."); return false; }
        finally
        {
            if (!moving) RestorePriorSourceControls(intent,before);
            if (ReferenceEquals(_navPlay, request))
            {
                _navPlay = null;
                _navMoving = false;
                NavStatus(_navMessageError ? _navMessage : "", _navMessageError);
            }
        }
    }
}

#endif
