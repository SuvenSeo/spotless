using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using Microsoft.UI;
using Microsoft.UI.Dispatching;
using DispatcherQueueTimer = Microsoft.UI.Dispatching.DispatcherQueueTimer;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Spotless.Core;
using Spotless.Windows.Playback;
using Windows.ApplicationModel.DataTransfer;
using Windows.Storage;
using Windows.System;
using Windows.UI.ViewManagement;

namespace Spotless.Windows;

public sealed partial class MainWindow : Window
{
    private readonly LibraryStore _store;
    private readonly PlaybackQueue _queue = new();
    private readonly AudioEngine _audio;
    private readonly WindowMotion _motion;
    private readonly TaskCompletionSource<bool> _ready = new(TaskCreationOptions.RunContinuationsAsynchronously);
    private readonly DispatcherQueueTimer _timer, _saveTimer, _searchTimer;
    private readonly SemaphoreSlim _saveLock = new(1,1);
    private readonly CancellationTokenSource _lifetime = new();
    private readonly List<Track> _tracks = new();
    private IReadOnlyList<Album> _albums=Array.Empty<Album>();
    private IReadOnlyList<Artist> _artists=Array.Empty<Artist>();
    private readonly Dictionary<string, Track> _trackIndex = new(StringComparer.OrdinalIgnoreCase);
    private readonly Stack<(string View,string? Key)> _back = new(), _forward = new();
    private LibraryState _state = new();
    private string _screen = "home";
    private string? _key;
    private string _query = "";
    private int _layout = 3, _limit = 70, _loadSerial;
    private bool _loadingLibrary, _initialized, _closing, _closed, _isSeeking, _canPersist=true;
    private bool _showArtists;
    private bool _fullscreenPreview;
    private InfoBar? _info;
    private Track? _loadedTrack;
    private new Track? Current => _queue.Current is { } item && _trackIndex.TryGetValue(item.TrackId,out var track) ? track : _loadedTrack;
    private TextBox? _searchBox;
    private readonly string _demoPath = Path.Combine(AppContext.BaseDirectory,"Assets","Demo");
#if SPOTLESS_MUSIC_SOURCES && !SPOTLESS_MUSIC_SOURCES_SMOKE
    private readonly bool _smoke = false;
#else
    private readonly bool _smoke = Environment.GetEnvironmentVariable("GITHUB_ACTIONS")=="true"
        && Environment.GetEnvironmentVariable("SPOTLESS_CI_SMOKE")=="1"
        && Environment.GetEnvironmentVariable("RUNNER_TEMP") is { Length:>0 } qaTemp && Path.IsPathFullyQualified(qaTemp)
        && Environment.GetCommandLineArgs().Contains("--smoke-test",StringComparer.Ordinal);
#endif
    private IReadOnlyList<LyricLine> _lyricLines = Array.Empty<LyricLine>();
    private string? _lyricTrack, _requestedLyricTrack;
    private bool _hasTimedLyrics;
    private CancellationTokenSource? _lyricRequest;
    private int _activeLyric = int.MinValue;
    private bool _followLyrics = true;

