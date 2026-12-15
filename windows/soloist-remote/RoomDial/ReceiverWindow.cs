using System.Diagnostics;
using System.IO;
using System.Net;
using System.Net.Http;
using System.Net.WebSockets;
using System.Text.Json;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using RoomDial.Protocol;
using Command = RoomDial.Protocol.Control;

namespace RoomDial;

public static class Program
{
    [STAThread]
    public static void Main()
    {
        var app = new Application();
        app.Run(new ReceiverWindow());
    }
}

// Standalone personal display for a user-started receiver. No player, OAuth, discovery on
// startup, automated commands, cross-service queue, process launch, or credential storage.
internal sealed class ReceiverWindow : Window
{
    private const string Help = "https://developer.spotify.com/personal/documentation/soloist/tutorials/getting-started";
    private static readonly Brush Ink = BrushOf("#191918"), Mute = BrushOf("#605E58"), Paper = BrushOf("#F7F6F2");
    private static readonly Brush Warm = BrushOf("#F0EDE5"), Clay = BrushOf("#B74829");
    private static readonly HttpClient Covers = new(new SocketsHttpHandler {
        AllowAutoRedirect=false, UseCookies=false, Credentials=null, UseProxy=false,
        AutomaticDecompression=DecompressionMethods.None, MaxResponseHeadersLength=20
    }) { Timeout=TimeSpan.FromSeconds(7), MaxResponseContentBufferSize=3*1024*1024 };
    private readonly Func<SoloistConnection,Task> _start;
    private readonly Func<string,CancellationToken,Task<ImageSource?>> _getCover;
    private SoloistConnection? _connection;
    private CancellationTokenSource? _image;
    private readonly DispatcherTimer _timer = new() { Interval=TimeSpan.FromMilliseconds(350) };
    private readonly TextBlock _device = Label("Waiting for a local receiver",14,Mute);
    private readonly TextBlock _status = Label("Not connected",15,Ink,true);
    private readonly TextBlock _track = Label("Choose your speaker",28,Ink,true);
    private readonly TextBlock _artist = Label("Start Spotify Soloist on this PC, then connect.",15,Mute);
    private readonly TextBlock _rating = Label("",12,Mute);
    private readonly TextBlock _position = Label("0:00",13,Mute);
    private readonly TextBlock _notice = Label("",14,Clay);
    private readonly TextBlock _upcoming = Label("",13,Mute);
    private readonly Image _cover = new() { Width=156,Height=156,Stretch=Stretch.Uniform };
    private readonly Button _connect = MakeButton("Connect","Connect",true);
    private readonly Button _next = MakeButton("Next","Next");
    private readonly Button _prev = MakeButton("Previous","Previous");
    private readonly Button _toggle = MakeButton("Play","Toggle",true);
    private readonly Button _open = MakeButton("Open Spotify","OpenSpotify");
    private readonly Button _activate = MakeButton("Make this device active","Activate",true);
    private readonly Button _playLink = MakeButton("Play link","PlayLink",true);
    private readonly Button _queue = MakeButton("Add track to queue","Queue");
    private readonly TextBox _link = new() {
        FontSize=14,Padding=new Thickness(9,7,9,7),MaxLength=512,MinHeight=38,Background=Brushes.White,
        BorderBrush=BrushOf("#D7D4CC"),BorderThickness=new Thickness(1),IsUndoEnabled=false
    };
    private readonly Slider _seek = new() {Minimum=0,Maximum=1,SmallChange=5000,LargeChange=15000,VerticalAlignment=VerticalAlignment.Center};
    private Snapshot _view = new(0,Phase.Disconnected,"");
    private long? _dragGeneration;
    private string? _imageKey;
    private bool _closed;
    private readonly bool _approved;
    private bool _dispatching;
    private long _lastAction;
    private const string Instructions = "Use your own Premium account and private key in Soloist, not here. Start it with --ws 127.0.0.1:0. Pair once in Spotify on the same network. Only connect on a trusted PC. This local socket has no client authentication.";
    private const string BuildGate = "This test build has no approved attribution mark. Live control is off.";

