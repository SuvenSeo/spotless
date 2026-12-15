using System;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Microsoft.UI.Xaml.Controls;
using Spotless.Core;
using Spotless.Windows.SpotifyOfficial;
using Windows.System;

namespace Spotless.Windows;

// A separate, read-only metadata surface. Nothing here can change the local library,
// enqueue Spotify tracks, start audio, or request a password/Spotify session cookie.
public sealed partial class MainWindow
{
    private readonly SpotifyLibrarySession _spotifySession = new();
    private SpotifyPlaylistClient? _spotifyClient;
    private CancellationTokenSource? _spotifyOperation;
    private string _spotifyQuery = "";
    private int _spotifyLimit = 50;
    private bool _spotifyConnecting, _spotifyFixture, _spotifySignInTimedOut, _spotifyBeganOnWelcome;
    private bool _spotifyWelcomeFixture;
    private Microsoft.UI.Dispatching.DispatcherQueueTimer? _spotifyRetryTimer;
    private DateTimeOffset? _spotifyLastComplete;
    private SpotifyReadProblem _spotifyProblem;
    private DateTimeOffset? _spotifyRetryAfter;
    private TextBox? _spotifySearchBox;
    private StackPanel? _spotifyBody;
    private static string SpotifyAttributionFile => SpotifyPrivateBootstrap.ApprovedAttributionFile;

    // Product registration is intentionally absent from the preview. The display layer
    // does not accept a pasted client configuration or keys. Only an approved release
    // can construct a configured official client and include Spotify's approved mark.
    private SpotifyPlaylistClient SpotifyOfficialClient => _spotifyClient ??= SpotifyPrivateBootstrap.CreateLibraryClient();
    private bool CanConnectSpotify => SpotifyOfficialClient.IsConfigured &&
        (File.Exists(SpotifyAttributionFile) ||
            (_smoke && _spotifyWelcomeFixture &&
             Environment.GetCommandLineArgs().Contains("--verify-spotify-fixture", StringComparer.Ordinal)));

    private void OpenSpotifyLibrary()
    {
        _spotifyQuery="";
        _spotifyLimit=50;
        Navigate("spotify");
    }

    private void DisposeSpotifyLibrary()
    {
        ClearSpotifyConnectionState();
        _spotifyClient?.Dispose();
        _spotifyClient=null;
    }

    private FrameworkElement SpotifyLibraryPage()
    {
        _spotifySearchBox=null;
        var view=Ui.Rows(Ui.Auto,Ui.Auto,Ui.Star);
        var tabs=Ui.HStack(6);
        tabs.Children.Add(Ui.Action("Local library",Ui.Text("On this PC",13,Ui.Muted,bold:true),()=>Navigate("library"),
            radius:15,padding:new Thickness(12,5,12,5)));
        bool fakeDisplay=_spotifyFixture||_spotifyWelcomeFixture;
        var selected=Ui.Action("Spotify library",Ui.Text(fakeDisplay?"Sync preview":"Spotify",13,Ui.Ink,bold:true),
            ()=>Navigate("spotify"),"#E6EFE7",radius:15,padding:new Thickness(12,5,12,5));
        AutomationProperties.SetName(selected,fakeDisplay?"Sync preview library":"Spotify library, selected");
        tabs.Children.Add(selected);
        Ui.Put(view,tabs);
        var heading=Ui.Grid(Ui.Star,Ui.Auto);
        heading.Margin=new Thickness(0,9,0,15);
        var identity=Ui.VStack(6);
        identity.Children.Add(Ui.Text(fakeDisplay?"Playlist sync preview":"Spotify library",_layout>=2?40:30,title:true,bold:true,wrap:true));
        identity.Children.Add(Ui.Text(fakeDisplay?"Illustrative tracks. No Spotify account is signed in.":"Browse your playlists here. Open them in Spotify to listen.",
            13.4,Ui.Muted,wrap:true));
        Ui.Put(heading,identity);
        if(CanConnectSpotify&&!fakeDisplay&&File.Exists(SpotifyAttributionFile))
        {
            var brand=new Image{ Source=new BitmapImage(new Uri(SpotifyAttributionFile)), Width=88,
                MaxHeight=32, Stretch=Stretch.Uniform, VerticalAlignment=VerticalAlignment.Center };
            AutomationProperties.SetName(brand,"Spotify");
            Ui.Put(heading,brand,1);
        }
        Ui.Put(view,heading,row:1);
        _spotifyBody=Ui.VStack(10);
        Ui.Put(view,Ui.Scroll(_spotifyBody),row:2);
        RenderSpotifyLibraryBody();
        return view;
    }

