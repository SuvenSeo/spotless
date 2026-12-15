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
using Windows.Foundation;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private StackPanel? _searchHost;

    private List<Track> TracksFor(IEnumerable<string> ids)
    {
        var result=new List<Track>();
        foreach(string id in ids)if(_trackIndex.TryGetValue(id,out var track))result.Add(track);
        return result;
    }
    private List<Track> Recent()
    {
        if(_state.Settings.TryGetValue("recent",out var value))
            return TracksFor(value.Split('\n',StringSplitOptions.RemoveEmptyEntries));
        return new();
    }
    private void MarkRecent(Track track)
    {
        // U+000A is not permitted in a Windows file name. Keep a bounded, deduplicated list.
        var rec=Recent();
        rec.RemoveAll(t=>t.Id.Equals(track.Id,StringComparison.OrdinalIgnoreCase));rec.Insert(0,track);
        _state.Settings["recent"]=string.Join("\n",rec.Take(100).Select(t=>t.Id));
    }

    private static string CountLabel(int count,string singular,string plural) => $"{count} {(count==1?singular:plural)}";

    private Grid Heading(string text,string? right=null,Action? go=null)
    {
        var h=Ui.Grid(Ui.Star,Ui.Auto);
        Ui.Put(h,Ui.Text(text,26,Ui.Ink,title:true,bold:true));
        if(right is not null)
        {
            if(go is null)
                Ui.Put(h,Ui.Text(right,12.5,Ui.Muted,bold:true),1);
            else
            {
                var more=Ui.HStack(4);more.Children.Add(Ui.Text(right,12.5,Ui.Muted,bold:true));more.Children.Add(Ui.Icon("forward",Ui.Muted,13));
                Ui.Put(h,Ui.Action(right,more,go,radius:9,padding:new Thickness(7,4,7,4)),1);
            }
        }
        return h;
    }
    private FrameworkElement Home()
    {
        if(_tracks.Count==0)return EmptyHome();
        var layout=Ui.Grid(Ui.Star,Ui.Px(_layout>=3?290:0));
        layout.ColumnSpacing=_layout>=3?26:0;
        var feed=Ui.VStack(15);
        feed.Children.Add(Spotlight());
        var artists=_artists.Take(_layout>=3?5:4).ToArray();
        if(artists.Length>0)
        {
            var section=Heading("Artists in rotation","See all",()=>Navigate("artist"));
            section.Margin=new Thickness(0,8,0,0);feed.Children.Add(section);
            var circles=Ui.Grid(Enumerable.Repeat(Ui.Star,artists.Length).ToArray());circles.ColumnSpacing=9;
            for(int i=0;i<artists.Length;i++)
            {
                var profile=artists[i];var body=Ui.VStack(9);
                body.HorizontalAlignment=HorizontalAlignment.Center;
                var size=_layout>=3?101:_layout>=2?89:65;
                body.Children.Add(Ui.Artwork(profile.ArtPath,size,size/2));
                var title=Ui.Text(profile.Name,13.5,bold:true,wrap:true);
                title.TextAlignment=TextAlignment.Center;
                title.MaxWidth=_layout>=2?135:size+9; title.MaxLines=2;
                body.Children.Add(title);
                var entry=Ui.Action(profile.Name,body,()=>Navigate("artist",profile.Name),radius:14,padding:new Thickness(4));
                AutomationProperties.SetAutomationId(entry,"SpotlessHomeArtist"+i);
                entry.HorizontalAlignment=HorizontalAlignment.Center;Ui.Put(circles,entry,i);
            }
            feed.Children.Add(circles);
        }
        var rec=Recent();
        var shown=rec.Count>0?(IReadOnlyList<Track>)rec:_tracks;
        feed.Children.Add(Heading(rec.Count>0?"Recently played":"From your library","See all",()=>Navigate(rec.Count>0?"playlist":"library",rec.Count>0?"recent":null)));
        foreach(var (track,index) in shown.Take(4).Select((t,i)=>(t,i))) feed.Children.Add(TrackRow(shown,index,Tint.Paper,TrackStyle.Normal));
        Ui.Put(layout,Ui.Scroll(feed));
        if(_layout>=3) Ui.Put(layout,NowSidebar(),1);
        return layout;
    }

    private FrameworkElement EmptyHome()
    {
        var body=Ui.VStack(22);
        var art=Ui.Grid(Ui.Star,Ui.Star);art.Height=365;
        var gradient=Ui.Gradient(new Point(0,0),new Point(1,.68),("#2D1821",0),("#73362B",.47),("#C78242",.83),("#BE9483",1));
        var welcome=Ui.Card(gradient,24,art);
        var copy=Ui.VStack(14);copy.VerticalAlignment=VerticalAlignment.Center;copy.Margin=new Thickness(26,7,0,12);
        copy.Children.Add(Ui.Caption("Spotless for Windows","#FDEDE1"));
        copy.Children.Add(Ui.Text("Make it yours.",_layout>=2?57:32,Ui.White,title:true,bold:true,wrap:true));
        var blurb=Ui.Text("Add the albums you own. A new home for your music, right on this PC.",15,"#FAF2EC",wrap:true);blurb.MaxWidth=440;
        copy.Children.Add(blurb);Ui.Put(art,copy);
        var actions=Ui.HStack(8);
        actions.Children.Add(Ui.Pill("Add a folder","folder",async()=>await PickFolderAsync(),true));
        if(_layout>0)actions.Children.Add(Ui.Pill("Add files","file",async()=>await PickFilesAsync(),true,true));
        copy.Children.Add(actions);
        var first=Directory.Exists(_demoPath)?Directory.EnumerateFiles(_demoPath,"cover.jpg",SearchOption.AllDirectories).Take(3).ToArray():Array.Empty<string>();
        var sampleArt=Ui.Grid();
        double imageSize=_layout>=2?212:124;
        for(int i=0;i<first.Length;i++)
        {
            var image=Ui.Artwork(first[i],imageSize,19);
            image.HorizontalAlignment=HorizontalAlignment.Center;image.VerticalAlignment=VerticalAlignment.Center;
            image.RenderTransformOrigin=new Point(.5,.5);
            image.RenderTransform=new CompositeTransform{Rotation=i==0?-13:i==1?11:0,TranslateX=i==0?-imageSize*.26:i==1?imageSize*.29:0,TranslateY=i==2?-16:20};
            sampleArt.Children.Add(image);
        }
        if(first.Length==0)
        {
            var disc=Ui.Icon("disc","#77FFFFFF",_layout>=2?195:110);disc.HorizontalAlignment=HorizontalAlignment.Center;disc.VerticalAlignment=VerticalAlignment.Center;
            sampleArt.Children.Add(disc);
        }
        Ui.Put(art,sampleArt,1);body.Children.Add(welcome);
        var lower=Ui.Grid(Ui.Star,Ui.Auto);lower.ColumnSpacing=12;
        var note=Ui.VStack(8);
        note.Children.Add(Ui.Text("Start with a few records",25,Ui.Ink,title:true,bold:true));
        note.Children.Add(Ui.Text("Try the original demo tracks, or drop audio files and folders here.",14,Ui.Muted,wrap:true));
        Ui.Put(lower,note);
        Ui.Put(lower,Ui.Pill("Try the demo","play",async()=>await LoadDemoAsync()),1);
        body.Children.Add(Ui.Card(Ui.Brush("#F0ECE8"),19,lower,pad:new Thickness(20)));
        return Ui.Scroll(body);
    }

    private FrameworkElement Spotlight()
    {
        var groups=_albums;
        var popular=groups.OrderByDescending(a=>a.Tracks.Count).FirstOrDefault();
        var track=Current??popular?.Tracks.FirstOrDefault()??_tracks[0];
        double artworkSize=_layout>=2?270:_layout==1?122:104;
        var hero=Ui.Grid(Ui.Star,Ui.Px(_layout>=2?290:_layout==1?164:141));hero.Height=_layout>=2?234:214;
        hero.Background=Ui.Gradient(new Point(0,.5),new Point(1,.5),("#3A1929",0),("#78312C",.55),("#D99545",1));
        ApplyPalette(hero,track.ArtPath,rose:true);
        var photo=Ui.Artwork(track.ArtPath,0,18,large:true);
        photo.Width=artworkSize;photo.Height=artworkSize;
        photo.Margin=new Thickness(0,22,_layout>=2?26:16,0);
        photo.HorizontalAlignment=HorizontalAlignment.Right;photo.VerticalAlignment=VerticalAlignment.Center;
        photo.RenderTransformOrigin=new Point(.5,.5);
        photo.RenderTransform=new RotateTransform { Angle=_layout>=2?-6:-9 };
        AutomationProperties.SetAutomationId(hero,"SpotlessSpotlightHero");
        AutomationProperties.SetAutomationId(photo,"SpotlessSpotlightArtwork");
        Ui.Put(hero,photo,1);
        var copy=Ui.VStack(8);copy.Margin=new Thickness(_layout>=2?32:17,22,0,18);
        copy.VerticalAlignment=VerticalAlignment.Center;
        copy.Children.Add(Ui.Caption("In your library","#FBF0EC"));
        var title=Ui.Text(track.Artist,_layout>=2?49:30,Ui.White,true,true,wrap:false);
        copy.Children.Add(title);
        copy.Children.Add(Ui.Text(track.Album,14.2,"#FFF7F5",false,false));
        var buttons=Ui.HStack(8);buttons.Margin=new Thickness(0,9,0,0);
        var album=groups.FirstOrDefault(a=>a.Tracks.Any(t=>t.Id==track.Id));
        buttons.Children.Add(Ui.Pill("Play","play",async()=>await PlayTracksAsync(album?.Tracks??new[]{track}),true));
        if(_layout>0)buttons.Children.Add(Ui.Pill("View album","",()=>Navigate("album",track.Id),true,true));
        copy.Children.Add(buttons);Ui.Put(hero,copy);
        return Ui.Card(Ui.Brush(Ui.Paper),23,hero);
    }

    private FrameworkElement NowSidebar()
    {
        var stack=Ui.VStack(10);
        var lead=Ui.Grid(Ui.Star,Ui.Auto);
        var title=Ui.HStack(8);title.Children.Add(Ui.Icon("wave",Ui.Ink,18));title.Children.Add(Ui.Text("Now Playing",20,title:true,bold:true));
        Ui.Put(lead,title);Ui.Put(lead,Ui.IconButton("expand","Open player",()=>Navigate("player"),size:34),1);
        stack.Children.Add(lead);
        var track=Current;
        var picture=Ui.Artwork(track?.ArtPath,248,16,large:true);
        var preview=Ui.Action("Open player",picture,()=>Navigate("player"),radius:16,padding:new Thickness(0));
        preview.HorizontalAlignment=HorizontalAlignment.Center;stack.Children.Add(preview);
        var meta=Ui.Grid(Ui.Star,Ui.Auto);var info=Ui.VStack(4);
        info.Children.Add(Ui.Text(track?.Title??"Ready to play",22,Ui.Ink,title:true,bold:true));
        info.Children.Add(Ui.Text(track?.Artist??"Pick something from your library",13,Ui.Muted)); Ui.Put(meta,info);
        if(track is not null)Ui.Put(meta,Ui.IconButton(_state.Favorites.Contains(track.Id)?"saved":"heart","Like track",()=>ToggleFavorite(track),size:36),1);
        stack.Children.Add(meta);stack.Children.Add(Ui.Line("#D6D9DE"));
        stack.Children.Add(Heading("Up next","Queue",()=>Navigate("queue")));
        var next = _queue.CurrentIndex>=0?TracksFor(_queue.Items.Skip(_queue.CurrentIndex+1).Select(x=>x.TrackId)):_tracks.Take(4).ToList();
        foreach(var (t,i) in next.Take(4).Select((t,i)=>(t,i)))stack.Children.Add(TrackRow(next,i,Tint.Paper,TrackStyle.Compact));
        if(next.Count==0)stack.Children.Add(Ui.Text("Add songs to the queue to keep listening.",13,Ui.Muted,wrap:true));
        return Ui.Card(Ui.Gradient(("#EFF0F2",0),("#E9EDF1",.6),("#EFEDEC",1)),23,Ui.Scroll(stack),pad:new Thickness(20,13,20,16));
    }

    private FrameworkElement Library()
    {
        var body=Ui.VStack(17);var head=Ui.Grid(Ui.Star,Ui.Auto);
        Ui.Put(head,Ui.Text(_showArtists?"Artists":"Albums",42,title:true,bold:true));
        Ui.Put(head,Ui.IconButton("folder","Add music folder",async()=>await PickFolderAsync(),size:42),1);body.Children.Add(head);
        var bar=Ui.HStack(7);
        foreach(var (name,artist) in new[]{("Albums",false),("Artists",true)})
            bar.Children.Add(Ui.Action(name,Ui.Text(name,13,bold:artist==_showArtists),()=>{_showArtists=artist;Rebuild();},
                artist==_showArtists?"#EFE9E7":null,radius:16,padding:new Thickness(13,5,13,5)));
#if SPOTLESS_MUSIC_SOURCES
        bar.Children.Add(Ui.Action("Music sources",Ui.Text("Sources",13,Ui.Muted),()=>Navigate("sources"),
            radius:16,padding:new Thickness(13,5,13,5)));
#else
        bar.Children.Add(Ui.Action("Open Spotify library",Ui.Text("Spotify library",13,Ui.Muted),OpenSpotifyLibrary,
            radius:16,padding:new Thickness(13,5,13,5)));
#endif
        body.Children.Add(bar);
        if(_tracks.Count==0)
        {
            body.Children.Add(Ui.Text("No music added yet",21,title:true,bold:true));
            body.Children.Add(Ui.Pill("Add a folder","folder",async()=>await PickFolderAsync()));
        }
        else if(_showArtists)
        {
            var artists=_artists.Take(_limit).Select(a=>(a.Name,CountLabel(a.Tracks.Count,"track","tracks"),a.ArtPath,(Action)(()=>Navigate("artist",a.Name))));
            body.Children.Add(Gallery(artists,round:true));
        }
        else
        {
            var albums=_albums.Take(_limit).Select(a=>(a.Title,a.Artist+(a.Year>0?$" · {a.Year}":""),a.ArtPath,(Action)(()=>Navigate("album",a.Tracks[0].Id))));
            body.Children.Add(Gallery(albums));
        }
        if(_tracks.Count>_limit)body.Children.Add(Ui.Action("Show more",Ui.Text("Show more",14,bold:true),()=>{_limit+=70;Rebuild();}));
        return Ui.Scroll(body);
    }

    private FrameworkElement Gallery(IEnumerable<(string Title,string Subtitle,string? Art,Action Open)> items,bool round=false)
    {
        var count=_layout>=3?5:_layout==2?4:_layout==1?3:2;
        var grid=Ui.Grid(Enumerable.Repeat(Ui.Star,count).ToArray());grid.RowSpacing=25;grid.ColumnSpacing=17;
        int i=0;
        foreach(var (title,sub,art,open) in items)
        {
            if(i%count==0)grid.RowDefinitions.Add(new RowDefinition{Height=Ui.Auto});
            var panel=Ui.VStack(6);
            var image=Ui.Artwork(art,0,round?120:13);
            image.MinHeight=86;image.SizeChanged+=(_,e)=>{if(e.NewSize.Width>0&&Math.Abs(image.Height-e.NewSize.Width)>.7 || double.IsNaN(image.Height)) image.Height=e.NewSize.Width;};
            panel.Children.Add(image);
            var t=Ui.Text(title,16,Ui.Ink,title:true,bold:true,wrap:true);t.MaxLines=2;panel.Children.Add(t);
            panel.Children.Add(Ui.Text(sub,12.3,Ui.Muted));
            var cell=Ui.Action(title,panel,open,radius:12,padding:new Thickness(2));
            cell.HorizontalAlignment=HorizontalAlignment.Stretch;cell.HorizontalContentAlignment=HorizontalAlignment.Stretch;cell.VerticalAlignment=VerticalAlignment.Top;
            Ui.SetTooltip(cell,title);Ui.Put(grid,cell,i%count,i/count);i++;
        }
        return grid;
    }

    private FrameworkElement AlbumPage()
    {
        var albums=_albums;
        var album=albums.FirstOrDefault(a=>a.Tracks.Any(t=>t.Id==_key))??albums.FirstOrDefault();
        if(album is null)return EmptyHome();
        var tracks=album.Tracks;
        var narrow=_layout<2;
        var panel=narrow?Ui.Rows(Ui.Auto,Ui.Auto):Ui.Grid(Ui.Px(_layout>=3?365:298),Ui.Star);
        panel.ColumnSpacing=28;panel.RowSpacing=16;
        var information=Ui.VStack(12);
        information.VerticalAlignment=VerticalAlignment.Center;
        information.Margin=new Thickness(16,narrow?23:38,16,narrow?22:30);
        var size=narrow?158:_layout>=3?302:231;
        var art=Ui.Artwork(album.ArtPath,size,17,album.Title+" cover",large:true);
        art.HorizontalAlignment=HorizontalAlignment.Center;information.Children.Add(art);
        var label=Ui.Caption(album.Year>0?$"Album   /   {album.Year}":"Album","#EEE0DC");
        label.TextAlignment=TextAlignment.Center;label.Margin=new Thickness(0,15,0,0);information.Children.Add(label);
        var title=Ui.Text(album.Title,_layout>=2?43:33,Ui.White,title:true,bold:true,wrap:true);title.TextAlignment=TextAlignment.Center;
        information.Children.Add(title);
        var by=Ui.Text(album.Artist,16,"#FFF6ED",wrap:true);by.TextAlignment=TextAlignment.Center;information.Children.Add(by);
        var buttons=Ui.HStack(8);buttons.HorizontalAlignment=HorizontalAlignment.Center;buttons.Margin=new Thickness(0,9,0,0);
        buttons.Children.Add(Ui.Pill("Play","play",async()=>await PlayTracksAsync(tracks),true));
        buttons.Children.Add(Ui.Pill("Shuffle","shuffle",async()=>{_queue.Shuffle=true;await PlayTracksAsync(tracks,Random.Shared.Next(tracks.Count));},true,true));
        information.Children.Add(buttons);
        var sleeve=Ui.Card(Ui.ArtGradient(Ui.C("#CE513A")),22,information);
        ApplyPalette(sleeve,album.ArtPath);
        Ui.Put(panel,sleeve);
        var list=Ui.VStack(5);
        list.Children.Add(Heading("Tracklist",CountLabel(tracks.Count,"track","tracks")));
        list.Children.Add(Ui.Line());
        foreach(var (t,i) in tracks.Take(_limit).Select((t,i)=>(t,i))) list.Children.Add(TrackRow(tracks,i,Tint.Paper,TrackStyle.Numbered));
        if(tracks.Count>_limit)list.Children.Add(Ui.Action("More tracks",Ui.Text("More tracks"),()=>{_limit+=70;Rebuild();}));
        if(narrow){Ui.Put(panel,list,row:1);return Ui.Scroll(panel);}
        Ui.Put(panel,Ui.Scroll(list),1);
        return panel;
    }

    private FrameworkElement ArtistPage()
    {
        var artists=_artists;
        var person=_key is null?null:artists.FirstOrDefault(a=>a.Name==_key);
        if(person is null)
        {
            var all=Ui.VStack(17);all.Children.Add(Heading("Artists"));
            all.Children.Add(Gallery(artists.Take(_limit).Select(a=>(a.Name,CountLabel(a.Tracks.Count,"track","tracks"),a.ArtPath,(Action)(()=>Navigate("artist",a.Name)))),round:true));
            return Ui.Scroll(all);
        }
        return CollectionHero(person.Name,"Artist",person.Tracks,person.ArtPath);
    }

    private FrameworkElement PlaylistPage()
    {
        if(_key=="liked")return CollectionHero("Liked Songs","Collection",_tracks.Where(t=>_state.Favorites.Contains(t.Id)).ToList(),null);
        if(_key=="recent")return CollectionHero("Recently played","History",Recent(),Recent().FirstOrDefault()?.ArtPath);
        var pl=_state.Playlists.FirstOrDefault(p=>p.Id.ToString("D")==_key)??_state.Playlists.FirstOrDefault();
        if(pl is null)
        {
            var none=Ui.VStack(15);none.Children.Add(Heading("Playlists"));
            none.Children.Add(Ui.Text("Find your own rotation",35,title:true,bold:true));
            none.Children.Add(Ui.Text("Create a playlist and add songs from the track menu.",14,Ui.Muted,wrap:true));
            none.Children.Add(Ui.Pill("New playlist","add",async()=>await NewPlaylistAsync()));
            return Ui.Scroll(none);
        }
        var tracks=TracksFor(pl.TrackIds);
        return CollectionHero(pl.Name,"Playlist",tracks,tracks.FirstOrDefault()?.ArtPath,pl);
    }

    private FrameworkElement CollectionHero(string title,string label,IReadOnlyList<Track> tracks,string? art,Playlist? playlist=null)
    {
        var body=Ui.VStack(14);
        var artWidth=_layout>=3?378:_layout==2?258:108;
        var hero=Ui.Grid(Ui.Star,Ui.Px(artWidth));hero.Height=_layout>=2?226:224;
        hero.Background=Ui.Gradient(new Point(.1,.95),new Point(1,.03),("#151120",0),("#241F51",.38),("#5547B3",.67),("#EC48B8",1));
        var artwork=Ui.Grid();
        for(int i=0;i<Math.Min(3,tracks.Count);i++)
        {
            var cover=Ui.Artwork(tracks[i].ArtPath,_layout>=3?(i==2?165:140):_layout==2?(i==2?147:125):74,12);
            var spread=_layout>=3?60:_layout==2?44:21;
            cover.RenderTransformOrigin=new Point(.5,.5);cover.RenderTransform=new CompositeTransform{TranslateX=i==0?-spread:i==1?spread:0,TranslateY=i<2?15:0,Rotation=i==0?-13:i==1?12:0};
            cover.HorizontalAlignment=HorizontalAlignment.Center;cover.VerticalAlignment=VerticalAlignment.Center;artwork.Children.Add(cover);
        }
        if(tracks.Count==0)
        {
            var symbol=Ui.Icon(label=="Collection"?"heart":"disc","#ACFFFFFF",_layout>=2?100:66);
            symbol.HorizontalAlignment=HorizontalAlignment.Center;symbol.VerticalAlignment=VerticalAlignment.Center;artwork.Children.Add(symbol);
        }
        Ui.Put(hero,artwork,1);
        var content=Ui.Rows(Ui.Auto,Ui.Star,Ui.Auto);
        content.Margin=new Thickness(_layout>=2?30:12,16,0,16);
        content.RowSpacing=5;
        Ui.Put(content,Ui.Caption(label,"#E7DBF4"));
        double labelSize=_layout>=3?47:_layout==2?40:28;
        var name=Ui.Text(title,labelSize,Ui.White,title:true,bold:true,wrap:true);
        name.MaxLines=2;name.LineHeight=labelSize*1.13;
        ToolTipService.SetToolTip(name,title);
        Ui.Put(content,name,row:1);
        var footer=Ui.VStack(8);
        footer.Children.Add(Ui.Text(CountLabel(tracks.Count,"track","tracks"),13,"#F1E5F6"));
        if(tracks.Count>0)
        {
            var buttons=Ui.HStack(6);
            var primary=Ui.Pill("Play","play",async()=>await PlayTracksAsync(tracks),true);
            AutomationProperties.SetAutomationId(primary,"SpotlessCollectionPlay");
            buttons.Children.Add(primary);
            if(_layout>0)buttons.Children.Add(Ui.Pill("Shuffle","shuffle",async()=>{_queue.Shuffle=true;await PlayTracksAsync(tracks,Random.Shared.Next(tracks.Count));},true,true));
            footer.Children.Add(buttons);
        }
        Ui.Put(content,footer,row:2);
        Ui.Put(hero,content);
        var heroFrame=Ui.Card(Ui.Brush(Ui.Paper),22,hero);
        AutomationProperties.SetAutomationId(heroFrame,"SpotlessCollectionHero");
        body.Children.Add(heroFrame);
        body.Children.Add(Heading("Tracks"));
        for(var i=0;i<Math.Min(_limit,tracks.Count);i++)body.Children.Add(TrackRow(tracks,i,Tint.Paper,TrackStyle.Wide,playlist));
        if(tracks.Count>_limit)body.Children.Add(Ui.Action("More tracks",Ui.Text("More tracks"),()=>{_limit+=70;Rebuild();}));
        if(tracks.Count==0)body.Children.Add(Ui.Text(label=="Collection"?"Use the heart on any song to save it here.":"Add tracks from your library using the track menu.",14,Ui.Muted,wrap:true));
        return Ui.Scroll(body);
    }

    private enum Tint { Paper, Glass }
    private enum TrackStyle { Normal, Numbered, Wide, Compact }
    private FrameworkElement TrackRow(IReadOnlyList<Track> tracks,int index,Tint tint,TrackStyle style,Playlist? within=null)
    {
        var track=tracks[index];var current=Current?.Id==track.Id;
        bool glass=tint==Tint.Glass,small=style==TrackStyle.Compact;
        string ink=glass?Ui.White:current?"#593A71":Ui.Ink, sub=glass?"#E5DBDD":Ui.Muted;
        var t=Ui.Grid(Ui.Px(style==TrackStyle.Numbered?34:small?38:44),Ui.Star,Ui.Auto);
        t.ColumnSpacing=small?8:12;
        var row=t;
        if(style==TrackStyle.Numbered)
            Ui.Put(row,current?Ui.Icon("wave",ink,18):Ui.Text((index+1).ToString(),12,sub));
        else Ui.Put(row,Ui.Artwork(track.ArtPath,small?36:41,small?7:9));
        var meta=Ui.VStack(2);meta.VerticalAlignment=VerticalAlignment.Center;
        meta.Children.Add(Ui.Text(track.Title,small?12.6:14.1,ink,bold:true));
        if(!small&&style!=TrackStyle.Numbered || small)meta.Children.Add(Ui.Text(track.Artist,small?11:12.3,sub));
        Ui.Put(row,meta,1);
        var controls=Ui.HStack(small?3:10);
        if(!small&&_layout>=3&&style==TrackStyle.Wide)
        {
            var album=Ui.Text(track.Album,12.5,sub);album.Width=165;controls.Children.Add(album);
        }
        controls.Children.Add(Ui.Text(Clock(track.Duration),11.8,sub));
        if(!small)controls.Children.Add(TrackMenu(track,within,ink));
        Ui.Put(row,controls,2);
        var open=Ui.Action($"Play {track.Title}",row,async()=>await PlayTracksAsync(tracks,index),current?(glass?"#30FFFFFF":"#ECE5F2"):null,
            radius:10,padding:new Thickness(7,small?1:5,4,small?1:5));
        open.HorizontalAlignment=HorizontalAlignment.Stretch;open.HorizontalContentAlignment=HorizontalAlignment.Stretch;
        open.Height=small?43:style==TrackStyle.Numbered?45:54;
        // Nested flyouts are siblings of the play surface so keyboard activation never starts a track.
        if(!small&&controls.Children.LastOrDefault() is Button menu)
        {
            controls.Children.Remove(menu);
            var items=Ui.Grid(Ui.Star,Ui.Px(39));
            Ui.Put(items,open);Ui.Put(items,menu,1);return items;
        }
        return open;
    }
    private Button TrackMenu(Track track,Playlist? within,string ink)
    {
        var button=Ui.IconButton("dots","Track options",ink:ink,size:35);
        var fly=new MenuFlyout();
        fly.Opening+=(_,_)=>{
            fly.Items.Clear();
            void Item(string text,Action run)
            {
                var item=new MenuFlyoutItem{Text=text,FontFamily=Ui.BodyFont};item.Click+=(_,_)=>run();fly.Items.Add(item);
            }
            Item(_state.Favorites.Contains(track.Id)?"Remove from Liked Songs":"Add to Liked Songs",()=>ToggleFavorite(track));
            Item("Play next",()=>AddToQueue(track,true));Item("Add to queue",()=>AddToQueue(track,false));
            var add=new MenuFlyoutSubItem{Text="Add to playlist",FontFamily=Ui.BodyFont};
            foreach(var p in _state.Playlists)
            {
                var dest=p;var item=new MenuFlyoutItem{Text=dest.Name,FontFamily=Ui.BodyFont};item.Click+=(_,_)=>{dest.TrackIds.Add(track.Id);SaveSoon();Notice("Added to "+dest.Name,track.Title);};add.Items.Add(item);
            }
            var create=new MenuFlyoutItem{Text="New playlist…",FontFamily=Ui.BodyFont};create.Click+=async(_,_)=>await NewPlaylistAsync(track);add.Items.Add(create);
            fly.Items.Add(add);
            if(within is not null)Item("Remove from this playlist",()=>{within.TrackIds.Remove(track.Id);SaveSoon();Rebuild();});
            Item("View album",()=>Navigate("album",track.Id));
            Item("View artist",()=>Navigate("artist",track.Artist));
        };
        button.Flyout=fly;return button;
    }

    private async Task NewPlaylistAsync(Track? first=null)
    {
        if(Shell.XamlRoot is null)return;
        const string title="New playlist";
        var input=new TextBox { Header="Name",PlaceholderText=title,MaxLength=90,FontFamily=Ui.BodyFont };
        var d=new ContentDialog{XamlRoot=Shell.XamlRoot,Title=Ui.DialogText(title,title:true),Content=input,FontFamily=Ui.BodyFont,
            PrimaryButtonText="Create",CloseButtonText="Cancel",DefaultButton=ContentDialogButton.Primary};
        AutomationProperties.SetName(d,title);
        if(await d.ShowAsync()!=ContentDialogResult.Primary)return;
        var name=input.Text.Trim();if(name.Length==0)return;
        var pl=new Playlist{Id=Guid.NewGuid(),Name=name};
        if(first is not null)pl.TrackIds.Add(first.Id);
        _state.Playlists.Add(pl);SaveSoon();Navigate("playlist",pl.Id.ToString("D"));
    }

    private FrameworkElement Search()
    {
        var stack=Ui.VStack(13);stack.Children.Add(Heading("Search"));
        _searchBox=new TextBox{PlaceholderText="Search songs, albums or artists",Text=_query,
            FontFamily=Ui.BodyFont,FontSize=15,CornerRadius=new CornerRadius(12),Padding=new Thickness(14,8,14,8)};
        AutomationProperties.SetName(_searchBox,"Search your music");
        _searchBox.TextChanged+=(_,_)=>{_query=_searchBox?.Text??"";_searchTimer.Stop();_searchTimer.Start();};
        stack.Children.Add(_searchBox);
        _searchHost=Ui.VStack(4);stack.Children.Add(_searchHost);
        RefreshSearchOnly();return Ui.Scroll(stack);
    }
    private void RefreshSearchOnly()
    {
        if(_searchHost is not { } host)return;
        host.Children.Clear();
        if(string.IsNullOrWhiteSpace(_query)){host.Children.Add(Ui.Text("Search your local library.",14,Ui.Muted));return;}
        var tracks=LibraryIndex.Search(_tracks,_query).Take(100).ToArray();
        if(tracks.Length==0){host.Children.Add(Ui.Text("No matches in your local library.",14,Ui.Muted));return;}
        host.Children.Add(Ui.Caption(CountLabel(tracks.Length,"result","results")));
        for(int i=0;i<tracks.Length;i++)host.Children.Add(TrackRow(tracks,i,Tint.Paper,TrackStyle.Normal));
    }

    private FrameworkElement Settings()
    {
        var panel=Ui.VStack(14);
        panel.Children.Add(Heading("Settings & library"));
        panel.Children.Add(Ui.Text("Get started",23,title:true,bold:true));
        var setup=Ui.HStack(8);
#if SPOTLESS_MUSIC_SOURCES
        panel.Children.Add(Ui.Text("Open your music sources or revisit the Welcome screen.",14,Ui.Muted,wrap:true));
        setup.Children.Add(Ui.Pill("Music sources","disc",()=>Navigate("sources")));
#else
        panel.Children.Add(Ui.Text("Connect Spotify or revisit the Welcome screen without resetting your library.",14,Ui.Muted,wrap:true));
        setup.Children.Add(Ui.Pill("Spotify library","artist",OpenSpotifyLibrary));
#endif
        var welcome=Ui.Pill("Open Welcome","forward",OpenWelcome);
        AutomationProperties.SetAutomationId(welcome,"SpotlessSettingsOpenWelcome");
        setup.Children.Add(welcome);
        panel.Children.Add(setup);
        panel.Children.Add(Ui.Line());
        panel.Children.Add(Ui.Text("Manage music",23,title:true,bold:true));
        panel.Children.Add(Ui.Text($"Spotless plays files from this PC. {_tracks.Count} track{(_tracks.Count==1?"":"s")} currently indexed.",14,Ui.Muted,wrap:true));
        var options=Ui.HStack(8);options.Children.Add(Ui.Pill("Add folder","folder",async()=>await PickFolderAsync()));
        options.Children.Add(Ui.Pill("Add files","file",async()=>await PickFilesAsync()));
        if(_layout>0)options.Children.Add(Ui.Pill("Rescan","history",async()=>await RefreshLibraryAsync()));
        panel.Children.Add(options);
        if(_state.Folders.Count>0)panel.Children.Add(Ui.Caption("Music folders"));
        foreach(var folder in _state.Folders.ToArray())
        {
            var row=Ui.Grid(Ui.Star,Ui.Auto);
            Ui.Put(row,Ui.Text(folder,13,Ui.Ink,wrap:true));
            Ui.Put(row,Ui.IconButton("minus","Stop watching this folder",async()=>{_state.Folders.Remove(folder);SaveSoon();await RefreshLibraryAsync();}),1);
            panel.Children.Add(Ui.Card(Ui.Brush("#F0ECE8"),12,row,pad:new Thickness(11,3,3,3)));
        }
        var demo=_state.Settings.GetValueOrDefault("demo")=="on";
        panel.Children.Add(Ui.Pill(demo?"Remove demo library":"Add demo library",demo?"minus":"add",async()=>{
            if(!demo)await LoadDemoAsync();else{_state.Settings.Remove("demo");SaveSoon();await RefreshLibraryAsync();}}));
        panel.Children.Add(Ui.Line());panel.Children.Add(Ui.Text("Keyboard shortcuts",23,title:true,bold:true));
        panel.Children.Add(Ui.Text("Ctrl+K Search · Ctrl+O Add files · Ctrl+P Play / pause",13,Ui.Muted,wrap:true));
        panel.Children.Add(Ui.Text("Ctrl+← / → Previous / next · Alt+← / → Back / forward · F11 Full screen",13,Ui.Muted,wrap:true));
        panel.Children.Add(Ui.Line());panel.Children.Add(Ui.Text("About Spotless",23,title:true,bold:true));
        panel.Children.Add(Ui.Text("Spotless for Windows · Local library player",14,Ui.Muted,wrap:true));
        return Ui.Scroll(panel);
    }
}