    internal ReceiverWindow() : this(c=>c.RunAsync(),ReadCoverAsync,ReadApprovedMark(),false) {}
    internal ReceiverWindow(Func<SoloistConnection,Task> start, Func<string,CancellationToken,Task<ImageSource?>> getCover,
        ImageSource? mark, bool fixture)
    {
        _start=start; _getCover=getCover; _approved=mark!=null;
        Title = "Room Dial"; Width = 520; Height = Math.Min(830,SystemParameters.WorkArea.Height-26);
        MinWidth=345; MinHeight=310;
        Background=Paper; Foreground=Ink; FontFamily=new FontFamily("Segoe UI Variable Text, Segoe UI"); FontSize=14;
        WindowStartupLocation=WindowStartupLocation.CenterScreen;
        UseLayoutRounding=true;
        var page=new StackPanel { Margin=new Thickness(24,20,24,28), MaxWidth=600 };
        Content=new ScrollViewer { Content=page, VerticalScrollBarVisibility=ScrollBarVisibility.Auto,
            HorizontalScrollBarVisibility=ScrollBarVisibility.Disabled, PanningMode=PanningMode.VerticalOnly };
        var head=new DockPanel();
        var brand=new Image { Height=28, Width=102, Source=mark, Stretch=Stretch.Uniform, VerticalAlignment=VerticalAlignment.Center };
        AutomationProperties.SetName(brand,fixture?"Test mark":"Spotify");
        DockPanel.SetDock(brand,Dock.Right);head.Children.Add(brand);
        head.Children.Add(Label("Room Dial",32,Ink,true));page.Children.Add(head);
        page.Children.Add(Label(fixture?"Synthetic session · no audio":"Independent control panel for Spotify Soloist",14,Mute));
        var connectRow=new DockPanel {Margin=new Thickness(0,20,0,16)};
        DockPanel.SetDock(_connect,Dock.Right);connectRow.Children.Add(_connect);
        var left=new StackPanel {VerticalAlignment=VerticalAlignment.Center};left.Children.Add(_status);left.Children.Add(_device);
        connectRow.Children.Add(left);page.Children.Add(connectRow);
        var panel=new StackPanel();
        var artRow=new WrapPanel { Orientation=Orientation.Horizontal,VerticalAlignment=VerticalAlignment.Center };
        artRow.Children.Add(_cover);
        var text=new StackPanel { Margin=new Thickness(0,10,0,10),VerticalAlignment=VerticalAlignment.Center };
        _cover.Margin=new Thickness(0,0,18,0);_cover.Visibility=Visibility.Collapsed;
        text.Children.Add(_track);text.Children.Add(_artist);text.Children.Add(_rating);text.Children.Add(_open);
        artRow.Children.Add(text);panel.Children.Add(artRow);
        void ArrangeArt() => text.Width=Math.Max(165,artRow.ActualWidth-(artRow.ActualWidth<350 || _cover.Visibility!=Visibility.Visible?0:174));
        artRow.SizeChanged+=(_,_)=>ArrangeArt();
        _cover.IsVisibleChanged+=(_,_)=>ArrangeArt();
        panel.Children.Add(_activate);
        var timeRow=new DockPanel {Margin=new Thickness(0,12,0,6)};
        _position.Margin=new Thickness(10,0,0,0);DockPanel.SetDock(_position,Dock.Right);
        timeRow.Children.Add(_position);timeRow.Children.Add(_seek);panel.Children.Add(timeRow);
        panel.Children.Add(Actions(_prev,_toggle,_next));
        _upcoming.Margin=new Thickness(0,6,0,0);panel.Children.Add(_upcoming);
        page.Children.Add(new Border { CornerRadius=new CornerRadius(20), Padding=new Thickness(18,18,18,15),
            Background=Brushes.White, Child=panel });
        _notice.Margin=new Thickness(0,10,0,0);
        AutomationProperties.SetLiveSetting(_notice,AutomationLiveSetting.Polite);
        page.Children.Add(_notice);
        var title=Label("Spotify link",17,Ink,true);title.Margin=new Thickness(0,15,0,7);page.Children.Add(title);
        page.Children.Add(_link);page.Children.Add(Label("Paste a track, album or playlist link. No sign-in details.",13,Mute));
        var linkActions=Actions(_playLink,_queue);linkActions.Margin=new Thickness(0,7,0,15);page.Children.Add(linkActions);
        var setup=new StackPanel();setup.Children.Add(Label(Instructions,13,Ink));
        var help=MakeButton("Read setup guide","Help");help.Click+=(_,_)=>Open(Help);
        setup.Children.Add(help);
        setup.Children.Add(Label("Disconnect ends control only. Audio stays with Soloist. Artwork loads directly from Spotify. No history is stored here.",13,Mute));
        page.Children.Add(new Expander {Header="Setup & privacy",Content=setup,Padding=new Thickness(8),Background=Warm,IsExpanded=!_approved});
        AutomationProperties.SetName(_link,"Spotify link");AutomationProperties.SetAutomationId(_link,"Link");
        AutomationProperties.SetName(_seek,"Seek in milliseconds");AutomationProperties.SetAutomationId(_seek,"Seek");
        AutomationProperties.SetAutomationId(_track,"Title");AutomationProperties.SetAutomationId(_status,"Status");
        AutomationProperties.SetAutomationId(_notice,"Notice");AutomationProperties.SetAutomationId(_cover,"Cover");
        _connect.Click+=async (_,_)=>{ if (_connection!=null) Disconnect(); else await Connect(); };
        _activate.Click+=async (_,_)=>await Send(Command.Activate);
        _prev.Click+=async (_,_)=>await Send(Command.SkipPrev);
        _next.Click+=async (_,_)=>await Send(Command.SkipNext);
        _toggle.Click+=async (_,_)=>await Send(_view.Phase==Phase.Playing?Command.Pause:Command.Play);
        _link.TextChanged+=(_,_)=>RefreshButtons();
        _playLink.Click+=async (_,_)=>await Send(Command.Play,_link.Text);
        _queue.Click+=async (_,_)=>await Send(Command.Queue,_link.Text);
        _open.Click+=(_,_)=>{ if (_view.Current?.ServiceUrl is { } href) Open(href); };
        _seek.PreviewMouseLeftButtonDown+=(_,_)=>_dragGeneration=_view.Generation;
        _seek.AddHandler(System.Windows.Input.Mouse.MouseUpEvent,new System.Windows.Input.MouseButtonEventHandler(async (_,e)=>{
            if(e.ChangedButton!=System.Windows.Input.MouseButton.Left)return;
            var token=_dragGeneration;_dragGeneration=null;
            if(token==_view.Generation)await Seek();
        }),true);
        _seek.LostKeyboardFocus+=(_,_)=>_dragGeneration=null;
        _seek.PreviewKeyDown+=(_,_)=>_dragGeneration=_view.Generation;
        _seek.PreviewKeyUp+=async (_,e)=>{
            var token=_dragGeneration;_dragGeneration=null;
            if(token!=_view.Generation)return;
            if(e.Key is System.Windows.Input.Key.Left or System.Windows.Input.Key.Right or System.Windows.Input.Key.Home
                or System.Windows.Input.Key.End or System.Windows.Input.Key.PageUp or System.Windows.Input.Key.PageDown) await Seek();
        };
        _timer.Tick+=(_,_)=>{UpdatePosition();RefreshButtons();};
        Loaded+=(_,_)=>_timer.Start();
        Closed+=(_,_)=>{_closed=true;_timer.Stop();Disconnect();};
        SetState(_view,null);
        if(!_approved)_notice.Text=BuildGate;
    }