    // Uses the existing display shell only. It intentionally never queries a provider
    // simply because the destination was opened or the window was resized.
    private void RenderSpotifyLibraryBody()
    {
        if(_closed||_screen!="spotify"||_spotifyBody is not { } body)return;
        body.Children.Clear();
        _spotifySearchBox=null;
        var session=_spotifySession.View;
        var snapshot=session.Snapshot;
        if(_spotifyConnecting)
        {
            var entry=Ui.VStack(11);
            entry.Children.Add(Ui.Text("Continue in your browser",27,title:true,bold:true,wrap:true));
            entry.Children.Add(Ui.Text("Sign in on Spotify’s website and approve only the playlist access shown there. Spotless never sees your password.",
                14,Ui.Muted,wrap:true));
            entry.Children.Add(new ProgressBar { IsIndeterminate=true, MaxWidth=350,HorizontalAlignment=HorizontalAlignment.Left });
            entry.Children.Add(Ui.Pill("Cancel sign-in","close",()=>_spotifyOperation?.Cancel()));
            body.Children.Add(Ui.Card(Ui.Brush("#EDF2ED"),19,entry,pad:new Thickness(19)));
            return;
        }
        if(snapshot is null&&_spotifyOperation is not null)
        {
            var syncing=Ui.VStack(11);
            syncing.Children.Add(Ui.Text("Syncing your playlists…",26,title:true,bold:true,wrap:true));
            syncing.Children.Add(Ui.Text("Waiting for Spotify to return your playlists.",13.5,Ui.Muted,wrap:true));
            syncing.Children.Add(new ProgressBar{IsIndeterminate=true});
            syncing.Children.Add(Ui.Pill("Cancel sync","close",()=>_spotifyOperation?.Cancel()));
            body.Children.Add(Ui.Card(Ui.Brush("#EDF2ED"),17,syncing,pad:new Thickness(14)));
            return;
        }
        if(snapshot is null)
        {
            var entry=Ui.VStack(11);
            bool enabled=CanConnectSpotify;
            var connectedButUnread=_spotifyFixture||enabled&&SpotifyOfficialClient.IsConnected;
            entry.Children.Add(Ui.Caption(connectedButUnread?"Sync unavailable":enabled?"Your account":"Connection unavailable",Ui.Muted));
            entry.Children.Add(Ui.Text(connectedButUnread?"Playlists couldn’t load":enabled?"Bring your playlists into view":"Spotify connection isn’t enabled",
                _layout>=2?35:26,title:true,bold:true,wrap:true));
            entry.Children.Add(Ui.Text(connectedButUnread?"Try syncing again. Your local library is unaffected.":enabled
                ? "Sign in on Spotify’s website to read your playlists. Open a playlist or track in Spotify to listen under the rules of your account."
                : "This build isn’t registered to connect to Spotify. Your local library still works, and you don’t need to sign in to use it.",
                14.5,Ui.Muted,wrap:true));
            if(_spotifySignInTimedOut)
                entry.Children.Add(Ui.Text("Sign-in didn’t finish. You can reopen Spotify in your browser and try again.",13,Ui.Muted,wrap:true));
            else if(_spotifyProblem!=SpotifyReadProblem.None)entry.Children.Add(SpotifyNotice(_spotifyProblem,_spotifyRetryAfter));
            var actions=Ui.HStack(8);
            var canRetry=_spotifyFixture || enabled&&SpotifyOfficialClient.IsConnected
                && _spotifyProblem is not (SpotifyReadProblem.Reconnect or SpotifyReadProblem.MissingScope or SpotifyReadProblem.Denied);
            var connect=canRetry
                ? Ui.Pill("Retry sync","history",async()=>await SyncSpotifyAsync(null))
                : Ui.Pill("Connect Spotify","artist",async()=>await ConnectOfficialSpotifyAsync());
            AutomationProperties.SetAutomationId(connect,canRetry?"SpotlessSpotifySync":"SpotlessSpotifyConnect");
            connect.IsEnabled=(canRetry||enabled)&&SpotifyRetryAllowed();
            if(!enabled&&!canRetry)ToolTipService.SetToolTip(connect,"An approved Spotify app registration is required.");
            actions.Children.Add(connect);
            if(_layout>0)actions.Children.Add(Ui.Action("Open local library",Ui.Text("On this PC",13,Ui.Ink,bold:true),()=>Navigate("library"),
                 "#FFFDFC",radius:22,padding:new Thickness(14,10,14,10)));
            entry.Children.Add(actions);
            body.Children.Add(Ui.Card(Ui.Gradient(("#EDF2ED",0),("#F4F6EE",.62),("#ECE8E2",1)),22,entry,pad:new Thickness(22,20,22,21)));
            return;
        }

        var account=Ui.Grid(Ui.Star,Ui.Auto);
        var accountText=Ui.VStack(4);
        accountText.Children.Add(Ui.Text(_spotifyFixture?"Sample library":"Spotify connected",15.5,Ui.Ink,bold:true));
        accountText.Children.Add(Ui.Text(_spotifyFixture?"Synthetic metadata • No playback":_spotifyLastComplete is { } time
            ? $"Read only • Last synced {time.ToLocalTime():t}" : "Read only • Play in Spotify",12,Ui.Muted,wrap:true));
        Ui.Put(account,accountText);
        AutomationProperties.SetAutomationId(account,"SpotlessSpotifyAccount");
        var accountActions=Ui.HStack(6);
        var refresh=Ui.IconButton("history","Sync now",async()=>await SyncSpotifyAsync(_key),Ui.Ink,"#F9FAF5",size:38);
        refresh.IsEnabled=!session.IsRefreshing&&_spotifyOperation is null&&SpotifyRetryAllowed();
        AutomationProperties.SetAutomationId(refresh,"SpotlessSpotifySync");
        accountActions.Children.Add(refresh);
        var disconnect=Ui.IconButton("close",_spotifyFixture?"Clear demo":"Disconnect Spotify",
            async()=>await DisconnectSpotifyAsync(),Ui.Ink,"#F9FAF5",size:38);
        AutomationProperties.SetAutomationId(disconnect,"SpotlessSpotifyDisconnect");
        accountActions.Children.Add(disconnect);
        Ui.Put(account,accountActions,1);
        body.Children.Add(Ui.Card(Ui.Brush("#EAF0EA"),16,account,pad:new Thickness(13,10,13,10)));
        if(_spotifyOperation is not null || session.IsRefreshing)
        {
            var wait=Ui.VStack(5);
            wait.Children.Add(Ui.Text(_key is null?"Syncing your playlists…":"Loading playlist tracks…",13.6,Ui.Muted));
            wait.Children.Add(new ProgressBar{IsIndeterminate=true});body.Children.Add(wait);
        }
        if(session.IsStale)
            body.Children.Add(Ui.Text("Showing the last sync for this account.",13,Ui.Muted,wrap:true));
        if(_spotifyProblem!=SpotifyReadProblem.None)body.Children.Add(SpotifyNotice(_spotifyProblem,_spotifyRetryAfter));
        if(snapshot.Problem!=SpotifyReadProblem.None&&snapshot.Problem!=_spotifyProblem)
            body.Children.Add(SpotifyNotice(snapshot.Problem,null));

        if(_key is { } playlistId)
        {
            var item=snapshot.Playlists.Items.FirstOrDefault(p=>p.Id==playlistId);
            if(item is not null){DrawSpotifyPlaylist(body,item);return;}
        }
        body.Children.Add(Heading(_spotifyFixture?"Sample playlists":"Your Spotify playlists"));
        _spotifySearchBox=new TextBox{Text=_spotifyQuery,PlaceholderText="Find a playlist",FontFamily=Ui.BodyFont,FontSize=14,
            CornerRadius=new CornerRadius(9),Padding=new Thickness(12,6,12,6)};
        AutomationProperties.SetName(_spotifySearchBox,"Filter Spotify playlists");
        body.Children.Add(_spotifySearchBox);
        var status=SpotifyCollectionStatus(snapshot.Playlists);
        if(status is not null)body.Children.Add(status);
        if(!_spotifyFixture&&CanConnectSpotify&&snapshot.Playlists.Problem==SpotifyReadProblem.MissingScope)
            body.Children.Add(Ui.Pill("Reconnect in browser","artist",async()=>await ConnectOfficialSpotifyAsync()));
        var rows=Ui.VStack(2);
        body.Children.Add(rows);
        BuildSpotifyRows(rows,snapshot);
        _spotifySearchBox.TextChanged+=(_,_)=>{_spotifyQuery=_spotifySearchBox?.Text??"";_spotifyLimit=50;BuildSpotifyRows(rows,snapshot);};
    }

