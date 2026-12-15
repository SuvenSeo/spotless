using System.Net.WebSockets;
using System.Text;
using System.Text.Json;
using System.Threading.Channels;
using RoomDial.Protocol;
using static Fixture;

int checks=0;
void Check(bool pass,string label)
{
    if(!pass)throw new Exception("Failed: "+label);
    ++checks;
}
void Reject<T>(Action action,string label) where T:Exception
{
    try { action(); } catch(T){Check(true,label);return;}
    throw new Exception("Did not reject "+label);
}
async Task RejectAsync<T>(Func<Task> action,string label) where T:Exception
{
    try { await action().WaitAsync(TimeSpan.FromSeconds(5)); } catch(T){Check(true,label);return;}
    throw new Exception("Did not reject "+label);
}

Check(Item.Parse(SampleTrack)==SampleTrack,"playlist URI");
Check(Item.Parse("https://open.spotify.com/intl-en/playlist/"+Id+"?si=abc-def")==SampleList,"strip tracking");
Check(Item.Parse($"https://open.spotify.com/album/{Id}")=="spotify:album:"+Id,"album");
foreach(var link in new[]{null,"","spotify:episode:"+Id,"spotify:ad:"+Id,"spotify:track:"+Id+"1",
    $"https://open.spotify.com@elsewhere.org/track/{Id}",$"https://open.spotify.com.evil.org/track/{Id}",
    $"https://open.spotify.com/track/{Id}/../../x",$"https://spotify.link/track/{Id}","spotify:track:hi",
    $"https://open.spotify.com/track/{Id}\r\ninject",new string('x',30000)})
    Check(Item.Parse(link)==null,"unsupported link");
foreach(var asset in new[]{null,"http://i.scdn.co/image/"+Id,"https://i.scdn.co.evil.org/image/11111111111111111111111111111111",
    "https://example.org/"+Art,"file:///data","https://127.0.0.1/a",Art+"?key=unsafe",Art+"/.."})
    Check(!Item.SafeCover(asset),"cover destination");
Check(Item.SafeCover(Art),"cover");
var temp=Directory.CreateTempSubdirectory("dial-test-");
try
{
    var port=Path.Combine(temp.FullName,"ws.port");var addr=Path.Combine(temp.FullName,"ws.addr");
    File.WriteAllText(port,"22003\r\n");File.WriteAllText(addr,"127.0.0.1\n");
    Check(SoloistEndpoint.FromDirectory(temp.FullName)==22003,"runtime discovery");
    foreach(var host in new[]{"0.0.0.0","127.0.0.2","http://127.0.0.1","localhost","::1","127.0.0.1@bad","127.0.0.1\nremote"})
    {
        File.WriteAllText(addr,host);
        Reject<InvalidDataException>(()=>SoloistEndpoint.FromDirectory(temp.FullName),"non-loopback or malformed host");
    }
    File.WriteAllText(addr,"127.0.0.1");
    foreach(var input in new[]{"-1","0","22","65536"," 12345","1234/foo","  ","42\njunk",new string('9',129)})
    {
        File.WriteAllText(port,input);
        Reject<InvalidDataException>(()=>SoloistEndpoint.FromDirectory(temp.FullName),"port range and format");
    }
}
finally{temp.Delete(true);}

var model=new RoomDial.Protocol.State();
void Feed(string frame)=>model.Apply(Encoding.UTF8.GetBytes(frame));
Reject<InvalidDataException>(()=>Feed(State()),"state before auth");
Feed(Auth);
Feed(State());
Check(model.Value.Phase==Phase.Playing&&model.Value.Current?.Title=="Synthetic song"&&
    model.Value.Current?.Artist=="Synthetic artist"&&model.Value.Current?.Cover==Art&&
    model.Value.Current?.Ratings=="explicit"&&model.Value.Current?.ServiceUrl=="https://open.spotify.com/track/"+Id,"item parse");
Check(model.Value.Position(model.Value.Anchor+1500)==46500&&model.Value.Position(long.MaxValue)==210000,"position");
Check(model.Value.Position(long.MinValue)==45000,"clock jumped");
long epoch=model.Value.Generation;
Feed(Ack); Check(model.Value.Phase==Phase.Playing,"ack not a playback signal");
Feed(Queue); Check(model.Value.Upcoming==2,"queue event");
Feed(State("paused"));
Check(model.Value.Position(model.Value.Anchor+30000)==45000,"paused");
Reject<InvalidOperationException>(()=>model.MakeCommand(Control.Seek,epoch,position:5000),"stale gesture");
Reject<ArgumentOutOfRangeException>(()=>model.MakeCommand(Control.Seek,model.Value.Generation,position:210000),"seek past end");
Reject<ArgumentException>(()=>model.MakeCommand(Control.Queue,model.Value.Generation,SampleList),"queue only accepts tracks");
Feed(State(kind:"ad"));Check(model.Value.Actions==Control.None&&model.Value.Current==null,"ad sentinel blocks transport");
Feed(State(kind:"episode"));Check(model.Value.Actions==Control.None,"not a music track");
Feed(State(restricted:true));Check(model.Value.Actions==Control.None,"restricted track");
Feed(State(cover:"https://elsewhere.example/cover"));Check(model.Value.Current?.Cover==null,"ignore unknown cover destination");
Feed(Logout);Check(model.Value.Current==null&&model.Value.Upcoming==null&&model.Value.Actions==Control.None,"logout clears device state");
Feed(State());Check(model.Value.Phase==Phase.WaitingForPairing,"ignore stale frame after logout");
Feed(Auth);
for(int i=0;i<1000;++i)
{
    Feed(State(i%2==0?"playing":"paused"));
    var previous=model.Value.Generation;
    Feed("""{"type":"track_changed"}""");
    Check(model.Value.Phase==Phase.Reading&&model.Value.Current==null,"invalidate track immediately");
    Reject<InvalidOperationException>(()=>model.MakeCommand(Control.SkipNext,previous),"stale next");
}

