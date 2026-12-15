using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using Microsoft.UI;
using Microsoft.UI.Xaml;
using Microsoft.UI.Windowing;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Input;
using Microsoft.UI.Xaml.Media;
using Spotless.Core;
using Windows.Foundation;
using Windows.System;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private TextBlock? _elapsed, _duration, _format;
    private Slider? _scrub;
    private Button? _playButton;
    private Grid? _motionFrame;
    private FrameworkElement? _scene;
    private Border? _dock;
    private DockStyle? _dockStyle;
    private Grid? _dockArt;
    private TextBlock? _dockTitle, _dockArtist;
    private Button? _dockShuffle, _dockRepeat, _dockLyrics, _dockQueue, _dockSound;
    private Track? _dockTrack;
    private bool _hasDockTrack, _updatingVolume;
    private (bool Shuffle, RepeatMode Repeat, bool Lyrics, bool Queue, bool Muted)? _dockState;
    private Border[] _waveBars=Array.Empty<Border>();
    private bool _ticking;
    private int _waveLit;
    private double _beforeMute=.7;
    private bool? _shownPlaying;
    private Slider? _volumeSlider;

    private void Rebuild(Arrival? arrival=null)
    {
        if(_closed||_closing)return;
        _motion.Stop();
        var surface=MotionPolicy.Surface(_screen);
        var immersive=surface is RouteSurface.Stage or RouteSurface.Compact;
        var style=MotionPolicy.Dock(_screen,_layout);
        if(_dock is null || style!=_dockStyle)ReleaseDock();
        if(_scene is not null)Shell.Children.Remove(_scene);
        if(_info is not null)Shell.Children.Remove(_info);
        _motionFrame=null;_format=null;
        _lyricScroll=null;_lyricLabels.Clear();_searchBox=null;_searchHost=null;
        Shell.RequestedTheme=ElementTheme.Light;
        Shell.Background=Ui.Brush(Ui.HighContrast?"#272727":"#00FFFFFF");

        if(surface==RouteSurface.Welcome)
        {
            DrawWelcome();
            _scene=(FrameworkElement)Shell.Children[0];
        }
        else
        {
            _scene=immersive ? DrawStage() : DrawLibraryShell(style.HasValue);
            // The transport is an independent sibling, not a descendant of the
            // incoming route. This preserves focus, capture, controls and artwork.
            Shell.Children.Insert(0,_scene);
        }

        if(style is { } mode)
        {
            if(_dock is null)
            {
                _dock=Dock(mode.Immersed);
                _dockStyle=mode;
                _dock.Height=mode.Height;
                _dock.Margin=new Thickness(mode.Inset,0,mode.Inset,mode.Bottom);
                _dock.VerticalAlignment=VerticalAlignment.Bottom;
                Shell.Children.Add(_dock);
            }
            RefreshDock(mode.Immersed);
        }
        _info = new InfoBar
        {
            HorizontalAlignment=HorizontalAlignment.Right, VerticalAlignment=VerticalAlignment.Bottom,
            Margin=new Thickness(15,10,22,surface==RouteSurface.Welcome?24:immersive?122:110), MaxWidth=380, IsClosable=true,
            CornerRadius=new CornerRadius(13),FontFamily=Ui.BodyFont
        };
        if(surface!=RouteSurface.Compact)Shell.Children.Add(_info);
        UpdatePlayhead();
        if(arrival is { } cue && _motionFrame is { } frame)_motion.Play(frame,cue);
    }

    private void ReleaseDock()
    {
        if(_dock is not null)Shell.Children.Remove(_dock);
        _dock=null;_dockStyle=null;
        _dockArt=null;_dockTitle=null;_dockArtist=null;_dockTrack=null;_hasDockTrack=false;
        _dockShuffle=null;_dockRepeat=null;_dockLyrics=null;_dockQueue=null;_dockSound=null;_dockState=null;
        _scrub=null;_playButton=null;_elapsed=null;_duration=null;_shownPlaying=null;_volumeSlider=null;
        _waveBars=Array.Empty<Border>();_waveLit=0;
    }

    private Grid DrawLibraryShell(bool showLocalDock)
    {
        StartupTrace.Optional("chrome:library-colors",()=>SetCaption(immersed:false));
        // Reserve the same visual space as before. Spotify read-only metadata
        // never receives a local transport or a route-fade over one.
        var canvas=Ui.Rows(Ui.Star,Ui.Px(showLocalDock?(_layout>=2?104:91):18));
        canvas.Background=Ui.Gradient(new Point(0,0),new Point(1,1),("#E5AD9C91",0),("#EAE5DBD0",.43),("#E6B5AEC0",.79),("#E38F8B95",1));
        var centre=Ui.Grid(Ui.Px(_layout>=2?218:_layout==1?68:0),Ui.Star);
        centre.Margin=new Thickness(_layout>=2?20:8,_layout>=2?20:8,_layout>=2?20:8,0);
        var surround=Ui.Card(new AcrylicBrush{TintColor=Ui.C("#322D34"),TintOpacity=.88,TintLuminosityOpacity=.43,FallbackColor=Ui.C("#39343B")},
            _layout>=2?27:20,centre,"#4CFFFFFF");
        Ui.Put(canvas,surround);
        if(_layout>0)Ui.Put(centre,Sidebar(_layout==1));
        var frame=Ui.Rows(Ui.Px(_layout>=2?69:55),Ui.Star);
        var paper=Ui.Card(Ui.Brush(Ui.Paper),_layout>=2?27:19,frame);
        Ui.Put(centre,paper,1);
        Ui.Put(frame,Header(false));
        _motionFrame=new Grid{Margin=new Thickness(_layout>=2?30:16,0,_layout>=2?25:16,20)};
        var screen=_screen switch
        {
            "home"=>Home(),
            "library"=>Library(),
#if SPOTLESS_MUSIC_SOURCES
            "sources"=>PlaybackSourcesPage(),
            "navidrome"=>NavidromePage(),
            "jamendo"=>JamendoPage(),
#else
            "spotify"=>SpotifyLibraryPage(),
#endif
            "album"=>AlbumPage(),
            "artist"=>ArtistPage(),
            "playlist"=>PlaylistPage(),
            "search"=>Search(),
            "settings"=>Settings(),
            _=>Home()
        };
        _motionFrame.Children.Add(screen);
        Ui.Put(frame,_motionFrame,row:1);
        return canvas;
    }

    private Grid DrawStage()
    {
        StartupTrace.Optional("chrome:stage-colors",()=>SetCaption(immersed:true));
        var stage=Ui.Rows(Ui.Px(_screen=="mini"?48:84),Ui.Star,Ui.Px(_screen=="mini"?12:133));
        stage.Background=Ui.ArtGradient(Ui.C("#C77922"));
        if(Current is { } current) ApplyPalette(stage,current.ArtPath);
        var dim=new RadialGradientBrush{Center=new Point(.48,.37),GradientOrigin=new Point(.48,.37),RadiusX=.66,RadiusY=.67};
        dim.GradientStops.Add(new GradientStop{Color=Ui.C("#AF250F15"),Offset=0});
        dim.GradientStops.Add(new GradientStop{Color=Ui.C("#3D1C0C12"),Offset=.64});
        dim.GradientStops.Add(new GradientStop{Color=Ui.C("#00FFFFFF"),Offset=1});
        var haze=new Grid{Background=dim,IsHitTestVisible=false};
        Grid.SetRowSpan(haze,3);Ui.Put(stage,haze);
        Ui.Put(stage,Header(true));
        _motionFrame=new Grid();
        _motionFrame.Children.Add(_screen switch { "player"=>CoverFlow(),"lyrics"=>LyricsPage(),"queue"=>QueuePage(),_=>CompactPlayer() });
        Ui.Put(stage,_motionFrame,row:1);
        return stage;
    }

    private void SetCaption(bool immersed)
    {
        if(!AppWindowTitleBar.IsCustomizationSupported())return;
        var cap=AppWindow.TitleBar;
        cap.ButtonBackgroundColor=Colors.Transparent;
        cap.ButtonInactiveBackgroundColor=Colors.Transparent;
        cap.ButtonForegroundColor=immersed?Colors.White:Ui.C(Ui.Ink);
        cap.ButtonInactiveForegroundColor=immersed?Ui.C("#FFE6D6"):Ui.C(Ui.Muted);
        cap.ButtonHoverBackgroundColor=Ui.C(immersed?"#36FFFFFF":"#18000000");
        cap.ButtonPressedBackgroundColor=Ui.C(immersed?"#55FFFFFF":"#30000000");
        cap.ButtonHoverForegroundColor=cap.ButtonForegroundColor;
        cap.ButtonPressedForegroundColor=cap.ButtonForegroundColor;
    }

    private Grid Header(bool immersed)
    {
        var foreground=immersed?Ui.White:Ui.Ink;
        var exactStage=immersed&&_screen!="mini"&&_layout>=2;
        var h=exactStage?Ui.Grid(Ui.Px(160),Ui.Star,Ui.Auto,Ui.Star,Ui.Px(160)):
            Ui.Grid(Ui.Auto,Ui.Auto,Ui.Star,Ui.Px(_fullscreenPreview?16:150));
        h.Margin=exactStage?new Thickness(30,0,30,0):new Thickness(_layout>=2?24:8,immersed?0:4,0,0);
        var left=Ui.HStack(5);Ui.Put(h,left);
        if(immersed)
        {
            left.Children.Add(BrandButton(_layout==0||_screen=="mini"));
        }
        else
        {
            left.Children.Add(Ui.IconButton("back","Back",()=>GoBack(),foreground,size:36));
            if(_layout>0)left.Children.Add(Ui.IconButton("forward","Forward",()=>GoBack(true),foreground,size:36));
            if(_layout==0)
            {
                left.Children.Add(Ui.IconButton("home","Home",()=>Navigate("home"),foreground,size:36));
                left.Children.Add(Ui.IconButton("search","Search",()=>Navigate("search"),foreground,size:36));
                left.Children.Add(Ui.IconButton("library","Library",()=>Navigate("library"),foreground,size:36));
                var settings=Ui.IconButton("settings","Settings & library",()=>Navigate("settings"),foreground,size:36);
                AutomationProperties.SetAutomationId(settings,"SpotlessCompactSettings");
                left.Children.Add(settings);
            }
        }
        var tabs=Ui.HStack(3);
        tabs.Margin=new Thickness(immersed?16:_layout>=2?18:5,0,0,0);
        if(immersed&&_screen!="mini")
        {
            foreach(var (view,label,icon) in new[]{("player","Now Playing","wave"),("lyrics","Lyrics","lyrics"),("queue","Queue","queue")})
            {
                bool selected=_screen==view;
                if(_layout<=1)
                    tabs.Children.Add(Ui.IconButton(icon,label,()=>Navigate(view),Ui.White,selected?"#4CFFFFFF":null,size:39));
                else
                    tabs.Children.Add(Ui.Action(label,Ui.Text(label,13,Ui.White,bold:selected),()=>Navigate(view),selected?"#4CFFFFFF":null,
                        radius:24,padding:new Thickness(18,9,18,9)));
            }
        }
        else if(!immersed&&_layout>=2)
        {
            foreach(var (view,label) in new[]{("home","For you"),("library","Albums"),("playlist","Playlists")})
            {
                bool selected=_screen==view||view=="library"&&_screen=="album";
                tabs.Children.Add(Ui.Action(label,Ui.Text(label,14,selected?Ui.Ink:Ui.Muted,bold:selected),()=>Navigate(view),
                    selected?"#0E352C33":null,radius:12,padding:new Thickness(13,8,13,8)));
            }
        }
        else if(_screen=="mini")tabs.Children.Add(Ui.IconButton("expand","Return to full player",CloseMini,Ui.White,size:38));
        if(exactStage)
        {
            tabs.Margin=new Thickness(0);
            var switcher=Ui.Card(Ui.Brush("#65170D0A"),27,tabs,"#22FFFFFF",new Thickness(3));
            switcher.VerticalAlignment=VerticalAlignment.Center;Ui.Put(h,switcher,2);
        }
        else Ui.Put(h,tabs,1);
        var drag=new Grid { Background=Ui.Brush("#00FFFFFF"),HorizontalAlignment=HorizontalAlignment.Stretch };
        Ui.Put(h,drag,exactStage?3:2);
        drag.Loaded+=(_,_)=>{if(!_closed&&ExtendsContentIntoTitleBar)StartupTrace.Optional("chrome:drag-region",()=>SetTitleBar(drag));};
        return h;
    }

    private Button BrandButton(bool compact=false)
    {
        var brand=Ui.HStack(9);
        brand.Children.Add(Ui.Artwork("ms-appx:///Assets/Ui/Spotless.png",36,10));
        if(!compact)brand.Children.Add(Ui.Text("Spotless",24,Ui.White,title:true,bold:true));
        return Ui.Action("Spotless home",brand,()=>Navigate("home"),radius:9,padding:new Thickness(3,2,9,2));
    }
    private FrameworkElement Sidebar(bool compact)
    {
        var rail=Ui.Rows(Ui.Auto,Ui.Star,Ui.Auto);
        rail.Margin=new Thickness(compact?6:16,18,compact?6:16,17);
        var brand=BrandButton(compact);Ui.Put(rail,brand);
        var group=Ui.VStack(3);group.Margin=new Thickness(0,16,0,0);
        group.Children.Add(Nav("search","Search","search",compact));
        if(!compact)group.Children.Add(Ui.Line("#1EFFFFFF"));
        group.Children.Add(Nav("home","Home","home",compact));
        group.Children.Add(Nav("library","Library","library",compact));
#if SPOTLESS_MUSIC_SOURCES
        group.Children.Add(Nav("sources","Music sources","disc",compact));
#endif
        group.Children.Add(Nav("player","Now Playing","wave",compact));
        group.Children.Add(Nav("queue","Queue","queue",compact));
        if(!compact)
        {
            var section=Ui.Caption("Your music",Ui.RailSub);section.Margin=new Thickness(11,17,0,4);group.Children.Add(section);
            group.Children.Add(Nav("playlist","Liked Songs","heart",false,"liked"));
            group.Children.Add(Nav("library","Albums","disc",false));
            group.Children.Add(Nav("artist","Artists","artist",false));
            group.Children.Add(Nav("playlist","Recently played","history",false,"recent"));
            var lists=Ui.Grid(Ui.Star,Ui.Auto);lists.Margin=new Thickness(11,15,1,3);
            Ui.Put(lists,Ui.Caption("Playlists",Ui.RailSub));
            Ui.Put(lists,Ui.IconButton("add","New playlist",async()=>await NewPlaylistAsync(),Ui.RailSub,size:32),1);
            group.Children.Add(lists);
            foreach(var pl in _state.Playlists.Take(30))
            {
                var tracks=TracksFor(pl.TrackIds);
                group.Children.Add(Nav("playlist",pl.Name,"queue",false,pl.Id.ToString("D"),tracks.FirstOrDefault()?.ArtPath));
            }
        }
        Ui.Put(rail,Ui.Scroll(group),row:1);
        var settings=Nav("settings",compact?"Settings":"Settings & library","settings",compact);
        settings.Margin=new Thickness(0,10,0,0);Ui.Put(rail,settings,row:2);
        return rail;
    }
    private Button Nav(string view,string name,string icon,bool compact,string? key=null,string? art=null)
    {
        var on=_screen==view && ((_key??"")== (key??""));
        var row=Ui.HStack(12);
        row.Children.Add(art is not null?Ui.Artwork(art,27,6):Ui.Icon(icon,on?"#9FF9BA":Ui.RailText,19));
        if(!compact)row.Children.Add(Ui.Text(name,14,Ui.RailText,bold:on));
        var button=Ui.Action(name,row,()=>Navigate(view,key),on?"#2BFFFFFF":null,
            radius:11,padding:new Thickness(compact?8:11,3,compact?8:6,3));
        button.HorizontalAlignment=HorizontalAlignment.Stretch;button.HorizontalContentAlignment=compact?HorizontalAlignment.Center:HorizontalAlignment.Left;
        button.Height=39;Ui.SetTooltip(button,name);
        return button;
    }

    private static AcrylicBrush DockGlass(bool immersive) => new()
    {
        TintColor=Ui.C(immersive?"#493837":"#2B282E"), TintOpacity=immersive?.46:.89,
        TintLuminosityOpacity=immersive?.51:.35, FallbackColor=Ui.C(immersive?"#372D31":"#302B33")
    };

    private Border Dock(bool immersive)
    {
        bool wide=_layout>=3, medium=_layout==2, tight=_layout==0;
        var dock=Ui.Grid(Ui.Px(tight?61:wide?205:medium?144:136),Ui.Auto,Ui.Star,Ui.Auto);
        dock.ColumnSpacing=wide?12:6;
        var raised=Ui.Card(DockGlass(immersive),44,dock,"#5CFFFFFF",new Thickness(wide?17:8,0,wide?16:8,0));
        var now=Ui.Grid(Ui.Auto,Ui.Star);now.ColumnSpacing=9;
        _dockArt=new Grid();
        Ui.Put(now,_dockArt);
        if(!tight)
        {
            var name=Ui.VStack(3);name.VerticalAlignment=VerticalAlignment.Center;
            _dockTitle=Ui.Text("",13.7,Ui.White,bold:true);
            _dockArtist=Ui.Text("",11.8,"#DCD3D6");
            name.Children.Add(_dockTitle);
            name.Children.Add(_dockArtist);
            Ui.Put(now,name,1);
        }
        var go=Ui.Action("Open player",now,()=>Navigate("player"),radius:13,padding:new Thickness(4));
        go.HorizontalAlignment=HorizontalAlignment.Stretch;go.HorizontalContentAlignment=HorizontalAlignment.Stretch;
        Ui.Put(dock,go);
        var buttons=Ui.HStack(2);
        if(wide)
        {
            _dockShuffle=Ui.IconButton("shuffle","Shuffle",ToggleShuffle,"#E0D6D6",size:35);
            buttons.Children.Add(_dockShuffle);
        }
        buttons.Children.Add(Ui.IconButton("previous","Previous track",async()=>await AdvanceAsync(previous:true),Ui.White,size:wide?40:35));
        _playButton=Ui.IconButton("play","Play",async()=>await ToggleAsync(),Ui.Ink,"#F5FAF3",size:wide?47:42);
        buttons.Children.Add(_playButton);
        buttons.Children.Add(Ui.IconButton("next","Next track",async()=>await AdvanceAsync(),Ui.White,size:wide?40:35));
        if(wide)
        {
            _dockRepeat=Ui.IconButton("repeat","Repeat",CycleRepeat,"#E0D6D6",size:35);
            buttons.Children.Add(_dockRepeat);
        }
        Ui.Put(dock,buttons,1);

        Ui.Put(dock,Progress(wide),2);
        var tools=Ui.HStack(wide?5:1);
        if(!tight)
        {
            _dockLyrics=Ui.IconButton("lyrics","Lyrics",()=>Navigate("lyrics"),Ui.White,size:wide?37:32);
            tools.Children.Add(_dockLyrics);
        }
        _dockQueue=Ui.IconButton("queue","Queue",()=>Navigate("queue"),Ui.White,size:wide?37:32);
        tools.Children.Add(_dockQueue);
        if(wide||medium)
        {
            var volume=Ui.IconButton("speaker","Mute or unmute",ink:Ui.White,size:34);
            _dockSound=volume;
            volume.Click+=(_,_)=>{
                if(_audio.Volume>0){_beforeMute=_audio.Volume;_audio.Volume=0;}else _audio.Volume=_beforeMute;
                RefreshDock(immersive);
                SaveSoon();
            };
            tools.Children.Add(volume);
            var range=new Slider{ Width=wide?70:55,Value=Math.Clamp(_audio.Volume,0,1)*100,Minimum=0,Maximum=100,
                Height=28,VerticalAlignment=VerticalAlignment.Center,Foreground=Ui.Brush("#ECF1EA") };
            _volumeSlider=range;
            foreach(var key in new[]{"SliderThumbBackground","SliderThumbBackgroundPointerOver","SliderThumbBackgroundPressed",
                "SliderTrackValueFill","SliderTrackValueFillPointerOver","SliderTrackValueFillPressed"})
                range.Resources[key]=Ui.Brush("#F1FAF0");
            AutomationProperties.SetName(range,"Volume");
            range.ValueChanged+=(_,e)=>{
                if(_updatingVolume||!ReferenceEquals(_volumeSlider,range))return;
                _audio.Volume=e.NewValue/100;
                RefreshDock(immersive);
                SaveSoon();
            };
            tools.Children.Add(range);
        }
        if(!tight)tools.Children.Add(Ui.IconButton("screen","Compact player",OpenMini,Ui.White,size:wide?39:33));
        Ui.Put(dock,tools,3);
        return raised;
    }

    private void RefreshDock(bool immersive)
    {
        var current=Current;
        if(!_hasDockTrack||!ReferenceEquals(_dockTrack,current))
        {
            bool wasMounted=_hasDockTrack;
            _hasDockTrack=true;_dockTrack=current;
            if(_dockTitle is not null)_dockTitle.Text=current?.Title??"Not playing";
            if(_dockArtist is not null)_dockArtist.Text=current?.Artist??"Local library";
            if(_dockArt is not null)
            {
                _dockArt.Children.Clear();
                bool wide=_layout>=3;
                _dockArt.Children.Add(Ui.Artwork(current?.ArtPath,wide?48:38,wide?11:8));
            }
            if(immersive && _dock is { } dock)
            {
                // A late decode can only tint its old brush, never the new track's.
                if(wasMounted)dock.Background=DockGlass(true);
                if(dock.Background is AcrylicBrush glass)ApplyGlassPalette(glass,current?.ArtPath,"#362D31",.36);
            }
        }
        var state=(Shuffle:_queue.Shuffle,Repeat:_queue.Repeat,Lyrics:_screen=="lyrics",
            Queue:_screen=="queue",Muted:_audio.Volume<=0);
        static void SetGlyph(Button? button,string key,string color)
        {if(button is not null)button.Content=Ui.Icon(key,color);}
        if(_dockState?.Shuffle!=state.Shuffle)SetGlyph(_dockShuffle,"shuffle",state.Shuffle?"#9DF3AE":"#E0D6D6");
        if(_dockState?.Repeat!=state.Repeat)SetGlyph(_dockRepeat,"repeat",state.Repeat==RepeatMode.Off?"#E0D6D6":"#9DF3AE");
        if(_dockState?.Lyrics!=state.Lyrics)SetGlyph(_dockLyrics,"lyrics",state.Lyrics?"#9DF3AE":Ui.White);
        if(_dockState?.Queue!=state.Queue)SetGlyph(_dockQueue,"queue",state.Queue?"#9DF3AE":Ui.White);
        if(_dockState?.Muted!=state.Muted)SetGlyph(_dockSound,state.Muted?"mute":"speaker",Ui.White);
        _dockState=state;
        if(_volumeSlider is { } volume && Math.Abs(volume.Value-_audio.Volume*100)>.01)
        {
            _updatingVolume=true;
            try{volume.Value=_audio.Volume*100;}
            finally{_updatingVolume=false;}
        }
    }

    private FrameworkElement Progress(bool wide)
    {
        var holder=Ui.Grid(Ui.Auto,Ui.Star,Ui.Auto);holder.ColumnSpacing=wide?9:4;
        _elapsed=Ui.Text("0:00",11.5,"#F5EDEF");_duration=Ui.Text("0:00",11.5,"#F5EDEF");
        if(_layout>0){Ui.Put(holder,_elapsed);Ui.Put(holder,_duration,2);}
        var sliderBox=new Grid{MinWidth=12,Height=43,VerticalAlignment=VerticalAlignment.Center};
        var wave=new Grid { Height=38,VerticalAlignment=VerticalAlignment.Center,ColumnSpacing=1.4,IsHitTestVisible=false };
        int num=wide?66:_layout==2?49:25;
        _waveBars=new Border[num];
        for(int i=0;i<num;i++)
        {
            wave.ColumnDefinitions.Add(new ColumnDefinition{Width=Ui.Star});
            var shape=new Border
            {
                Height=4+(4+18*Math.Pow(Math.Sin(i*.36+1),2))*(.28+.72*(.5+.5*Math.Sin(i*74.154+1))),
                VerticalAlignment=VerticalAlignment.Center,CornerRadius=new CornerRadius(3),Background=Ui.Brush("#68FFFFFF")
            };
            Ui.Put(wave,shape,i);_waveBars[i]=shape;
        }
        var scrub=new Slider{Minimum=0,Maximum=100,SmallChange=1,LargeChange=5,StepFrequency=.1,
            VerticalAlignment=VerticalAlignment.Center,Height=42,
            Opacity=Ui.HighContrast?1:.009,IsThumbToolTipEnabled=false};
        _scrub=scrub;
        AutomationProperties.SetName(scrub,"Playback position");
        scrub.PointerEntered+=(_,_)=>{if(!Ui.HighContrast)scrub.Opacity=.20;};
        scrub.PointerExited+=(_,_)=>{if(!Ui.HighContrast)scrub.Opacity=.009;};
        scrub.ValueChanged+=(_,e)=>
        {
            if(!ReferenceEquals(_scrub,scrub)||_ticking||_audio.IsLoading||!_audio.CanSeek || _audio.Duration<=TimeSpan.Zero)return;
            _isSeeking=true;
            try{
                _audio.Seek(TimeSpan.FromTicks((long)(_audio.Duration.Ticks*(e.NewValue/100))));
                DrawWave(e.NewValue/100);
            }finally{_isSeeking=false;}
        };
        sliderBox.Children.Add(wave);sliderBox.Children.Add(scrub);
        Ui.Put(holder,sliderBox,1);
        return holder;
    }
    private void DrawWave(double progress)
    {
        var next=MotionPolicy.WaveFill(progress,_waveBars.Length);
        if(next==_waveLit)return;
        var brush=Ui.Brush(next>_waveLit?"#FFF9F2":"#68FFFFFF");
        for(int i=Math.Min(next,_waveLit);i<Math.Max(next,_waveLit);i++)_waveBars[i].Background=brush;
        _waveLit=next;
    }
    private void UpdatePlayhead()
    {
        if(_closed)return;
        var opened= !_audio.IsLoading && _audio.Duration>TimeSpan.Zero;
        var pos=opened?_audio.Position:TimeSpan.Zero;
        var dur=opened?_audio.Duration:Current?.Duration??TimeSpan.Zero;
        var playing=_audio.IsLoading?_audio.WantsPlay:_audio.IsPlaying;
        if(_shownPlaying!=playing&&_playButton is not null)
        {
            _shownPlaying=playing;_playButton.Content=Ui.Icon(playing?"pause":"play",Ui.Ink,21);
            AutomationProperties.SetName(_playButton,playing?"Pause":"Play");
            Ui.SetTooltip(_playButton,playing?"Pause":"Play");
        }
        if(_elapsed is not null)_elapsed.Text=Clock(pos);
        if(_duration is not null)_duration.Text=Clock(dur);
        if(_format is not null){
            _format.Text=opened&&!string.IsNullOrEmpty(_audio.Format)&&_audio.Format!="Local"?_audio.Format+" · Local":"Local file";
            if(opened&&!string.IsNullOrEmpty(_audio.SourceDetails))Ui.SetTooltip(_format,_audio.SourceDetails);
        }
        if(_scrub is not null && !_isSeeking && !_audio.HasPendingSeek)
        {
            var p=dur>TimeSpan.Zero?Math.Clamp(pos.TotalMilliseconds/dur.TotalMilliseconds,0,1):0;
            _ticking=true;_scrub.IsEnabled=opened&&_audio.CanSeek;_scrub.Value=p*100;_ticking=false;DrawWave(p);
        }
        UpdateLyrics(pos);
    }
    private global::Windows.Graphics.RectInt32? _expanded;
    private void OpenMini()
    {
        if(!_smoke)
        {
            var p=AppWindow.Position;var s=AppWindow.Size;
            _expanded=new global::Windows.Graphics.RectInt32(p.X,p.Y,s.Width,s.Height);
            if(AppWindow.Presenter is OverlappedPresenter o){o.PreferredMinimumHeight=205;o.IsAlwaysOnTop=true;}
            AppWindow.Resize(new global::Windows.Graphics.SizeInt32(530,235));
        }
        Navigate("mini");
    }
    private void CloseMini() => Navigate("player");

    private void RestoreMiniWindow()
    {
        if(AppWindow.Presenter is OverlappedPresenter o){o.IsAlwaysOnTop=false;o.PreferredMinimumHeight=430;}
        if(_expanded is { } p){_expanded=null;AppWindow.MoveAndResize(p);}
    }
}