    private void BuildSpotifyRows(StackPanel rows,SpotifyLibrarySnapshot snapshot)
    {
        rows.Children.Clear();
        var playlists=snapshot.Playlists.Items
            .Where(p=>string.IsNullOrWhiteSpace(_spotifyQuery)||
                p.Name.Contains(_spotifyQuery,StringComparison.CurrentCultureIgnoreCase)||
                (p.OwnerName?.Contains(_spotifyQuery,StringComparison.CurrentCultureIgnoreCase)??false))
            .OrderByDescending(p=>_spotifySession.View.PinnedPlaylistIds.Contains(p.Id))
            .ToArray();
        foreach(var playlist in playlists.Take(_spotifyLimit))
        {
            var tile=Ui.Grid(Ui.Px(45),Ui.Star,Ui.Auto);
            tile.ColumnSpacing=9;
            var glyph=Ui.Icon("queue","#346B48",21);
            glyph.HorizontalAlignment=HorizontalAlignment.Center;
            glyph.VerticalAlignment=VerticalAlignment.Center;
            var cover=Ui.Card(Ui.Brush("#DFEBE3"),8,glyph);cover.Width=40;cover.Height=40;
            Ui.Put(tile,cover);
            var titles=Ui.VStack(3);
            titles.VerticalAlignment=VerticalAlignment.Center;
            var name=Ui.Text(playlist.Name,14.4,Ui.Ink,bold:true,wrap:true);name.MaxLines=2;
            ToolTipService.SetToolTip(name,playlist.Name);
            titles.Children.Add(name);
            if(!string.IsNullOrWhiteSpace(playlist.OwnerName))
                titles.Children.Add(Ui.Text(playlist.OwnerName,11.9,Ui.Muted));
            Ui.Put(tile,titles,1);
            var extra=Ui.HStack(6);
            if(_spotifySession.View.PinnedPlaylistIds.Contains(playlist.Id))extra.Children.Add(Ui.Text("Pinned",11.5,Ui.Muted));
            if(_layout>0 && playlist.Tracks.Total is { } count)extra.Children.Add(Ui.Text(CountLabel(count,"item","items"),11.6,Ui.Muted));
            extra.Children.Add(Ui.Icon("forward",Ui.Muted,14));
            Ui.Put(tile,extra,2);
            var button=Ui.Action(playlist.Name,tile,async()=>{
                _spotifyLimit=50;Navigate("spotify",playlist.Id);
                if(playlist.Tracks.Status==SpotifyReadStatus.NotRequested)await SyncSpotifyAsync(playlist.Id);
            },radius:10,padding:new Thickness(4,6,9,6));
            button.HorizontalAlignment=HorizontalAlignment.Stretch;button.HorizontalContentAlignment=HorizontalAlignment.Stretch;
            AutomationProperties.SetAutomationId(button,"SpotlessSpotifyPlaylistRow");
            rows.Children.Add(button);
            rows.Children.Add(Ui.Line());
        }
        if(playlists.Length==0 && (snapshot.Playlists.IsVerifiedEmpty||!string.IsNullOrWhiteSpace(_spotifyQuery)))
            rows.Children.Add(Ui.Text(snapshot.Playlists.IsVerifiedEmpty?"No playlists in this Spotify account.":"No matches in the playlists shown.",
                13.5,Ui.Muted));
        if(playlists.Length>_spotifyLimit)
            rows.Children.Add(Ui.Action("Show more",Ui.Text("Show more",13,bold:true),()=>{
                _spotifyLimit+=50;BuildSpotifyRows(rows,snapshot);
            }));
    }