using(var peer=new Fixture())
using(var session=new SoloistConnection())
{
    var events=Channel.CreateUnbounded<(Snapshot View,string? Note)>();
    session.Changed+=(view,note)=>events.Writer.TryWrite((view,note));
    async Task<(Snapshot View,string? Note)> Wait(Phase phase)
    {
        var item=await events.Reader.ReadAsync().AsTask().WaitAsync(TimeSpan.FromSeconds(3));
        Check(item.View.Phase==phase,$"expected {phase}; got {item.View.Phase}");
        return item;
    }
    var run=session.ConnectAsync(peer.Port);
    await peer.Accept();
    await peer.Send(Logout);await Wait(Phase.WaitingForPairing);
    await RejectAsync<InvalidOperationException>(()=>session.RequestAsync(Control.Play,session.Snapshot.Generation),"unpaired");
    await peer.Send(Auth);await Wait(Phase.Reading);await peer.Expect("get_state");
    await peer.Send(State(),fragment:true);var playing=(await Wait(Phase.Playing)).View;
    await session.RequestAsync(Control.Pause,playing.Generation);await peer.Expect("pause");
    await peer.Send(Ack);Check((await Wait(Phase.Playing)).Note!=null,"accepted is not paused");
    await peer.Send("""{"type":"playback_changed","status":"paused"}""");
    await Wait(Phase.Reading);await peer.Expect("get_state");
    await peer.Send(State("paused"));var paused=(await Wait(Phase.Paused)).View;
    await session.RequestAsync(Control.Play,paused.Generation,"https://open.spotify.com/playlist/"+Id+"?si=ABC");
    Check((await peer.Expect("play")).GetProperty("uri").GetString()==SampleList,"playlist handoff");
    await session.RequestAsync(Control.Queue,paused.Generation,SampleTrack);
    Check((await peer.Expect("add_to_queue")).GetProperty("uri").GetString()==SampleTrack,"queue valid");
    await session.RequestAsync(Control.Seek,paused.Generation,positionMs:30000);
    Check((await peer.Expect("seek")).GetProperty("position_ms").GetInt32()==30000,"seek");
    await session.RequestAsync(Control.SkipNext,paused.Generation);await peer.Expect("skip_next");
    await session.RequestAsync(Control.SkipPrev,paused.Generation);await peer.Expect("skip_prev");
    await peer.Send("""{"type":"error","message":"UNTRUSTED"}""");
    Check((await Wait(Phase.Paused)).Note is { } safe&&!safe.Contains("UNTRUSTED"),"suppress raw peer errors");
    await peer.Send(Inactive);var other=(await Wait(Phase.Inactive)).View;
    await RejectAsync<InvalidOperationException>(()=>session.RequestAsync(Control.Seek,other.Generation,positionMs:1000),"do not act on someone else's output");
    await session.RequestAsync(Control.Activate,other.Generation);await peer.Expect("activate");
    await peer.Send(Auth);await Wait(Phase.Reading);await peer.Expect("get_state");
    await peer.Send(State(id:OtherId));await Wait(Phase.Playing);
    await peer.Send(Logout);await Wait(Phase.WaitingForPairing);
    await peer.Close();await Wait(Phase.Disconnected);await run.WaitAsync(TimeSpan.FromSeconds(3));
    Check(session.Snapshot.Current==null,"peer close clears media");
}

using(var peer=new Fixture())
using(var second=new Fixture())
using(var session=new SoloistConnection())
{
    var run=session.ConnectAsync(peer.Port);
    await peer.Accept($"http://127.0.0.1:{second.Port}/");
    await RejectAsync<WebSocketException>(()=>run,"WebSocket redirect");
    Check(!second.Pending,"never follow redirects");
}
using(var peer=new Fixture())
using(var session=new SoloistConnection { Timeout=TimeSpan.FromMilliseconds(450) })
{
    var run=session.ConnectAsync(peer.Port);await peer.Accept();
    await RejectAsync<TimeoutException>(()=>run,"silent handshake");
    Check(session.Snapshot.Phase==Phase.Disconnected,"fresh state after timeout");
}
using(var peer=new Fixture())
using(var session=new SoloistConnection())
{
    var run=session.ConnectAsync(peer.Port);
    await peer.Accept();await peer.Send("binary",type:WebSocketMessageType.Binary);
    await RejectAsync<InvalidDataException>(()=>run,"binary frame");
}
using(var peer=new Fixture())
using(var session=new SoloistConnection())
{
    var run=session.ConnectAsync(peer.Port);await peer.Accept();
    await peer.Send(new string(' ',SoloistConnection.MaximumFrameSize+1));
    await RejectAsync<InvalidDataException>(()=>run,"oversize frame");
}
using(var peer=new Fixture())
using(var session=new SoloistConnection())
{
    var run=session.ConnectAsync(peer.Port);await peer.Accept();
    await peer.Send("{broken");
    await RejectAsync<JsonException>(()=>run,"malformed event");
}
using(var peer=new Fixture())
using(var session=new SoloistConnection())
using(var stop=new CancellationTokenSource())
{
    var run=session.ConnectAsync(peer.Port,stop.Token);await peer.Accept();stop.Cancel();await run.WaitAsync(TimeSpan.FromSeconds(3));
    Check(session.Snapshot.Phase==Phase.Disconnected,"cancel clears state");
}
Console.WriteLine($"PASS — {checks} protocol checks. Synthetic loopback only; no Spotify account, Soloist binary, audio stream or speaker test.");