    public MainWindow()
    {
        StartupTrace.Mark("window:construct");
        InitializeComponent();
        StartupTrace.Mark("window:xaml-ready");
#if SPOTLESS_MUSIC_SOURCES
        const string profileName = "Windows-MusicSources";
#elif SPOTLESS_SPOTIFY_TICKET_BUILD || SPOTLESS_PERSONAL_SPOTIFY
        const string profileName = "Windows-PersonalTrial";
#else
        const string profileName = "Windows";
#endif
        var profile = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Spotless",profileName);
        if (_smoke && Environment.GetEnvironmentVariable("RUNNER_TEMP") is { Length:>0 } temp)
            profile=Path.Combine(temp,"SpotlessQA","profile");
        _store = new LibraryStore(profile);
        StartupTrace.Mark("window:audio-init");
        _audio = new AudioEngine();
        StartupTrace.Mark("window:audio-ready");
#if SPOTLESS_MUSIC_SOURCES
        _ = Task.Run(ExternalAudioWindow.SweepAbandonedLeases);
#endif
        _audio.Changed += OnAudioChanged;
        _audio.Ended += async () => await AdvanceAsync(automatic:true);
        _audio.NextRequested += async () => await AdvanceAsync();
        _audio.PreviousRequested += async () => await AdvanceAsync(previous:true);

        StartupTrace.Mark("window:preferences");
        StartupTrace.Optional("window:preferences",() => Ui.HighContrast=new AccessibilitySettings().HighContrast);
        _motion = new WindowMotion(DispatcherQueue, _smoke, enabled =>
        {
            if(!enabled && _followLyrics && _lyricScroll is not null)
            {
                _activeLyric=int.MinValue;
                UpdateLyrics(_audio.Position);
            }
        });
        Activated += (_,e) =>
        {
            if(e.WindowActivationState!=WindowActivationState.Deactivated)_motion.Refresh();
        };
        Title="Spotless";
        StartupTrace.Mark("window:presenter");
        StartupTrace.Optional("window:presenter",()=>
        {
            if(AppWindow.Presenter is OverlappedPresenter presenter)
            {
                presenter.IsResizable=true;
                presenter.PreferredMinimumWidth=426;presenter.PreferredMinimumHeight=430;
            }
            AppWindow.Resize(new global::Windows.Graphics.SizeInt32(1400,920));
        });
        StartupTrace.Mark("window:icon");
        var icon=Path.Combine(AppContext.BaseDirectory,"Assets","Ui","Spotless.ico");
        if(File.Exists(icon))StartupTrace.Optional("window:icon",()=>AppWindow.SetIcon(icon));
        StartupTrace.Mark("window:chrome");
        StartupTrace.Optional("window:chrome",()=>ExtendsContentIntoTitleBar=AppWindowTitleBar.IsCustomizationSupported());
        StartupTrace.Mark("window:mica");
        StartupTrace.Optional("window:mica",()=>SystemBackdrop=new MicaBackdrop{Kind=Microsoft.UI.Composition.SystemBackdrops.MicaKind.BaseAlt});
        StartupTrace.Mark("window:droptarget");
        Shell.SizeChanged += (_,e) => ChangeLayout(e.NewSize.Width);
        Shell.AllowDrop = true;
        Shell.DragOver += (_,e) =>
        {
            if (e.DataView.Contains(StandardDataFormats.StorageItems))
                e.AcceptedOperation = DataPackageOperation.Copy;
        };
        Shell.Drop += async (_,e) =>
        {
            if (!e.DataView.Contains(StandardDataFormats.StorageItems)) return;
            var deferral=e.GetDeferral();
            try
            {
                var storage=await e.DataView.GetStorageItemsAsync();
                await ImportAsync(storage.OfType<StorageFolder>().Select(x=>x.Path),
                    storage.OfType<StorageFile>().Select(x=>x.Path));
            }
            catch (Exception ex) when (ex is UnauthorizedAccessException or IOException or System.Runtime.InteropServices.COMException)
            { Notice("Couldn’t open these files", "Try adding them from your Library.",InfoBarSeverity.Error); }
            finally { deferral.Complete(); }
        };
        Shell.Loaded += async (_,_) =>
        {
            StartupTrace.Mark("window:loaded");
            await InitializeLibraryAsync();
        };
        AppWindow.Closing += OnClosing;
        StartupTrace.Mark("window:timers");
        _timer = DispatcherQueue.CreateTimer();
        _timer.Interval=TimeSpan.FromMilliseconds(125);_timer.Tick+=(_,_)=>UpdatePlayhead();_timer.Start();
        _saveTimer=DispatcherQueue.CreateTimer();
        _saveTimer.IsRepeating=false;_saveTimer.Interval=TimeSpan.FromMilliseconds(450);_saveTimer.Tick+=async (_,_)=>await SaveAsync();
        _searchTimer=DispatcherQueue.CreateTimer();
        _searchTimer.IsRepeating=false;_searchTimer.Interval=TimeSpan.FromMilliseconds(150);_searchTimer.Tick+=(_,_)=>RefreshSearchOnly();
        Closed += (_,_) =>
        {
            _closed=true;
            _lifetime.Cancel(); _lyricRequest?.Cancel();
            _timer.Stop(); _saveTimer.Stop(); _searchTimer.Stop();
            _motion.Dispose();
#if SPOTLESS_MUSIC_SOURCES
            StopYouTube();
            StopExternalAudio();
            CloseNavidrome();
            CloseJamendo();
#endif
            DisposeSpotifyLibrary();
            _audio.Dispose();
        };
        StartupTrace.Mark("window:keybindings");
        AddKeys();
        StartupTrace.Mark("window:render");
        Rebuild();
        StartupTrace.Mark("window:render-built");
#if !SPOTLESS_MUSIC_SOURCES || SPOTLESS_MUSIC_SOURCES_SMOKE
        StartSmokeIfRequested();
#endif
    }
#if !SPOTLESS_MUSIC_SOURCES || SPOTLESS_MUSIC_SOURCES_SMOKE
    private partial void StartSmokeIfRequested();
#endif