    private void DrawSpotifyPlaylist(StackPanel body,SpotifyPlaylist item)
    {
        body.Children.Add(Ui.Action("Back to Spotify playlists",Ui.Text("‹  Playlists",13,bold:true),()=>{
            _spotifyLimit=50;Navigate("spotify");
        },radius:12,padding:new Thickness(9,4,9,4)));
        var title=Ui.Text(item.Name,_layout>=2?37:25,Ui.Ink,title:true,bold:true,wrap:true);
        body.Children.Add(title);
        if(!string.IsNullOrWhiteSpace(item.OwnerName))body.Children.Add(Ui.Text(item.OwnerName,13,Ui.Muted,wrap:true));
        var actions=Ui.HStack(6);
        if(!_spotifyFixture && !_spotifyWelcomeFixture &&
            SpotifyHandoff.ForVerifiedLink(item.SpotifyLink, SpotifyHandoffKind.Playlist, item.Id) is { } handoff)
            actions.Children.Add(Ui.Pill("Open in Spotify","forward",async()=>await OpenSpotifyEntityAsync(handoff)));
        var pinned=_spotifySession.View.PinnedPlaylistIds.Contains(item.Id);
        actions.Children.Add(Ui.Action(pinned?"Unpin playlist":"Pin playlist",Ui.Text(pinned?"Unpin":"Pin",13,bold:true),()=>{
            _spotifySession.PinPlaylist(item.Id,!pinned);RenderSpotifyLibraryBody();
        },"#ECEAE7",radius:22,padding:new Thickness(13,9,13,9)));
        body.Children.Add(actions);
        if(item.Tracks.Status==SpotifyReadStatus.NotRequested&&_spotifyOperation is null)
            body.Children.Add(Ui.Pill("Load tracks","queue",async()=>await SyncSpotifyAsync(item.Id)));
        DrawSpotifyTrackList(body,item.Tracks);
    }

