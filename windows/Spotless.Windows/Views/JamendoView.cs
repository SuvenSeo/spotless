#if SPOTLESS_MUSIC_SOURCES
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Spotless.Core.Jamendo;
using Windows.Storage.Streams;
using Windows.System;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // A separate, explicitly selected music source. Never search by Spotify data,
    // save media to the local library, or persist the ID, search history or queue.
    private JamendoSource? _jamendo;
    private JamendoResults? _jamResults;
    private CancellationTokenSource? _jamLoading, _jamOpening;
    private StackPanel? _jamBody, _jamList;
    private TextBlock? _jamStatus;
    private ScrollViewer? _jamViewport;
    private readonly Dictionary<JamendoTrack, TextBlock> _jamRows = new();
    private JamendoTrack? _jamOpeningTrack;
    private Button? _jamCancel;
    private string _jamQuery = "", _jamSubmitted = "", _jamNotice = "";
    private int _jamOffset;
    private JamendoFormat _jamFormat = JamendoFormat.Mp3;
    private IReadOnlyList<JamendoTrack> _jamQueue = Array.Empty<JamendoTrack>();
    private int _jamIndex = -1;
    private JamendoFormat _jamQueueFormat;
    private bool _jamIsMove;

    private void ShowJamendo() => Navigate("jamendo");

    private void LeaveJamendo()
    {
        _jamLoading?.Cancel();
        _jamLoading = null;
        if (!_jamIsMove)
        {
            _jamOpening?.Cancel();
            _jamOpening = null;
        }
        _jamBody = _jamList = null;
        _jamStatus = null;
        _jamCancel = null;
        _jamViewport = null;
        _jamRows.Clear();
        _jamNotice = "";
    }

    private void CloseJamendo()
    {
        LeaveJamendo();
        _jamOpening?.Cancel();
        _jamOpening = null;
        _jamIsMove = false;
        _jamendo?.Dispose();
        _jamendo = null;
        _jamResults = null;
        _jamOpeningTrack = null;
        _jamQuery = _jamSubmitted = "";
        _jamOffset = 0;
        _jamQueue = Array.Empty<JamendoTrack>();
        _jamIndex = -1;
    }

    private FrameworkElement JamendoPage()
    {
        _jamBody = Ui.VStack(14);
        AutomationProperties.SetAutomationId(_jamBody, "SpotlessJamendo");
        DrawJamendoPage();
        _jamViewport = Ui.Scroll(_jamBody);
        return _jamViewport;
    }

    private void DrawJamendoPage()
    {
        if (_screen != "jamendo" || _jamBody is not { } body || _closing || _closed) return;
        body.Children.Clear();
        _jamList = null;
        _jamStatus = null;
        _jamCancel = null;
        bool small = _layout == 0;
        var heading = Ui.Grid(Ui.Star,Ui.Auto);
        var title = Ui.Text("Jamendo", small ? 31 : 42, title:true, bold:true, wrap:true);
        AutomationProperties.SetHeadingLevel(title, AutomationHeadingLevel.Level1);
        Ui.Put(heading,title);
        if (_jamendo != null)
        {
            var disconnect = Ui.Action("Disconnect Jamendo", Ui.Text("Disconnect", 12, Ui.Muted, bold:true), () =>
            {
                StopExternalAudio("Jamendo");
                var page = _jamBody;
                var viewport = _jamViewport;
                CloseJamendo();
                _jamBody = page;
                _jamViewport = viewport;
                DrawJamendoPage();
                viewport?.ChangeView(null,0,null,true);
            }, edge:Ui.Fine, radius:16, padding:new Thickness(12,6,12,6));
            AutomationProperties.SetAutomationId(disconnect, "JamendoDisconnect");
            disconnect.VerticalAlignment = VerticalAlignment.Center;
            Ui.Put(heading, disconnect, 1);
        }
        body.Children.Add(heading);
        if (_jamendo == null)
        {
            var panel = Ui.VStack(11);
            panel.Children.Add(Ui.Caption("Independent music", "#54534D"));
            panel.Children.Add(Ui.Text("Listen inside Spotless", small ? 23 : 29, title:true, bold:true, wrap:true));
            panel.Children.Add(Ui.Text("Explore full tracks in Jamendo’s independent catalog. This source is for personal, non-commercial listening. No offline downloads.",
                14, Ui.Muted, wrap:true));
            var key = new PasswordBox
            {
                PlaceholderText = "Jamendo client ID", MaxLength = 64, PasswordRevealMode = PasswordRevealMode.Hidden,
                FontFamily = Ui.BodyFont, MaxWidth = 460, HorizontalAlignment = HorizontalAlignment.Stretch,
                CornerRadius = new CornerRadius(11), Padding = new Thickness(12,8,12,8)
            };
            AutomationProperties.SetName(key, "Personal Jamendo application client ID, not a password");
            AutomationProperties.SetAutomationId(key, "JamendoClientId");
            panel.Children.Add(Ui.Text("Use the client ID of your registered Jamendo application, not a password or client secret.",
                13, Ui.Ink, wrap:true));
            var form = small ? Ui.Rows(Ui.Auto, Ui.Auto) : Ui.Grid(Ui.Star,Ui.Auto);
            form.MaxWidth = 598;
            form.RowSpacing = 8;
            form.ColumnSpacing = 12;
            form.HorizontalAlignment = HorizontalAlignment.Left;
            key.MinWidth = small ? 180 : 270;
            Ui.Put(form,key);
            var connect = Ui.Pill("Connect","forward",async () => await ConnectJamendoAsync(key));
            AutomationProperties.SetAutomationId(connect, "JamendoConnect");
            Ui.Put(form, connect, small ? 0 : 1, small ? 1 : 0);
            key.KeyDown += async (_, e) =>
            {
                if (e.Key != VirtualKey.Enter) return;
                e.Handled = true;
                await ConnectJamendoAsync(key);
            };
            panel.Children.Add(form);
            panel.Children.Add(Ui.Text("Connecting sends your client ID to Jamendo and loads this week’s tracks. Searches, cover requests and plays go to Jamendo. Spotless keeps this session in memory until you disconnect or quit.",
                12.5, Ui.Muted, wrap:true));
            var links = small ? Ui.VStack(0) : Ui.HStack(8);
            links.Children.Add(JamendoLink("Jamendo developer portal",new Uri("https://devportal.jamendo.com/")));
            links.Children.Add(JamendoLink("API terms",new Uri("https://devportal.jamendo.com/api_terms_of_use")));
            panel.Children.Add(links);
            body.Children.Add(Ui.Card(Ui.Gradient(("#F2EBE2",0),("#F7F4EC",.53),("#E9F1ED",1)),22,panel,Ui.Fine,new Thickness(small ? 14 : 22)));
        }
        else
        {
            var form = Ui.Grid(Ui.Star, Ui.Auto);
            form.ColumnSpacing = 8;
            var query = new TextBox
            {
                Text = _jamQuery, MaxLength = 160, PlaceholderText = "Artists, tracks or styles",
                FontFamily = Ui.BodyFont, CornerRadius = new CornerRadius(12), Padding = new Thickness(12,8,12,8)
            };
            AutomationProperties.SetName(query, "Search Jamendo");
            AutomationProperties.SetAutomationId(query, "JamendoSearch");
            query.TextChanged += (_,_) => { if (query.IsLoaded) _jamQuery = query.Text; };
            query.KeyDown += async (_, e) =>
            {
                if (e.Key != VirtualKey.Enter) return;
                e.Handled = true;
                await SearchJamendoAsync(query.Text, 0);
            };
            Ui.Put(form,query);
            var go = Ui.IconButton("search","Search Jamendo", async () => await SearchJamendoAsync(query.Text, 0),Ui.White,Ui.Dark,40);
            AutomationProperties.SetAutomationId(go,"JamendoFind");
            Ui.Put(form,go,1);
            body.Children.Add(form);
            var options = small ? Ui.Rows(Ui.Auto,Ui.Auto) : Ui.Grid(Ui.Star,Ui.Auto);
            options.RowSpacing = 6;
            options.ColumnSpacing = 10;
            Ui.Put(options,Ui.Text("Stream quality  ·  No automatic fallback",12.5,Ui.Muted,wrap:true));
            var quality = new ComboBox { FontFamily = Ui.BodyFont, CornerRadius = new CornerRadius(10) };
            quality.Items.Add("MP3 · High quality");
            quality.Items.Add("FLAC · Larger files");
            quality.SelectedIndex = _jamFormat == JamendoFormat.Flac ? 1 : 0;
            quality.SelectionChanged += (_,_) => _jamFormat = quality.SelectedIndex == 1 ? JamendoFormat.Flac : JamendoFormat.Mp3;
            AutomationProperties.SetName(quality, "Jamendo quality for the next selection");
            AutomationProperties.SetAutomationId(quality, "JamendoFormat");
            Ui.Put(options, quality, small ? 0 : 1, small ? 1 : 0);
            body.Children.Add(options);
        }

        var feedback = Ui.Grid(Ui.Star,Ui.Auto);
        feedback.ColumnSpacing = 10;
        _jamStatus = Ui.Text("",13,Ui.Muted,wrap:true);
        AutomationProperties.SetAutomationId(_jamStatus, "JamendoStatus");
        AutomationProperties.SetLiveSetting(_jamStatus, AutomationLiveSetting.Polite);
        _jamCancel = Ui.Action("Cancel Jamendo request", Ui.Text("Cancel",13,bold:true), () =>
        {
            _jamLoading?.Cancel();
            _jamOpening?.Cancel();
        }, edge:Ui.Fine);
        AutomationProperties.SetAutomationId(_jamCancel,"JamendoCancel");
        Ui.Put(feedback,_jamStatus);
        Ui.Put(feedback,_jamCancel,1);
        body.Children.Add(feedback);
        _jamList = Ui.VStack(7);
        body.Children.Add(_jamList);
        DrawJamendoResults();
        JamendoStatus(_jamNotice);
    }

    private static HyperlinkButton JamendoLink(string text, Uri link)
    {
        var button = new HyperlinkButton
        {
            FontFamily = Ui.BodyFont, FontSize = 12, Content = text, NavigateUri = link,
            Padding = new Thickness(0,3,5,3), MinHeight = 29, Foreground = Ui.Brush("#235C49")
        };
        AutomationProperties.SetName(button,text);
        return button;
    }

    private void JamendoStatus(string text)
    {
        _jamNotice = text;
        if (_jamStatus != null) _jamStatus.Text = text;
        foreach (var (track, row) in _jamRows)
        {
            bool here = ReferenceEquals(track, _jamOpeningTrack) && text.Length != 0;
            row.Visibility = here ? Visibility.Visible : Visibility.Collapsed;
            row.Text = here ? text : "";
        }
        if (_jamCancel != null) _jamCancel.Visibility = _jamLoading == null && _jamOpening == null
            ? Visibility.Collapsed : Visibility.Visible;
    }

    private void DrawJamendoResults()
    {
        if (_jamendo is not { } source || _jamList is not { } body || _jamResults is not { } result) return;
        body.Children.Clear();
        _jamRows.Clear();
        string headline = _jamSubmitted.Length == 0 ? "Popular this week" : "Results for “" + _jamSubmitted + "”";
        body.Children.Add(Ui.Text(headline, 21, title:true, bold:true, wrap:true));
        if (result.Omitted > 0)
            body.Children.Add(Ui.Text("Some results lacked complete credits or a supported license.",12,Ui.Muted,wrap:true));
        if (result.Tracks.Count == 0)
            body.Children.Add(Ui.Text(_jamOffset == 0 ? "No matching tracks. Try another search." : "No further tracks on this page.",14,Ui.Muted,wrap:true));

        for (int i = 0; i < result.Tracks.Count; ++i)
        {
            int index = i;
            var track = result.Tracks[index];
            var row = Ui.Grid(Ui.Auto,Ui.Star,Ui.Auto);
            row.ColumnSpacing = _layout == 0 ? 9 : 13;
            Ui.Put(row,JamendoCover(source,track));
            var info = Ui.VStack(2);
            var trackTitle = Ui.Text(track.Title,15,bold:true,wrap:true);
            trackTitle.MaxLines = 2;
            Ui.SetTooltip(trackTitle,track.Title);
            info.Children.Add(trackTitle);
            info.Children.Add(Ui.Text(track.Artist,13,Ui.Muted,wrap:true));
            if (_layout >= 2 && track.Album.Length > 0)
                info.Children.Add(Ui.Text(track.Album,12,Ui.Muted));
            var links = _layout == 0 ? Ui.VStack() : Ui.HStack(8);
            links.Children.Add(JamendoLink("Jamendo ↗",track.Page));
            links.Children.Add(JamendoLink(track.LicenseLabel,track.License));
            info.Children.Add(links);
            var progress = Ui.Text("",12,Ui.Muted,wrap:true);
            progress.Visibility = Visibility.Collapsed;
            info.Children.Add(progress);
            _jamRows[track] = progress;
            Ui.Put(row,info,1);
            var side = Ui.VStack(4);
            side.VerticalAlignment = VerticalAlignment.Center;
            var play = Ui.IconButton("play","Play " + track.Title + " by " + track.Artist,
                async () => await StartJamendoAsync(result.Tracks,index,_jamFormat,false),Ui.White,Ui.Dark,40);
            AutomationProperties.SetAutomationId(play,"JamendoPlay" + track.Id);
            side.Children.Add(play);
            var duration = Ui.Text(Clock(track.Duration),11,Ui.Muted);
            duration.HorizontalAlignment = HorizontalAlignment.Center;
            side.Children.Add(duration);
            Ui.Put(row,side,2);
            body.Children.Add(Ui.Card(Ui.Brush(Ui.White),15,row,Ui.Fine,new Thickness(_layout == 0 ? 10 : 13)));
        }
        var footer = Ui.Grid(Ui.Star,Ui.Auto);
        if (_jamOffset > 0)
            Ui.Put(footer,Ui.Pill("Previous","back",async () => await SearchJamendoAsync(_jamSubmitted,Math.Max(0,_jamOffset - JamendoSource.PageSize))));
        if (result.NextOffset is { } next)
            Ui.Put(footer,Ui.Pill("Next","forward",async () => await SearchJamendoAsync(_jamSubmitted,next)),1);
        body.Children.Add(footer);
    }

    private FrameworkElement JamendoCover(JamendoSource source, JamendoTrack track)
    {
        int size = _layout == 0 ? 52 : 70;
        var art = new Grid { Width = size, Height = size, Background = Ui.Brush("#EEEAE2") };
        var placeholder = Ui.Icon("disc",Ui.Muted,25);
        placeholder.HorizontalAlignment = HorizontalAlignment.Center;
        placeholder.VerticalAlignment = VerticalAlignment.Center;
        art.Children.Add(placeholder);
        var image = new Image { Stretch = Stretch.Uniform };
        art.Children.Add(image);
        var card = Ui.Card(art.Background,8,art);
        AutomationProperties.SetName(card,track.Title + " artwork");
        AutomationProperties.SetAutomationId(card,"JamendoArt" + track.Id);

        CancellationTokenSource? work = null;
        bool attempted = false;
        async void Load()
        {
            if (attempted || !ReferenceEquals(source,_jamendo) || !card.IsLoaded || _screen != "jamendo") return;
            attempted = true;
            using var loading = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
            work = loading;
            try
            {
                var bytes = await source.CoverAsync(track,loading.Token);
                if (bytes == null || loading.IsCancellationRequested) return;
                using var file = new MemoryStream(bytes,false);
                using var stream = file.AsRandomAccessStream();
                var bitmap = new BitmapImage { DecodePixelWidth = 160 };
                await bitmap.SetSourceAsync(stream);
                if (!loading.IsCancellationRequested && card.IsLoaded && ReferenceEquals(source,_jamendo))
                {
                    image.Source = bitmap;
                    placeholder.Visibility = Visibility.Collapsed;
                }
            }
            catch (Exception e) when (e is OperationCanceledException or IOException or InvalidOperationException
                or ArgumentException or UnauthorizedAccessException or System.Runtime.InteropServices.COMException)
            { /* A bad image must never stop a track. */ }
            finally { if (ReferenceEquals(work,loading)) work = null; }
        }
        card.EffectiveViewportChanged += (_,e) =>
        {
            var v = e.EffectiveViewport;
            if (v.Width > 0 && v.Height > 0 && v.Right > 0 && v.Bottom > 0 &&
                v.Left < card.ActualWidth && v.Top < card.ActualHeight) Load();
        };
        card.Unloaded += (_,_) =>
        {
            work?.Cancel();
            image.Source = null;
            attempted = false;
            placeholder.Visibility = Visibility.Visible;
        };
        return card;
    }

    private async Task ConnectJamendoAsync(PasswordBox field)
    {
        if (_jamLoading != null || _jamendo != null || _screen != "jamendo" || _closed || _closing) return;
        try
        {
#if SPOTLESS_MUSIC_SOURCES_SMOKE
            var client = _jamendoSmokeFactory?.Invoke(field.Password) ?? new JamendoSource(field.Password);
#else
            var client = new JamendoSource(field.Password);
#endif
            field.Password = "";
            await SearchJamendoAsync("",0,client);
        }
        catch (JamendoException e) { JamendoStatus(e.Message); }
    }

    private async Task SearchJamendoAsync(string query, int offset, JamendoSource? connecting = null)
    {
        var source = connecting ?? _jamendo;
        if (_closed || _closing || _screen != "jamendo" || source == null)
        {
            connecting?.Dispose();
            return;
        }
        _jamLoading?.Cancel();
        if (!_jamIsMove) _jamOpening?.Cancel();
        using var work = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
        _jamLoading = work;
        _jamOpeningTrack = null;
        JamendoStatus(connecting != null ? "Connecting to Jamendo…" : "Searching Jamendo…");
        bool CurrentRequest() => ReferenceEquals(work,_jamLoading) && !_closed && !_closing && _screen == "jamendo";
        string status = "";
        try
        {
            var results = await source.SearchAsync(query, offset, work.Token);
            if (!CurrentRequest() || work.IsCancellationRequested) return;
            _jamendo = source;
            _jamResults = results;
            _jamQuery = _jamSubmitted = query.Trim();
            _jamOffset = offset;
            if (connecting != null) DrawJamendoPage();
            else DrawJamendoResults();
            _jamViewport?.ChangeView(null,0,null,true);
        }
        catch (OperationCanceledException) { status = "Request canceled."; }
        catch (JamendoException e) { status = e.Message; }
        catch (ArgumentException) { status = "Enter a shorter, single-line search."; }
        catch (Exception) { status = "Jamendo couldn’t load. Try again."; }
        finally
        {
            if (connecting != null && !ReferenceEquals(connecting,_jamendo)) connecting.Dispose();
            if (CurrentRequest())
            {
                _jamLoading = null;
                JamendoStatus(status);
            }
        }
    }

    private Task<bool> MoveJamendoAsync(bool previous)
    {
        int index = _jamIndex + (previous ? -1 : 1);
        if (index < 0 || index >= _jamQueue.Count || !IsExternalAudioActive("Jamendo")) return Task.FromResult(false);
        return StartJamendoAsync(_jamQueue, index, _jamQueueFormat, true);
    }

    private async Task<bool> StartJamendoAsync(IReadOnlyList<JamendoTrack> queue, int index, JamendoFormat format, bool move)
    {
        if (_closed || _closing || _jamendo is not { } source || index < 0 || index >= queue.Count ||
            (!move && _screen != "jamendo") || (move && _jamOpening != null)) return false;
        var before = _sourcePlayer;
        long intent = move ? _externalAudioIntent : ClaimExternalAudioIntent();
        _jamOpening?.Cancel();
        if (!move)
        {
            _jamLoading?.Cancel();
            _jamLoading = null;
        }
        var current = queue[index];
        using var work = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
        _jamOpening = work;
        _jamOpeningTrack = current;
        _jamIsMove = move;
        bool Owner() => ReferenceEquals(work,_jamOpening) && ReferenceEquals(source,_jamendo) && !_closed && !_closing;
        bool CanStart() => Owner() && IsExternalAudioIntentCurrent(intent) && !work.IsCancellationRequested && (move ? IsExternalAudioMoveCurrent("Jamendo") : _screen == "jamendo");
        string status = "";
        JamendoStatus("Buffering " + current.Title + "…");
        MemoryStream? buffer = null;
        IRandomAccessStream? stream = null;
        try
        {
            var progress = new Progress<long>(received =>
            {
                if (CanStart()) JamendoStatus($"Buffering {current.Title} · {received/1048576d:0.0} MB");
            });
            buffer = await source.OpenAsync(current,format,progress,work.Token);
            if (!CanStart()) return false;
            stream = buffer.AsRandomAccessStream();
            buffer = null;
            _jamIndex = index;
            _jamQueue = queue;
            _jamQueueFormat = format;
            string mime = format == JamendoFormat.Flac ? "audio/flac" : "audio/mpeg";
            var opened = PlayExternalAudioAsync(stream,mime,current.Title,current.Artist,"Jamendo",
                current.Page,current.License,move:MoveJamendoAsync);
            stream = null; // The child transport now owns the stream, including failed opens.
            bool ok = await opened;
            if (!ok && Owner()) status = "Playback didn’t start. Try the track again.";
            return ok && Owner() && IsExternalAudioActive("Jamendo");
        }
        catch (OperationCanceledException) { status = "Playback canceled."; }
        catch (JamendoException e) { status = e.Message; }
        catch (Exception) { status = "Windows couldn’t open this stream. Try another track."; }
        finally
        {
            stream?.Dispose();
            buffer?.Dispose();
            if (!move) RestorePriorSourceControls(intent,before);
            if (Owner())
            {
                _jamOpening = null;
                _jamIsMove = false;
                if (!IsExternalAudioIntentCurrent(intent)) status = "";
                if (status.Length == 0) _jamOpeningTrack = null;
                if (_jamLoading == null) JamendoStatus(status);
                if (status.Length != 0 && !work.IsCancellationRequested && (!move || IsExternalAudioActive("Jamendo")))
                    Notice("Jamendo",status,InfoBarSeverity.Warning);
            }
        }
        return false;
    }
}
#endif