    private Task Seek()=> Send(Command.Seek,position:(int)Math.Round(_seek.Value));
    private async Task Connect()
    {
        if(!_approved||_closed||_connection!=null)return;
        var serial=new SoloistConnection();
        _connection=serial;
        _connect.Content="Disconnect";_notice.Text="";_status.Text="Connecting…";
        _device.Text="Checking the local receiver";
        serial.Changed+=(v,note)=> {
            if(_closed || Dispatcher.HasShutdownStarted)return;
            Dispatcher.BeginInvoke(() => {if(ReferenceEquals(_connection,serial))SetState(v,note);});
        };
        string end="Receiver disconnected. Reconnect to check its state.";
        try { await _start(serial); }
        catch(Exception e) when(e is FileNotFoundException or DirectoryNotFoundException or InvalidDataException or UnauthorizedAccessException)
        { end="Local endpoint not found. Start Soloist with --ws 127.0.0.1:0 and try again."; }
        catch(Exception e) when(e is WebSocketException or HttpRequestException or OperationCanceledException or IOException or TimeoutException or JsonException or InvalidOperationException)
        { end="Soloist didn’t respond with a current session. Check the receiver, then reconnect."; }
        finally
        {
            if(ReferenceEquals(_connection,serial)){Disconnect(); _notice.Text=end;}
            serial.Dispose();
        }
    }
    private void Disconnect()
    {
        var old=_connection; _connection=null;
        old?.Dispose();_connect.Content="Connect";_link.Clear();
        _dispatching=false;_lastAction=0;
        SetState(new(0,Phase.Disconnected,""),null);_notice.Text="";
    }