    private void DrawSpotifyTrackList(StackPanel body,SpotifyCollection<SpotifyTrackSlot> collection)
    {
        var warning=SpotifyCollectionStatus(collection);
        if(warning is not null)body.Children.Add(warning);
        if(collection.IsVerifiedEmpty)
            body.Children.Add(Ui.Text("No tracks in this list.",13.5,Ui.Muted));
        foreach(var item in collection.Items.Take(_spotifyLimit))
        {
            var row=Ui.Grid(Ui.Px(29),Ui.Star,Ui.Auto);
            row.ColumnSpacing=9;
            Ui.Put(row,Ui.Text((item.Position+1).ToString(),11.5,Ui.Muted));
            var notes=Ui.VStack(3);
            var text=Ui.Text(item.Title??"Track details unavailable",14,Ui.Ink,bold:true,wrap:true);
            text.MaxLines=2;ToolTipService.SetToolTip(text,text.Text);
            notes.Children.Add(text);
            var sub=item.Status switch
            {
                SpotifyItemStatus.Listed=>string.IsNullOrWhiteSpace(item.Artist)?"Spotify · Read only":item.Artist,
                SpotifyItemStatus.LocalFile=>"Local file in Spotify · not available here",
                SpotifyItemStatus.Restricted=>"Not available for this account",
                SpotifyItemStatus.Unsupported=>"Unsupported item type",
                _=>"Spotify didn’t return details for this item"
            };
            notes.Children.Add(Ui.Text(sub,12,Ui.Muted,wrap:true));
            Ui.Put(row,notes,1);
            if(item.Status==SpotifyItemStatus.Listed&&!_spotifyFixture&&!_spotifyWelcomeFixture &&
                SpotifyHandoff.ForVerifiedLink(item.SpotifyLink, SpotifyHandoffKind.Track, item.Id) is { } handoff)
                Ui.Put(row,Ui.IconButton("forward","Open "+(item.Title??"track")+" in Spotify",
                    async()=>await OpenSpotifyEntityAsync(handoff),Ui.Ink,size:35),2);
            AutomationProperties.SetAutomationId(row,"SpotlessSpotifyTrackRow");
            body.Children.Add(Ui.Card(Ui.Brush("#00FFFFFF"),9,row,pad:new Thickness(3,7,3,7)));
            body.Children.Add(Ui.Line());
        }
        if(collection.Items.Count>_spotifyLimit)
            body.Children.Add(Ui.Action("Show more",Ui.Text("Show more",13,bold:true),()=>{
                _spotifyLimit+=50;RenderSpotifyLibraryBody();
            }));
    }