    private async Task InitializeLibraryAsync()
    {
        if(_initialized)return;
        _initialized=true;
        try
        {
            _state=await _store.LoadAsync();
            PrepareFirstRunWelcome();
            _queue.Restore(_state.Queue);
            if(_state.Settings.TryGetValue("volume",out var volume) &&
                double.TryParse(volume,System.Globalization.NumberStyles.Float,System.Globalization.CultureInfo.InvariantCulture,out var parsedVolume) &&
                double.IsFinite(parsedVolume)) _audio.Volume=Math.Clamp(parsedVolume,0,1);
            await RefreshLibraryAsync(showNotice:false);
        }
        catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or System.Text.Json.JsonException or InvalidDataException)
        {
            _canPersist=false;
            Notice("Couldn’t reopen your library","Add your folders again or check whether their drive is available.",InfoBarSeverity.Warning);
        }
        finally { _ready.TrySetResult(true); }
    }

    private async Task RefreshLibraryAsync(bool showNotice=true)
    {
        if(_loadingLibrary || _closed)return;
        _loadingLibrary=true;
        int skipped=0, added=0;
        var token=_lifetime.Token;
        try
        {
            var found=new Dictionary<string,Track>(StringComparer.OrdinalIgnoreCase);
            List<string> roots=new(_state.Folders);
            if(_state.Settings.TryGetValue("demo",out var enabled) && enabled=="on" && Directory.Exists(_demoPath))
                roots.Add(_demoPath);
            foreach(var root in roots.Distinct(StringComparer.OrdinalIgnoreCase))
            {
                token.ThrowIfCancellationRequested();
                var result=await LibraryScanner.ScanAsync(root,token);
                skipped+=result.Skipped;
                foreach(var track in result.Tracks) found[track.Id]=track;
            }
            if(_state.Files.Count>0)
            {
                var result=await LibraryScanner.ScanFilesAsync(_state.Files,token);
                skipped+=result.Skipped;
                foreach(var track in result.Tracks) found[track.Id]=track;
            }
            added=found.Count;
            _tracks.Clear();_trackIndex.Clear();
            foreach(var track in found.Values){_tracks.Add(track);_trackIndex[track.Id]=track;}
            _tracks.Sort((a,b)=>string.Compare(a.Title,b.Title,StringComparison.CurrentCultureIgnoreCase));
            _albums=LibraryIndex.Albums(_tracks);_artists=LibraryIndex.Artists(_tracks);
            var welcomeCompleted=AdvanceWelcomeOnLibraryReady();
            if(!_closed)Rebuild(welcomeCompleted ? MotionPolicy.Navigation("welcome","home") : null);
            if(showNotice) Notice(added==1?"1 track in your library":$"{added} tracks in your library",
                skipped>0?$"Skipped {skipped} unreadable or unsupported item{(skipped==1?"":"s")}.":"Your music stays on this PC.",
                skipped>0?InfoBarSeverity.Warning:InfoBarSeverity.Success);
        }
        catch(OperationCanceledException) when(token.IsCancellationRequested) { }
        catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or ArgumentException)
        {
            Notice("Couldn’t scan part of your library","Your previous library is still available. Check the selected drive and try again.",InfoBarSeverity.Error);
        }
        finally {_loadingLibrary=false;}
    }

    private async Task ImportAsync(IEnumerable<string>? folders, IEnumerable<string>? files)
    {
        if(_loadingLibrary){Notice("Still scanning","Add another folder when the current scan finishes.");return;}
        foreach(var folder in folders??Array.Empty<string>())
            if(LocalFiles.IsLocalPath(folder)&&Directory.Exists(folder)&&!_state.Folders.Contains(folder,StringComparer.OrdinalIgnoreCase))_state.Folders.Add(folder);
        foreach(var file in files??Array.Empty<string>())
            if(LocalFiles.TryFile(file,out _)&&!_state.Files.Contains(file,StringComparer.OrdinalIgnoreCase))_state.Files.Add(file);
        SaveSoon();
        Notice("Scanning your music","This can take a moment for a large library.");
        await RefreshLibraryAsync();
    }

    private async Task PickFolderAsync()
    {
        try
        {
            if(await LocalMediaPicker.PickFolderAsync(this) is { } folder) await ImportAsync(new[] {folder},null);
        }
        catch(Exception ex) when(LocalFiles.IsFileError(ex) || ex is System.Runtime.InteropServices.COMException)
        { Notice("The folder couldn’t be opened","Check drive permissions and try again.",InfoBarSeverity.Error); }
    }
    private async Task PickFilesAsync()
    {
        try
        {
            var files=await LocalMediaPicker.PickFilesAsync(this);
            if(files.Length>0)await ImportAsync(null,files);
        }
        catch(Exception ex) when(LocalFiles.IsFileError(ex) || ex is System.Runtime.InteropServices.COMException)
        { Notice("The files couldn’t be opened","Check drive permissions and try again.",InfoBarSeverity.Error); }
    }
    private async Task LoadDemoAsync()
    {
        if(_loadingLibrary)return;
        if(!Directory.Exists(_demoPath)){Notice("Demo files unavailable","You can still add your own music.",InfoBarSeverity.Warning);return;}
        _state.Settings["demo"]="on";
        await RefreshLibraryAsync(showNotice:false);
        var demo=_tracks.Where(t=>t.Path.StartsWith(_demoPath+Path.DirectorySeparatorChar,StringComparison.OrdinalIgnoreCase)).ToList();
        if(demo.Count>0)
        {
            var playlist=_state.Playlists.FirstOrDefault(x=>x.Name=="After Dark · Demo");
            if(playlist is null)
            {
                _state.Playlists.Add(new Playlist { Id=Guid.NewGuid(), Name="After Dark · Demo",
                    TrackIds=demo.Select(t=>t.Id).ToList() });
            }
            if(_queue.Current is null)_queue.Replace(demo.Select(t=>t.Id));
            Rebuild();
            Notice("Demo library added","Original sample recordings. Nothing is streamed.");
        }
        else{_state.Settings.Remove("demo");Notice("Demo files couldn’t be read","Add your own files instead.",InfoBarSeverity.Warning);}
        SaveSoon();
    }

    private void SaveSoon()
    {
        if(_closed||_closing)return;
        _saveTimer.Stop();_saveTimer.Start();
    }
    private async Task SaveAsync()
    {
        if(_closed||!_canPersist)return;
        _state.Queue=_queue.Snapshot();
        _state.Settings["volume"]=_audio.Volume.ToString("0.###",System.Globalization.CultureInfo.InvariantCulture);
        await _saveLock.WaitAsync();
        try{await _store.SaveAsync(_state);}
        catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or InvalidDataException)
        {if(!_closing)Notice("This change couldn’t be saved","Check available disk space.",InfoBarSeverity.Warning);}
        finally{_saveLock.Release();}
    }
    private async void OnClosing(AppWindow sender, AppWindowClosingEventArgs e)
    {
        if(_closing)return;
        e.Cancel=true;_closing=true;_saveTimer.Stop();
        try{await SaveAsync();}
        finally{Close();}
    }

    private void ChangeLayout(double width)
    {
        if(width<=0)return;
        int next=width>=1110?3:width>=880?2:width>=650?1:0;
        if(next==_layout)return;
        _layout=next;Rebuild();
    }

    private void Navigate(string screen, string? key=null, bool remember=true, bool backwards=false)
    {
        if(_closed||_closing)return;
        if(screen.Equals(_screen,StringComparison.Ordinal)&&key==_key)
        {
            if(screen=="search")_searchBox?.Focus(FocusState.Programmatic);
            return;
        }
#if SPOTLESS_MUSIC_SOURCES
        if(screen=="spotify")screen="sources";
        if(_screen=="navidrome" && screen!="navidrome")LeaveNavidrome();
        if(_screen=="jamendo" && screen!="jamendo")LeaveJamendo();
#endif
        if(_screen=="mini"&&screen!="mini")RestoreMiniWindow();
        if(_screen=="welcome"&&screen!="welcome"&&_spotifyConnecting&&_spotifyBeganOnWelcome)
            _spotifyOperation?.Cancel();
        if(remember){_back.Push((_screen,_key));_forward.Clear();}
        if(screen=="lyrics")_followLyrics=true;
        else if(_screen=="lyrics"){_lyricRequest?.Cancel();_requestedLyricTrack=null;}
        var previous=_screen;
        _screen=screen;_key=key;_limit=70;
        Rebuild(MotionPolicy.Navigation(previous,screen,backwards));
        if(screen=="search" && _searchBox is { } box)
            DispatcherQueue.TryEnqueue(() =>
            {
                if(!_closed && !_closing && _screen=="search" && ReferenceEquals(_searchBox,box))
                    box.Focus(FocusState.Programmatic);
            });
    }
    private void GoBack(bool reverse=false)
    {
        var from=reverse?_forward:_back;
        var to=reverse?_back:_forward;
        if(from.Count==0)
        {
            if(!reverse&&_screen!="home")Navigate("home",backwards:true);
            return;
        }
        var last=from.Pop();to.Push((_screen,_key));Navigate(last.View,last.Key,remember:false,backwards:!reverse);
    }

    private async Task PlayTracksAsync(IReadOnlyList<Track> tracks, int startIndex=0)
    {
        if(tracks.Count==0)return;
        _queue.Replace(tracks.Select(t=>t.Id),Math.Clamp(startIndex,0,tracks.Count-1));
        await PlayItemAsync(_queue.Current);
    }
    private async Task PlayItemAsync(QueueItem? item)
    {
        if(_closed||item is null)return;
#if SPOTLESS_MUSIC_SOURCES
        ClaimExternalAudioIntent();
        StopYouTube();
        StopExternalAudio();
#endif
        if(!_trackIndex.TryGetValue(item.TrackId,out var track)||!LocalFiles.TryFile(track.Path,out _))
        {
            _audio.Stop();_loadedTrack=null;Rebuild();
            Notice("Track unavailable","The file is missing or is on an unplugged drive.",InfoBarSeverity.Warning);
            SaveSoon();return;
        }
        var serial=++_loadSerial;
        if(_loadedTrack?.Id==track.Id && string.Equals(_audio.Path,track.Path,StringComparison.OrdinalIgnoreCase) && !_audio.IsLoading)
        {
            if(!string.IsNullOrEmpty(_audio.Error)) { /* Retry the same file below. */ }
            else
            {
                _audio.Seek(TimeSpan.Zero);_audio.Play();Rebuild();SaveSoon();return;
            }
        }
        _loadedTrack=track;
        MarkRecent(track);
        _lyricTrack=null;_lyricLines=Array.Empty<LyricLine>();_hasTimedLyrics=false;
        Rebuild();
        SaveSoon();
        try
        {
            await _audio.LoadAsync(track.Path,true,track.Title,track.Artist,track.Album,track.ArtPath);
            if(serial==_loadSerial&&!string.IsNullOrEmpty(_audio.Error))
                Notice("Playback couldn’t start",_audio.Error,InfoBarSeverity.Error);
        }
        catch(Exception ex) when(LocalFiles.IsFileError(ex) || ex is System.Runtime.InteropServices.COMException)
        {
            if(serial==_loadSerial)Notice("Playback couldn’t start","Check the file and try playing it again.",InfoBarSeverity.Error);
        }
    }
    private async Task ToggleAsync()
    {
        if(_audio.IsLoading){_audio.Toggle();return;}
        if(_queue.Current is { } item)
        {
            if(Current is { } t && _audio.Path==t.Path && string.IsNullOrEmpty(_audio.Error))
                _audio.Toggle();
            else await PlayItemAsync(item);
        }
        else if(_tracks.Count>0)await PlayTracksAsync(_tracks);
    }
    private async Task AdvanceAsync(bool previous=false,bool automatic=false)
    {
        if(_closed)return;
        if(previous && _audio.Position.TotalSeconds>3)
        {
            _audio.Seek(TimeSpan.Zero);
            return;
        }
        var item=previous?_queue.Previous():_queue.Next(automatic);
        if(item is not null)await PlayItemAsync(item);
        else if(automatic) { _audio.Stop(); UpdatePlayhead(); SaveSoon(); }
    }
    private void ToggleFavorite(Track track)
    {
        var liked=_state.Favorites.Contains(track.Id);
        if(liked) _state.Favorites.Remove(track.Id); else _state.Favorites.Add(track.Id);
        SaveSoon(); Rebuild();
        Notice(liked?"Removed from Liked Songs":"Added to Liked Songs",track.Title);
    }
    private void AddToQueue(Track track,bool next)
    {
        _queue.Enqueue(track.Id,next);SaveSoon();Rebuild();Notice(next?"Playing next":"Added to queue",track.Title);
    }
    private void ToggleShuffle()
    {
        _queue.Shuffle=!_queue.Shuffle;SaveSoon();Rebuild();
        Notice(_queue.Shuffle?"Shuffle on":"Shuffle off","");
    }
    private void CycleRepeat()
    {
        _queue.Repeat = _queue.Repeat switch { RepeatMode.Off=>RepeatMode.All,RepeatMode.All=>RepeatMode.One,_=>RepeatMode.Off };
        SaveSoon();Rebuild();
        Notice(_queue.Repeat switch { RepeatMode.Off=>"Repeat off", RepeatMode.All=>"Repeat queue",_=>"Repeat track" },"");
    }

    private async Task ChangeLyricsAsync()
    {
        if(Current is not { } track)return;
        try
        {
            var path=await LocalMediaPicker.PickLyricsAsync(this);
            if(path is null)return;
            var lines=await LrcParser.LoadFileAsync(path,_lifetime.Token);
            if(lines.Count==0){Notice("No readable lyrics","Choose an LRC or text file.",InfoBarSeverity.Warning);return;}
            _state.Settings["lyrics:"+track.Id]=path;SaveSoon();_lyricTrack=null;Rebuild();
        }
        catch(OperationCanceledException) when(_lifetime.IsCancellationRequested){}
        catch(Exception ex) when(LocalFiles.IsFileError(ex) || ex is System.Runtime.InteropServices.COMException)
        {Notice("Couldn’t read this lyrics file","Choose a valid LRC or text file.",InfoBarSeverity.Warning);}
    }
    private async Task ReadLyricsAsync(Track track)
    {
        _lyricRequest?.Cancel();
        var current=new CancellationTokenSource();
        _lyricRequest=current;_requestedLyricTrack=track.Id;
        try
        {
            var lines=_state.Settings.TryGetValue("lyrics:"+track.Id,out var path) && LocalFiles.TryFile(path,out _)
                ? await LrcParser.LoadFileAsync(path,current.Token)
                : await LrcParser.LoadAsync(track.Path,current.Token);
            if(current.IsCancellationRequested||Current?.Id!=track.Id||_screen!="lyrics")return;
            _lyricTrack=track.Id;_lyricLines=lines;_hasTimedLyrics=lines.Any(l=>l.Time>TimeSpan.Zero);_activeLyric=int.MinValue;
            Rebuild();
        }
        catch(OperationCanceledException) when(current.IsCancellationRequested){}
        catch(Exception ex) when(ex is IOException or UnauthorizedAccessException or ArgumentException)
        {
            if(!current.IsCancellationRequested&&_screen=="lyrics")
            { _lyricTrack=track.Id;_lyricLines=Array.Empty<LyricLine>();_hasTimedLyrics=false;Rebuild(); }
        }
        finally {if(_lyricRequest==current){_lyricRequest=null;_requestedLyricTrack=null;} current.Dispose();}
    }

    private void Notice(string title,string body,InfoBarSeverity severity=InfoBarSeverity.Informational)
    {
        if(_info is not null&&!_closed)
        {
            _info.Title=title;_info.Message=body;_info.Severity=severity;_info.IsOpen=true;
        }
    }

    private void AddKeys()
    {
        void Key(VirtualKey key,VirtualKeyModifiers mod,Action run)
        {
            var a=new KeyboardAccelerator{Key=key,Modifiers=mod};
            a.Invoked+=(_,e)=>
            {
                // Ctrl+arrow moves by word in native editors rather than changing songs.
                if(mod==VirtualKeyModifiers.Control && key is (VirtualKey.Left or VirtualKey.Right)
                    && Shell.XamlRoot is { } root
                    && FocusManager.GetFocusedElement(root) is (TextBox or PasswordBox or RichEditBox))
                    return;
                e.Handled=true;
                run();
            };
            Shell.KeyboardAccelerators.Add(a);
        }
        Key(VirtualKey.K,VirtualKeyModifiers.Control,()=>Navigate("search"));
        Key(VirtualKey.O,VirtualKeyModifiers.Control,async ()=>await PickFilesAsync());
        Key(VirtualKey.Left,VirtualKeyModifiers.Menu,()=>GoBack());
        Key(VirtualKey.Right,VirtualKeyModifiers.Menu,()=>GoBack(true));
        Key(VirtualKey.Right,VirtualKeyModifiers.Control,async ()=>await AdvanceAsync());
        Key(VirtualKey.Left,VirtualKeyModifiers.Control,async ()=>await AdvanceAsync(previous:true));
        Key(VirtualKey.P,VirtualKeyModifiers.Control,async ()=>await ToggleAsync());
        Key(VirtualKey.F11,VirtualKeyModifiers.None,()=>{_fullscreenPreview=!_fullscreenPreview;AppWindow.SetPresenter(_fullscreenPreview?AppWindowPresenterKind.FullScreen:AppWindowPresenterKind.Overlapped);});
        Key(VirtualKey.Escape,VirtualKeyModifiers.None,()=>
        {
            if(_fullscreenPreview){_fullscreenPreview=false;AppWindow.SetPresenter(AppWindowPresenterKind.Overlapped);}
            else GoBack();
        });
    }

    private static string Clock(TimeSpan t) => t.TotalHours>=1?t.ToString(@"h\:mm\:ss"):t.ToString(@"m\:ss");
    private void OnAudioChanged()
    {
        if(_closed)return;
        UpdatePlayhead();
        if(!string.IsNullOrEmpty(_audio.Error)) Notice("Playback issue",_audio.Error,InfoBarSeverity.Warning);
    }
}