    private async Task Send(Command action, string? link=null,int? position=null)
    {
        var current=_connection;
        if (current==null || !_view.Allowed(action) || _dispatching || (!CanOperate() && action != Command.Pause))return;
        _dispatching=true;_lastAction=Environment.TickCount64;RefreshButtons();
        string? problem=null;
        try { await current.RequestAsync(action,_view.Generation,link,position); }
        catch(Exception ex) when(ex is WebSocketException or IOException or OperationCanceledException or InvalidOperationException or ArgumentException)
        { problem="Playback changed. Check the receiver before trying again."; }
        finally
        {
            if(ReferenceEquals(current,_connection))
            {
                if(problem!=null)_notice.Text=problem;
                _dispatching=false;RefreshButtons();
            }
        }
    }
    private void SetState(Snapshot state,string? notice)
    {
        if (_view.Generation!=state.Generation) { _dragGeneration=null;_notice.Text=""; }
        if (notice!=null)_notice.Text=notice;
        if(state.Phase is Phase.Reading or Phase.WaitingForPairing or Phase.Inactive or Phase.Disconnected)_link.Clear();
        _view=state;
        _device.Text=string.IsNullOrEmpty(state.Device)?"Start a local receiver":state.Device;
        _status.Text=state.Phase switch { Phase.WaitingForPairing=>"Pair in Spotify",Phase.Reading=>"Reading status…",
            Phase.Restricted=>"Controls unavailable",Phase.Disconnected=>"Not connected",Phase.Inactive=>"Not the active speaker",
            _=>state.Phase.ToString() };
        _track.Text=state.Current?.Title ?? state.Phase switch { Phase.Disconnected=>"Your local receiver",Phase.Idle=>"Ready to play",
            Phase.Reading=>"Updating…",Phase.WaitingForPairing=>"Choose this PC in Spotify",
            Phase.Inactive=>"Another device is active",_=>"Use Spotify for this item" };
        _artist.Text=state.Current?.Artist ?? state.Phase switch { Phase.Disconnected=>"Start Spotify Soloist on this PC, then connect.",
            Phase.Idle=>"Start a song in Spotify or use an available link control below.",
            Phase.Inactive=>"Switch only if you want audio to move to this PC.",_=>"" };
        _rating.Text=state.Current?.Ratings ?? "";
        _open.Visibility=state.Current?.ServiceUrl!=null?Visibility.Visible:Visibility.Collapsed;
        _activate.Visibility=state.Phase==Phase.Inactive?Visibility.Visible:Visibility.Collapsed;
        _upcoming.Text=state.Upcoming.HasValue?$"Up next · {state.Upcoming} entries reported":"";
        _toggle.Content=state.Phase==Phase.Playing?"Pause":"Play";
        _seek.Maximum=Math.Max(1,(state.Current?.DurationMs??0)-1);
        if (_imageKey!=state.Current?.Cover)
        {
            _image?.Cancel(); _image=null;
            _imageKey=state.Current?.Cover;_cover.Source=null;_cover.Visibility=Visibility.Collapsed;
            if(_imageKey!=null)_=LoadCover(_imageKey);
        }
        if(state.Current!=null&&state.Current.Cover==null)_notice.Text="Cover unavailable. Use Spotify to control this track.";
        UpdatePosition();RefreshButtons();
    }
    private async Task LoadCover(string key)
    {
        using var pending=new CancellationTokenSource(TimeSpan.FromSeconds(8)); _image=pending;
        try
        {
            var cover=await _getCover(key,pending.Token);
            if(!ReferenceEquals(_image,pending)||pending.IsCancellationRequested||_closed)return;
            if(cover==null){_notice.Text="Cover unavailable. Open Spotify to control the track.";return;}
            _cover.Source=cover;_cover.Visibility=Visibility.Visible;
        }
        catch(Exception e) when(e is HttpRequestException or IOException or NotSupportedException or OperationCanceledException or ArgumentException or InvalidOperationException or FormatException or System.Runtime.InteropServices.COMException)
        { if(ReferenceEquals(_image,pending))_notice.Text="Artwork unavailable. Use Spotify for this item."; }
        finally { if(ReferenceEquals(_image,pending)){_image=null;RefreshButtons();} }
    }
    private bool CanOperate() => _approved && _connection!=null && (_view.Current==null || (_cover.Source!=null && _view.Current.Artist.Length>0));
    private void RefreshButtons()
    {
        bool ok=CanOperate()&&!_dispatching&&(_lastAction==0||Environment.TickCount64-_lastAction>350);
        _connect.IsEnabled=_approved;
        _activate.IsEnabled=ok&&_view.Allowed(Command.Activate);
        _toggle.IsEnabled=(_view.Phase==Phase.Playing && _view.Allowed(Command.Pause) && !_dispatching) ||
            (ok && _view.Phase!=Phase.Playing && _view.Allowed(Command.Play));
        _prev.IsEnabled=ok&&_view.Allowed(Command.SkipPrev);
        _next.IsEnabled=ok&&_view.Allowed(Command.SkipNext);
        _seek.IsEnabled=ok&&_view.Allowed(Command.Seek);
        var link=Item.Parse(_link.Text);
        _playLink.IsEnabled=ok&&link!=null&&_view.Allowed(Command.Play);
        _queue.IsEnabled=ok&&link!=null&&link.StartsWith("spotify:track:",StringComparison.Ordinal)&&_view.Allowed(Command.Queue);
        _link.IsEnabled=_approved && _view.Phase is Phase.Idle or Phase.Paused or Phase.Playing;
    }
    private void UpdatePosition()
    {
        int position=_view.Position(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds());
        if (!_dragGeneration.HasValue) _seek.Value=position;
        static string Clock(int ms)=>$"{ms/60000}:{ms/1000%60:00}";
        _position.Text=Clock((int)_seek.Value)+" / "+Clock(_view.Current?.DurationMs??0);
    }