    private static FrameworkElement? SpotifyCollectionStatus<T>(SpotifyCollection<T> collection)
    {
        if(collection.Status is SpotifyReadStatus.Complete or SpotifyReadStatus.NotRequested)return null;
        if(collection.Problem!=SpotifyReadProblem.None)return SpotifyNotice(collection.Problem,collection.RetryAfter,
            collection.IsStale?"Showing the last verified items for this account.":
            collection.Status==SpotifyReadStatus.Partial?"Showing the items Spotify returned so far.":"");
        var text=collection.Status switch
        {
            SpotifyReadStatus.Partial=>"This is a partial list. Some pages couldn’t be read; sync again to retry.",
            SpotifyReadStatus.Truncated=>"Only part of this list is shown in Spotless. Open it in Spotify for the full list.",
            _=>"Spotify didn’t let Spotless read this list."
        };
        return Ui.Card(Ui.Brush("#F1EBE5"),12,Ui.Text(text,13,Ui.Muted,wrap:true),pad:new Thickness(11));
    }

    private static string SpotifyNoticeText(SpotifyReadProblem problem, DateTimeOffset? retryAfter)
    {
        var seconds=retryAfter is { } date?Math.Ceiling((date-DateTimeOffset.UtcNow).TotalSeconds):0;
        return problem switch
        {
            SpotifyReadProblem.NotConfigured=>"Spotify sync is not enabled in this build.",
            SpotifyReadProblem.Denied=>"Spotify access was not approved. You can try again from your browser.",
            SpotifyReadProblem.Reconnect=>"Spotify’s authorization expired. Disconnect and connect again in your browser.",
            SpotifyReadProblem.MissingScope=>"This connection doesn’t allow Spotless to read these items.",
            SpotifyReadProblem.Restricted=>"Spotify didn’t grant this account access to these items.",
            SpotifyReadProblem.UnsupportedEditorial=>"Spotify doesn’t expose the contents of this editorial playlist to Spotless. Open the playlist in Spotify.",
            SpotifyReadProblem.Unavailable=>"Spotify didn’t return this list. It may be unavailable to your account.",
            SpotifyReadProblem.Busy=>seconds>0?$"Spotify asked us to pause. Try again after {retryAfter!.Value.ToLocalTime():t}.":"Spotify asked us to pause. Try syncing again in a moment.",
            SpotifyReadProblem.Quota=>"Spotify’s app access limit was reached. Try again later.",
            SpotifyReadProblem.InvalidResponse=>"Spotify returned an incomplete response. Try syncing again.",
            SpotifyReadProblem.Network=>"Spotless couldn’t reach Spotify. The items already shown haven’t been removed.",
            _=>"This Spotify sync could not be completed."
        };
    }

    private static FrameworkElement SpotifyNotice(SpotifyReadProblem problem,DateTimeOffset? retryAfter,string extra="")
    {
        string text=SpotifyNoticeText(problem,retryAfter);
        var card=Ui.Card(Ui.Brush("#F2ECE6"),
            12,Ui.Text(text+(extra.Length>0?" "+extra:""),13,Ui.Ink,wrap:true),pad:new Thickness(12,9,12,9));
        AutomationProperties.SetAutomationId(card,"SpotlessSpotifyStatus");
        return card;
    }

    private bool SpotifyRetryAllowed() => _spotifyRetryAfter is null || DateTimeOffset.UtcNow>=_spotifyRetryAfter.Value;
    private async Task OpenSpotifyEntityAsync(SpotifyHandoff target)
    {
        // Explicit user click, never streamed audio, autoplay, or programmatic Spotify controls.
        var result=await target.OpenAsync(
            async link=>await Launcher.QueryUriSupportAsync(link,LaunchQuerySupportType.Uri)==LaunchQuerySupportStatus.Available,
            async link=>await Launcher.LaunchUriAsync(link));
        if(result==SpotifyHandoffResult.Failed)
            Notice("Spotify link couldn’t open","Open Spotify directly and try again.",InfoBarSeverity.Warning);
    }

