using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Threading.Tasks;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Spotless.Core;
using Windows.ApplicationModel.DataTransfer;
using Windows.Foundation;
using Windows.Graphics.Imaging;
using Windows.Storage;
using Windows.Storage.Streams;
using Windows.UI;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private readonly Dictionary<string,Color> _palette=new(StringComparer.OrdinalIgnoreCase);
    private readonly Dictionary<string,Task<Color?>> _paletteTasks=new(StringComparer.OrdinalIgnoreCase);
    private ScrollViewer? _lyricScroll;
    private readonly List<TextBlock> _lyricLabels=new();
    private Guid? _queueDrag;

    private async Task<Color?> GetPaletteAsync(string? artPath)
    {
        if(Ui.HighContrast||string.IsNullOrEmpty(artPath)||!LocalFiles.TryFile(artPath,out _,16_000_000))return null;
        try
        {
            if(_palette.TryGetValue(artPath,out var color))return color;
            if(!_paletteTasks.TryGetValue(artPath,out var task))_paletteTasks[artPath]=task=ReadPaletteAsync(artPath);
            try
            {
                var result=await task;
                if(result is null||_closed)return null;
                if(_palette.Count>=384)_palette.Clear();
                _palette[artPath]=result.Value;
                return result;
            }
            finally {if(_paletteTasks.TryGetValue(artPath,out var queued)&&queued==task)_paletteTasks.Remove(artPath);}
        }
        catch(Exception e) when(LocalFiles.IsFileError(e)||e is System.Runtime.InteropServices.COMException) { return null; }
    }
    private async void ApplyPalette(FrameworkElement target,string? artPath,bool rose=false)
    {
        if(await GetPaletteAsync(artPath) is not { } color)return;
        var brush=Ui.ArtGradient(color,rose);
        if(target is Border b)b.Background=brush;
        if(target is Panel p)p.Background=brush;
    }
    private async void ApplyGlassPalette(AcrylicBrush target,string? artPath,string neutral,double strength)
    {
        if(await GetPaletteAsync(artPath) is not { } color)return;
        target.TintColor=Ui.Mix(Ui.C(neutral),color,Math.Min(.62,strength+.14));
        target.FallbackColor=Ui.Mix(Ui.C(neutral),color,strength);
    }
    private static async Task<Color?> ReadPaletteAsync(string path)
    {
        StorageFile f=await StorageFile.GetFileFromPathAsync(path);
        using IRandomAccessStream stream=await f.OpenAsync(FileAccessMode.Read);
        if(stream.Size>16_000_000)return null;
        var dec=await BitmapDecoder.CreateAsync(stream);
        if(dec.PixelHeight==0||dec.PixelWidth==0||dec.PixelHeight>8192||dec.PixelWidth>8192)return null;
        var pix=await dec.GetPixelDataAsync(BitmapPixelFormat.Bgra8,BitmapAlphaMode.Straight,
            new BitmapTransform { ScaledWidth=24,ScaledHeight=24 },
            ExifOrientationMode.IgnoreExifOrientation,ColorManagementMode.ColorManageToSRgb);
        byte[] a=pix.DetachPixelData();double r=0,g=0,b=0,n=0;
        for(int i=0;i+3<a.Length;i+=4)
        {
            if(a[i+3]<160)continue;
            double high=Math.Max(a[i+2],Math.Max(a[i+1],a[i])),low=Math.Min(a[i+2],Math.Min(a[i+1],a[i]));
            if(high<24||low>239)continue;
            double w=1.0+5.4*(high-low)/255;
            r+=a[i+2]*w;g+=a[i+1]*w;b+=a[i]*w;n+=w;
        }
        if(n<=0)return null;
        return Color.FromArgb(255,(byte)Math.Clamp(r/n,0,255),(byte)Math.Clamp(g/n,0,255),(byte)Math.Clamp(b/n,0,255));
    }

    private FrameworkElement CoverFlow()
    {
        var empty=_tracks.Count==0;
        var wrap=Ui.Rows(Ui.Star,Ui.Auto);
        wrap.Margin=new Thickness(10,7,10,8);
        if(empty)
        {
            var blank=Ui.VStack(16);blank.HorizontalAlignment=HorizontalAlignment.Center;blank.VerticalAlignment=VerticalAlignment.Center;
            var glyph=Ui.Icon("disc","#B3FFFFFF",96);glyph.HorizontalAlignment=HorizontalAlignment.Center;blank.Children.Add(glyph);
            blank.Children.Add(Ui.Text("Nothing playing",40,Ui.White,title:true,bold:true));
            blank.Children.Add(Ui.Pill("Go to your library","library",()=>Navigate("library"),true));
            Ui.Put(wrap,blank);return wrap;
        }
        var entries=_queue.Items;
        var fallback=_tracks;
        var current=_queue.CurrentIndex;
        var selection=new List<(Track Track,Guid? Item,int Offset)>();
        if(entries.Count>0&&current>=0)
        {
            var n=entries.Count;
            var occupied=new HashSet<Guid>();
            foreach(int o in new[]{0, -1,1,-2,2})
            {
                var e=entries[(current+o+n*3)%n];
                if(occupied.Add(e.Id)&&_trackIndex.TryGetValue(e.TrackId,out var t)) selection.Add((t,e.Id,o));
            }
        }
        if(selection.Count==0)selection=fallback.Take(5).Select((t,i)=>(t,(Guid?)null,new[]{0,-1,1,-2,2}[i])).ToList();
        var carousel=new Grid{Width=1180,Height=553,VerticalAlignment=VerticalAlignment.Center,HorizontalAlignment=HorizontalAlignment.Center};
        foreach(var (track,id,offset) in selection.OrderByDescending(x=>Math.Abs(x.Offset)))
        {
            var distance=Math.Abs(offset);
            var sleeve=Ui.VStack(8);
            var pic=Ui.Artwork(track.ArtPath,402,23,large:true);sleeve.Children.Add(pic);
            var title=Ui.Text(track.Title,29,Ui.White,title:true,bold:true);
            var artist=Ui.Text(track.Artist,17.5,"#F5E6E4");
            var label=Ui.VStack(2);
            if(offset==0){title.TextAlignment=TextAlignment.Center;artist.TextAlignment=TextAlignment.Center;}
            else {title.MaxWidth=214;artist.MaxWidth=214;label.HorizontalAlignment=offset<0?HorizontalAlignment.Left:HorizontalAlignment.Right;}
            label.Children.Add(title);label.Children.Add(artist);label.Margin=new Thickness(12,4,12,8);
            sleeve.Children.Add(label);
            var sheen=new AcrylicBrush
            {
                TintColor=Ui.C("#655251"),TintOpacity=.37,TintLuminosityOpacity=.53,FallbackColor=Ui.C("#42373B")
            };
            ApplyGlassPalette(sheen,Current?.ArtPath??track.ArtPath,"#45373D",.38);
            var skin=Ui.Card(sheen,30,sleeve,offset==0?"#ACFFEFE9":"#68FFF4EC",new Thickness(8));
            var drop=Ui.Action("Play "+track.Title,skin,async()=>{
                if(id is not null)await PlayItemAsync(_queue.Select(id.Value));
                else await PlayTracksAsync(fallback,Math.Max(0,fallback.IndexOf(track)));
            },radius:30,padding:new Thickness(0));
            drop.VerticalAlignment=VerticalAlignment.Center;drop.HorizontalAlignment=HorizontalAlignment.Center;
            drop.RenderTransformOrigin=new Point(.5,.51);
            var scale=distance==0?1:distance==1?.88:.76;
            drop.RenderTransform=new CompositeTransform{ScaleX=scale,ScaleY=scale,TranslateX=offset*218,TranslateY=distance*9};
            if(offset!=0)
                drop.Projection=new PlaneProjection {RotationY=-Math.Sign(offset)*(distance==1?25:31),CenterOfRotationX=.5};
            drop.Opacity=distance==2?.89:1;
            carousel.Children.Add(drop);
        }
        carousel.KeyDown+=async(_,e)=>{if(e.Key==global::Windows.System.VirtualKey.Left||e.Key==global::Windows.System.VirtualKey.Right)
        {e.Handled=true;await AdvanceAsync(previous:e.Key==global::Windows.System.VirtualKey.Left);} };
        Ui.Put(wrap,new Viewbox{Stretch=Stretch.Uniform,Child=carousel,VerticalAlignment=VerticalAlignment.Center});
        _format=Ui.Text("Local file",11,"#FFF3EC");_format.HorizontalAlignment=HorizontalAlignment.Center;
        Ui.Put(wrap,_format,row:1);return wrap;
    }

    private FrameworkElement StageCurrent(double size)
    {
        var section=Ui.VStack(12);var track=Current;
        var cover=Ui.Artwork(track?.ArtPath,0,25,large:true);cover.Height=size;
        cover.SizeChanged+=(_,e)=>{if(e.NewSize.Width>0&&Math.Abs(cover.Height-e.NewSize.Width)>1.0)cover.Height=e.NewSize.Width;};
        section.Children.Add(cover);
        var meta=Ui.Grid(Ui.Star,Ui.Auto);var trackInfo=Ui.VStack(4);
        trackInfo.Children.Add(Ui.Text(track?.Title??"Not playing",_layout>=2?32:22,Ui.White,title:true,bold:true));
        trackInfo.Children.Add(Ui.Text(track?.Artist??"Choose a track to start",16,"#FFF0E9"));
        _format=Ui.Text("Local file",11,"#F4E4DB");trackInfo.Children.Add(_format);
        Ui.Put(meta,trackInfo);
        if(track is not null)
            Ui.Put(meta,Ui.IconButton(_state.Favorites.Contains(track.Id)?"saved":"heart","Like this track",()=>ToggleFavorite(track),Ui.White,"#31FFFFFF",44,"#39FFFFFF"),1);
        section.Children.Add(meta);
        return section;
    }

    private FrameworkElement LyricsPage()
    {
        var root=Ui.Grid(Ui.Px(_layout>=3?409:_layout>=2?295:0),Ui.Star);
        root.Margin=new Thickness(_layout>=3?107:20,15,_layout>=3?104:20,0);
        root.ColumnSpacing=_layout>=3?87:_layout>=2?32:0;
        if(_layout>=2)
        {
            var art=StageCurrent(_layout>=3?409:295);
            art.VerticalAlignment=VerticalAlignment.Center;Ui.Put(root,art);
        }
        var lyricPane=Ui.Rows(Ui.Auto,Ui.Star);
        var header=Ui.Grid(Ui.Star,Ui.Auto,Ui.Auto);header.ColumnSpacing=5;
        Ui.Put(header,Ui.Caption("Lyrics","#FFF0E5"));
        var cue=Ui.IconButton("down","Follow current line",()=>{_followLyrics=true;_activeLyric=int.MinValue;UpdateLyrics(_audio.Position);},Ui.White,"#2FFFFFFF",36);
        Ui.Put(header,cue,1);
        Ui.Put(header,Ui.IconButton("file","Open lyrics file",async()=>await ChangeLyricsAsync(),Ui.White,"#2FFFFFFF",36),2);
        Ui.Put(lyricPane,header);
        var track=Current;
        if(track is null)
        {
            var blank=Ui.Text("Play a song to see its lyrics.",33,Ui.White,true,true,wrap:true);
            Ui.Put(lyricPane,blank,row:1);
        }
        else if(_lyricTrack!=track.Id)
        {
            Ui.Put(lyricPane,Ui.Text("Opening lyrics…",25,Ui.White,true,true),row:1);
            if(_requestedLyricTrack!=track.Id)_=ReadLyricsAsync(track);
        }
        else if(_lyricLines.Count==0)
        {
            var no=Ui.VStack(12);no.VerticalAlignment=VerticalAlignment.Center;
            no.Children.Add(Ui.Text("No lyrics for this file.",35,Ui.White,true,true,wrap:true));
            no.Children.Add(Ui.Text("Put an .lrc next to the song, or choose a lyrics file.",14,"#F3E5DC",wrap:true));
            no.Children.Add(Ui.Pill("Open lyrics file","file",async()=>await ChangeLyricsAsync(),true));
            Ui.Put(lyricPane,no,row:1);
        }
        else
        {
            var synced=_hasTimedLyrics;
            var lines=Ui.VStack(17);
            lines.Margin=new Thickness(0,55,9,100);
            foreach(var line in _lyricLines.Take(1700))
            {
                var text=Ui.Text(line.Text,_layout>=3?48:_layout>=2?37:30,synced?"#D2FFFFFF":Ui.White,true,true,wrap:true);
                text.LineHeight=_layout>=3?54:42;
                _lyricLabels.Add(text);
                if(synced)
                {
                    var caption=Ui.Action("Jump to "+line.Text,text,()=>{_followLyrics=true;if(_audio.CanSeek)_audio.Seek(line.Time);},radius:12,padding:new Thickness(0,5,5,5));
                    caption.HorizontalAlignment=HorizontalAlignment.Stretch;caption.HorizontalContentAlignment=HorizontalAlignment.Left;
                    lines.Children.Add(caption);
                }
                else lines.Children.Add(text);
            }
            _lyricScroll=Ui.Scroll(lines);
            _lyricScroll.PointerWheelChanged+=(_,_)=>_followLyrics=false;
            _activeLyric=int.MinValue;
            Ui.Put(lyricPane,_lyricScroll,row:1);
        }
        Ui.Put(root,lyricPane,1);return root;
    }
    private void UpdateLyrics(TimeSpan now)
    {
        if(_screen!="lyrics"||_lyricScroll is null||_lyricLabels.Count==0||!_hasTimedLyrics)return;
        int index=LrcParser.FindIndex(_lyricLines,now);
        if(index==_activeLyric)return;
        if(_activeLyric>=0&&_activeLyric<_lyricLabels.Count)_lyricLabels[_activeLyric].Foreground=Ui.Brush("#C8FFFFFF");
        _activeLyric=index;
        if(index<0||index>=_lyricLabels.Count)return;
        var label=_lyricLabels[index];label.Foreground=Ui.Brush(Ui.White);
        if(_followLyrics && label.ActualHeight>0)
        {
            var bounds=label.TransformToVisual(_lyricScroll).TransformPoint(new Point(0,0));
            var y=bounds.Y+_lyricScroll.VerticalOffset-_lyricScroll.ActualHeight*.30;
            _lyricScroll.ChangeView(null,Math.Max(y,0),null,!Ui.Motion);
        }
    }

    private FrameworkElement QueuePage()
    {
        var root=Ui.Grid(Ui.Px(_layout>=3?407:_layout>=2?278:0),Ui.Star);
        root.Margin=new Thickness(_layout>=3?102:18,17,_layout>=3?100:18,1);
        root.ColumnSpacing=_layout>=3?72:_layout>=2?30:0;
        if(_layout>=2)
        {
            var art=StageCurrent(_layout>=3?407:278);art.VerticalAlignment=VerticalAlignment.Center;Ui.Put(root,art);
        }
        var content=Ui.Rows(Ui.Auto,Ui.Star);
        var head=Ui.Grid(Ui.Star,Ui.Auto);
        var label=Ui.VStack(5);
        label.Children.Add(Ui.Text("Up next",33,Ui.White,true,true));
        label.Children.Add(Ui.Text(_queue.Items.Count==1?"1 track in queue":$"{_queue.Items.Count} tracks in queue",13,"#F9E7DD"));
        Ui.Put(head,label);
        var tools=Ui.HStack(5);
        if(_queue.CanUndo)tools.Children.Add(Ui.IconButton("back","Undo removal",()=>{_queue.UndoRemove();SaveSoon();Rebuild();},Ui.White,size:35));
        tools.Children.Add(Ui.IconButton("shuffle","Shuffle",ToggleShuffle,_queue.Shuffle?"#9EF9AD":Ui.White,size:36));
        tools.Children.Add(Ui.IconButton("repeat","Repeat mode",CycleRepeat,_queue.Repeat==RepeatMode.Off?Ui.White:"#9EF9AD",size:36));
        Ui.Put(head,tools,1);
        head.Margin=new Thickness(0,0,0,12);Ui.Put(content,head);
        var list=Ui.VStack(2);
        if(_queue.Items.Count==0)
        {
            list.Children.Add(Ui.Text("Play a song or add one from your library.",15,"#FFF3E8",wrap:true));
            var button=Ui.Pill("Browse library","library",()=>Navigate("library"),true);button.Margin=new Thickness(0,15,0,0);
            list.Children.Add(button);
        }
        var total=_queue.Items.Count;
        foreach(var (e,i) in _queue.Items.Select((e,i)=>(e,i)).Skip(Math.Max(0,_queue.CurrentIndex)).Take(_limit))
        {
            _trackIndex.TryGetValue(e.TrackId,out var track);
            list.Children.Add(Ui.Line("#39FFFFFF"));
            list.Children.Add(QueueRow(e,i,track));
        }
        if(total>_limit+Math.Max(0,_queue.CurrentIndex))list.Children.Add(Ui.Pill("More tracks","down",()=>{_limit+=70;Rebuild();},true,true));
        Ui.Put(content,Ui.Scroll(list),row:1);
        var glass=new AcrylicBrush
        {
            TintColor=Ui.C("#2F282D"),TintOpacity=.66,TintLuminosityOpacity=.37,FallbackColor=Ui.C("#30262D")
        };
        ApplyGlassPalette(glass,Current?.ArtPath,"#24212C",.33);
        var layer=Ui.Card(glass,24,content,"#5EFFFFFF",new Thickness(_layout>=2?23:14,19,_layout>=2?22:14,18));
        Ui.Put(root,layer,1);return root;
    }

    private FrameworkElement QueueRow(QueueItem item,int position,Track? track)
    {
        var active=item.Id==_queue.Current?.Id;
        var row=Ui.Grid(Ui.Star,Ui.Auto);
        var display=Ui.Grid(Ui.Px(21),Ui.Auto,Ui.Star,Ui.Auto);display.ColumnSpacing=10;
        Ui.Put(display,active?Ui.Icon("wave","#9EF9AD",17):Ui.Text((position+1).ToString(),12,"#FAEFED"));
        Ui.Put(display,Ui.Artwork(track?.ArtPath,46,8),1);
        var notes=Ui.VStack(4);notes.VerticalAlignment=VerticalAlignment.Center;
        notes.Children.Add(Ui.Text(track?.Title??"Missing file",14.5,Ui.White,bold:true));
        notes.Children.Add(Ui.Text(track?.Artist??"Reconnect the original drive",12,"#EADCD8"));
        Ui.Put(display,notes,2);
        Ui.Put(display,Ui.Text(track is null?"":Clock(track.Duration),11.6,"#FFF3EA"),3);
        var b=Ui.Action("Play "+(track?.Title??"this queue item"),display,async()=>await PlayItemAsync(_queue.Select(item.Id)),
            active?"#2BFFFFFF":null,radius:10,padding:new Thickness(4));
        b.HorizontalAlignment=HorizontalAlignment.Stretch;b.HorizontalContentAlignment=HorizontalAlignment.Stretch;
        b.Height=62;Ui.Put(row,b);
        var grip=Ui.IconButton("grip","Reorder or remove",ink:Ui.White,size:37);
        grip.AllowDrop=true;grip.CanDrag=true;row.AllowDrop=true;
        grip.DragStarting+=(_,e)=>{_queueDrag=item.Id;e.Data.SetText("Spotless queue item");e.AllowedOperations=DataPackageOperation.Move;};
        grip.DropCompleted+=(_,_)=>_queueDrag=null;
        row.DragOver+=(_,e)=>{if(_queueDrag is not null){e.AcceptedOperation=DataPackageOperation.Move;e.Handled=true;}};
        row.Drop+=(_,e)=>
        {
            if(_queueDrag is not { } id)return;
            _queue.Move(id,position);_queueDrag=null;e.Handled=true;SaveSoon();Rebuild();
        };
        var menu=new MenuFlyout();
        void Entry(string label,Action action,bool enabled=true)
        {
            var option=new MenuFlyoutItem{Text=label,IsEnabled=enabled,FontFamily=Ui.BodyFont};
            option.Click+=(_,_)=>{action();SaveSoon();Rebuild();};menu.Items.Add(option);
        }
        Entry("Move earlier",()=>_queue.Move(item.Id,position-1),position>0);
        Entry("Move later",()=>_queue.Move(item.Id,position+1),position+1<_queue.Items.Count);
        Entry("Remove",()=>{_queue.Remove(item.Id);if(active){_audio.Stop();_loadedTrack=null;}});
        grip.Flyout=menu;Ui.Put(row,grip,1);return row;
    }

    private FrameworkElement CompactPlayer()
    {
        var track=Current;
        var grid=Ui.Grid(Ui.Auto,Ui.Star);grid.ColumnSpacing=14;
        double size=_smoke?142:108;
        Ui.Put(grid,Ui.Artwork(track?.ArtPath,size,15));
        var body=Ui.VStack(6);body.VerticalAlignment=VerticalAlignment.Center;
        body.Children.Add(Ui.Text(track?.Title??"Not playing",_smoke?26:20,Ui.White,true,true));
        body.Children.Add(Ui.Text(track?.Artist??"Local library",13,"#F2DFDB"));
        var play=Ui.HStack(5);
        play.Children.Add(Ui.IconButton("previous","Previous track",async()=>await AdvanceAsync(previous:true),Ui.White,size:36));
        _playButton=Ui.IconButton("play","Play",async()=>await ToggleAsync(),Ui.Ink,"#FAF6F1",size:40);play.Children.Add(_playButton);
        play.Children.Add(Ui.IconButton("next","Next track",async()=>await AdvanceAsync(),Ui.White,size:36));
        play.Children.Add(Ui.IconButton("queue","Queue",()=>{CloseMini();Navigate("queue");},Ui.White,size:36));
        body.Children.Add(play);
        Ui.Put(grid,body,1);
        var pop=Ui.Card(new AcrylicBrush{TintColor=Ui.C("#201E27"),TintOpacity=.59,FallbackColor=Ui.C("#36323B")},
            23,grid,"#5EFFFFFF",new Thickness(12));
        pop.MaxWidth=_smoke?535:490;pop.VerticalAlignment=VerticalAlignment.Center;pop.HorizontalAlignment=HorizontalAlignment.Stretch;
        pop.Margin=new Thickness(12,0,12,8);return pop;
    }
}