    private void Open(string target)
    {
        if (target!=Help && target!=_view.Current?.ServiceUrl)return;
        try { Process.Start(new ProcessStartInfo(target) {UseShellExecute=true}); }
        catch(Exception e) when(e is InvalidOperationException or System.ComponentModel.Win32Exception)
        { _notice.Text="No browser available for this link."; }
    }
    private static ImageSource? ReadApprovedMark()
    {
        using var stream=typeof(ReceiverWindow).Assembly.GetManifestResourceStream("RoomDial.Attribution.png");
        if(stream==null||stream.Length>1048576)return null;
        return Decode(stream,240);
    }
    private static async Task<ImageSource?> ReadCoverAsync(string url,CancellationToken token)
    {
        if(!Item.SafeCover(url))return null;
        using var res=await Covers.GetAsync(url,HttpCompletionOption.ResponseContentRead,token).ConfigureAwait(false);
        if(res.StatusCode!=HttpStatusCode.OK||res.Content.Headers.ContentType?.MediaType is not ("image/jpeg" or "image/png"))return null;
        using var stream=await res.Content.ReadAsStreamAsync(token).ConfigureAwait(false);
        return Decode(stream,400);
    }
    private static ImageSource? Decode(Stream stream,int width)
    {
        var bitmap=new BitmapImage();
        bitmap.BeginInit();bitmap.StreamSource=stream;bitmap.CacheOption=BitmapCacheOption.OnLoad;
        bitmap.DecodePixelWidth=width;bitmap.EndInit();bitmap.Freeze();
        return bitmap.PixelHeight<=width*2 ? bitmap : null;
    }
    private static Brush BrushOf(string hex)
    {
        var brush=(SolidColorBrush)new BrushConverter().ConvertFromString(hex)!;
        brush.Freeze();return brush;
    }
    private static TextBlock Label(string value,double size,Brush color,bool bold=false)=>new()
    {
        Text=value,FontSize=size,Foreground=color,TextWrapping=TextWrapping.Wrap,
        FontWeight=bold?FontWeights.SemiBold:FontWeights.Normal,VerticalAlignment=VerticalAlignment.Center
    };
    private static WrapPanel Actions(params Button[] buttons)
    {
        var row=new WrapPanel();
        foreach(var button in buttons)row.Children.Add(button);
        return row;
    }
    private static Button MakeButton(string title,string id,bool primary=false)
    {
        var item=new Button {Content=title,FontSize=14,FontWeight=FontWeights.SemiBold,
            Padding=new Thickness(13,8,13,8),Margin=new Thickness(0,4,6,4),MinHeight=37,
            Background=primary?Ink:Warm,
            BorderThickness=new Thickness(0),HorizontalAlignment=HorizontalAlignment.Left,VerticalAlignment=VerticalAlignment.Center};
        // The default WPF theme paints a very light hover/disabled fill, even on a dark
        // primary action. Do not leave the label white when the theme changes that fill.
        if(!SystemParameters.HighContrast)
        {
            var style=new Style(typeof(Button));
            style.Setters.Add(new Setter(ForegroundProperty,primary?Brushes.White:Ink));
            foreach(var property in new[]{IsMouseOverProperty,ButtonBase.IsPressedProperty})
            {
                var active=new Trigger {Property=property,Value=true};
                active.Setters.Add(new Setter(ForegroundProperty,Ink));
                active.Setters.Add(new Setter(BackgroundProperty,Warm));
                style.Triggers.Add(active);
            }
            var disabled=new Trigger {Property=IsEnabledProperty,Value=false};
            disabled.Setters.Add(new Setter(ForegroundProperty,Mute));
            disabled.Setters.Add(new Setter(BackgroundProperty,Paper));
            style.Triggers.Add(disabled);
            item.Style=style;
        }
        else item.ClearValue(BackgroundProperty);
        AutomationProperties.SetAutomationId(item,id);
        return item;
    }
}