    private async Task ConnectOfficialSpotifyAsync(bool fromWelcome = false)
    {
        if(_closed||_closing||!CanConnectSpotify||_spotifyFixture||_spotifyOperation is not null||!SpotifyRetryAllowed())return;
        var client=SpotifyOfficialClient;
        // A new browser authorization owns its own source identity. No old account
        // remains visible while a different Spotify account may be chosen.
        _spotifySession.SignOut();
        client.Disconnect();
        _spotifyLastComplete=null;
        var work=BeginSpotifyOperation();
        _spotifyBeganOnWelcome=fromWelcome;
        _spotifyConnecting=true;
        RenderSpotifyLibraryBody();
        RenderWelcomeSpotifyStatus();
        try
        {
            await client.ConnectAsync(work.Token);
            if(!IsSpotifyOperation(work))return;
            if(client.AccountId is not { Length:>0 } id){_spotifyProblem=SpotifyReadProblem.InvalidResponse;return;}
            _spotifySession.Connect(id,client);
            _spotifyConnecting=false;
            if(fromWelcome&&_screen=="welcome")
            {
                FinishWelcome();
                OpenSpotifyLibrary();
            }
            RenderSpotifyLibraryBody();
            await _spotifySession.RefreshAsync(work.Token);
            if(IsSpotifyOperation(work))ReadSpotifyStatus(null);
        }
        catch(OperationCanceledException)
        {
            // The official loopback prompt has its own deadline, distinct from a
            // click on Cancel or window shutdown. Never let it reach the dispatcher.
            if(IsSpotifyOperation(work))_spotifySignInTimedOut=true;
        }
        catch(SpotifyLibraryException e)
        {
            if(IsSpotifyOperation(work)){_spotifyProblem=e.Problem;_spotifyRetryAfter=e.RetryAfter;}
        }
        catch(Exception e) when(e is IOException or System.Net.Http.HttpRequestException or TimeoutException)
        { if(IsSpotifyOperation(work))_spotifyProblem=SpotifyReadProblem.Network; }
        finally
        {
            if(ReferenceEquals(_spotifyOperation,work)&&
                (work.IsCancellationRequested||_spotifyProblem is SpotifyReadProblem.Denied or SpotifyReadProblem.Reconnect or SpotifyReadProblem.MissingScope))
            {_spotifySession.SignOut();client.Disconnect();}
            EndSpotifyOperation(work);
        }
    }
    private CancellationTokenSource BeginSpotifyOperation()
    {
        var next=CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
        _spotifyOperation?.Cancel();
        _spotifyOperation=next;
        _spotifyRetryTimer?.Stop();
        _spotifyProblem=SpotifyReadProblem.None;
        _spotifySignInTimedOut=false;
        _spotifyRetryAfter=null;
        return next;
    }
    private bool IsSpotifyOperation(CancellationTokenSource work) =>
        !_closed&&ReferenceEquals(_spotifyOperation,work)&&!work.IsCancellationRequested;

    private void EndSpotifyOperation(CancellationTokenSource work)
    {
        if(ReferenceEquals(_spotifyOperation,work))
        {
            _spotifyOperation=null;
            _spotifyConnecting=false;
            _spotifyBeganOnWelcome=false;
            if(!_closed){RenderSpotifyLibraryBody();RenderWelcomeSpotifyStatus();ScheduleSpotifyRetryAffordance();}
        }
        work.Dispose();
    }
    private void ReadSpotifyStatus(string? playlistId)
    {
        var state=_spotifySession.View;
        _spotifyProblem=state.Problem;_spotifyRetryAfter=state.RetryAfter;
        if(playlistId is not null&&state.Snapshot is { } current)
        {
            var loaded=current.Playlists.Items.FirstOrDefault(p=>p.Id==playlistId)?.Tracks;
            if(_spotifyRetryAfter is null)_spotifyRetryAfter=loaded?.RetryAfter;
        }
        if(playlistId is null&&state.Snapshot is { } read)
        {
            if(_spotifyRetryAfter is null)_spotifyRetryAfter=read.Playlists.RetryAfter;
            if(!state.IsStale&&_spotifyProblem==SpotifyReadProblem.None&&read.Playlists.Status==SpotifyReadStatus.Complete)
                _spotifyLastComplete=DateTimeOffset.Now;
        }
        if(!_spotifyFixture&&_spotifyProblem is (SpotifyReadProblem.Reconnect or SpotifyReadProblem.MissingScope))
            _spotifyClient?.Disconnect();
    }
    private void ScheduleSpotifyRetryAffordance()
    {
        if(_spotifyRetryAfter is not { } when||when<=DateTimeOffset.UtcNow||_closed)return;
        if(_spotifyRetryTimer is null)
        {
            _spotifyRetryTimer=DispatcherQueue.CreateTimer();
            _spotifyRetryTimer.IsRepeating=false;
            _spotifyRetryTimer.Tick+=(_,_)=>{
                if(SpotifyRetryAllowed()){RenderSpotifyLibraryBody();RenderWelcomeSpotifyStatus();}
                else ScheduleSpotifyRetryAffordance();
            };
        }
        _spotifyRetryTimer.Stop();
        _spotifyRetryTimer.Interval=TimeSpan.FromSeconds(Math.Clamp((when-DateTimeOffset.UtcNow).TotalSeconds+.4,.25,3600));
        _spotifyRetryTimer.Start();
    }
    private async Task SyncSpotifyAsync(string? playlistId)
    {
        if((!_spotifyFixture&&(!CanConnectSpotify||!SpotifyOfficialClient.IsConnected))||
            !SpotifyRetryAllowed()||_spotifyConnecting||_closed)return;
        var work=BeginSpotifyOperation();
        RenderSpotifyLibraryBody();
        try
        {
            if(playlistId is null)await _spotifySession.RefreshAsync(work.Token);
            else await _spotifySession.RefreshPlaylistAsync(playlistId,work.Token);
            if(IsSpotifyOperation(work))ReadSpotifyStatus(playlistId);
        }
        catch(OperationCanceledException) when(work.IsCancellationRequested){}
        catch(SpotifyLibraryException e)
        {if(IsSpotifyOperation(work)){_spotifyProblem=e.Problem;_spotifyRetryAfter=e.RetryAfter;}}
        catch(Exception e) when(e is IOException or System.Net.Http.HttpRequestException or TimeoutException)
        {if(IsSpotifyOperation(work))_spotifyProblem=SpotifyReadProblem.Network;}
        finally{EndSpotifyOperation(work);}
    }
    private async Task DisconnectSpotifyAsync()
    {
        if(Shell.XamlRoot is null)return;
        string title=_spotifyFixture?"Clear sync preview?":"Disconnect Spotify?";
        var dialog=new ContentDialog
        {
            Title=Ui.DialogText(title,title:true),FontFamily=Ui.BodyFont,
            Content=Ui.DialogText(_spotifyFixture?"This will clear the synthetic playlists from the preview.":"Spotless will clear this connection and its synced playlists. Your local library stays as it is."),
            XamlRoot=Shell.XamlRoot,PrimaryButtonText=_spotifyFixture?"Clear preview":"Disconnect",
            CloseButtonText="Cancel",DefaultButton=ContentDialogButton.Close
        };
        AutomationProperties.SetName(dialog,title);
        if(await dialog.ShowAsync()!=ContentDialogResult.Primary)return;
        ClearSpotifyConnectionState();
        if(_screen=="spotify"&&_key is not null)Navigate("spotify",remember:false);
        else RenderSpotifyLibraryBody();
    }
    private void ClearSpotifyConnectionState()
    {
        var previous=_spotifyOperation;
        _spotifyOperation=null;
        previous?.Cancel();
        _spotifyRetryTimer?.Stop();
        _spotifySession.SignOut();
        _spotifyClient?.Disconnect();
        _spotifyConnecting=false;
        _spotifyBeganOnWelcome=false;
        _spotifyLastComplete=null;
        _spotifyFixture=false;
        _spotifyQuery="";
        _spotifyLimit=50;
        _spotifyProblem=SpotifyReadProblem.None;
        _spotifySignInTimedOut=false;
        _spotifyRetryAfter=null;
        if(_screen=="spotify")_spotifyBody?.Children.Clear();
    }

    // The caller supplies a fake read-only source. Not callable by normal UI or build
    // flags alone; the installed CI test uses a separate isolated profile by design.
    private async Task<bool> LoadSpotifySmokeFixtureAsync(ISpotifyLibrarySource source,string accountId)
    {
        if(!_smoke||!Environment.GetCommandLineArgs().Contains("--verify-spotify-fixture",StringComparer.Ordinal))return false;
        ClearSpotifyConnectionState();
        _spotifyFixture=true;
        _spotifySession.Connect(accountId,source);
        if(_screen!="spotify")Navigate("spotify");else Rebuild();
        await SyncSpotifyAsync(null);
        return _spotifySession.View.Snapshot is not null;
    }
}
