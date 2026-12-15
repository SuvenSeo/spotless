using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Net.WebSockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;

// Synthetic, zero-account loopback peer. Never compiled into the application or adapter.
internal sealed class Fixture : IDisposable
{
    private readonly TcpListener _server=new(IPAddress.Loopback,0);
    private TcpClient? _peer;
    private WebSocket? _web;
    private readonly CancellationTokenSource _limit=new(TimeSpan.FromSeconds(30));
    public const string Id="0123456789ABCDEFGHIJKL";
    public const string OtherId="0123456789ABCDEFGHIJKM";
    public const string SampleTrack="spotify:track:"+Id;
    public const string SampleList="spotify:playlist:"+Id;
    public const string Art="https://i.scdn.co/image/1111111111111111111111111111111111111111111111111111111111111111";
    public const string Auth="""{"type":"auth_state","logged_in":true,"is_active":true,"device_name":"Fixture speaker"}""";
    public const string Logout="""{"type":"auth_state","logged_in":false,"is_active":false,"device_name":"Fixture speaker"}""";
    public const string Inactive="""{"type":"device_changed","is_active":false,"device_name":"Fixture speaker"}""";
    public const string Queue="""{"type":"queue_changed","upcoming":[{"uid":"first"},{"uid":"second"}]}""";
    public const string Ack="""{"type":"command_result","command":"pause"}""";

    public static string State(string status="playing", string kind="track", string id=Id,
        string name="Synthetic song",bool restricted=false, bool active=true, string cover=Art)
    {
        var available = new Dictionary<string,object>();
        if(!restricted)
            foreach(var key in new[]{status=="playing"?"pause":"play","seek","skip_next","skip_prev","add_to_queue"})
                available[key]=new {};
        return JsonSerializer.Serialize(new {
            type="playback_state",status,is_active=active, available_actions=available,
            position=new {position_ms=45000,timestamp_ms=DateTimeOffset.UtcNow.ToUnixTimeMilliseconds(),
                speed=status=="playing"?1:0},
            item=new {uri=$"spotify:{kind}:{id}",entity_type=kind,decorations=new {
                identity=new {name}, creators=new [] { new {entity=new {decorations=new {identity=new {name="Synthetic artist"}}}}},
                visual_identity=new {cover=new []{new {url=cover,size="large"}}},
                playback=new {duration_ms=210000,content_ratings=new []{"explicit"}}
            }}
        });
    }
    public Fixture() => _server.Start();
    public ushort Port => (ushort)((IPEndPoint)_server.LocalEndpoint).Port;
    public async Task Accept(string? redirect=null)
    {
        _peer=await _server.AcceptTcpClientAsync(_limit.Token);
        var stream=_peer.GetStream();
        using var req=new StreamReader(stream,Encoding.ASCII,false,1024,true);
        var request=await req.ReadLineAsync(_limit.Token);
        if(request!="GET / HTTP/1.1") throw new Exception("Unexpected handshake.");
        string? key=null;
        while(await req.ReadLineAsync(_limit.Token) is {Length:>0} line)
        {
            if(line.StartsWith("Cookie:",StringComparison.OrdinalIgnoreCase)
                ||line.Contains("Authorization:",StringComparison.OrdinalIgnoreCase))
                throw new Exception("Unexpected credentials.");
            if(line.StartsWith("Sec-WebSocket-Key:",StringComparison.OrdinalIgnoreCase))key=line.Split(':')[1].Trim();
        }
        if(redirect!=null)
        {
            await stream.WriteAsync(Encoding.ASCII.GetBytes($"HTTP/1.1 302 Found\r\nLocation: {redirect}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"),_limit.Token);
            return;
        }
        if(key==null)throw new Exception("Missing WebSocket key.");
        // RFC 6455 handshake, not a password hash.
        string hash=Convert.ToBase64String(SHA1.HashData(Encoding.ASCII.GetBytes(key+"258EAFA5-E914-47DA-95CA-C5AB0DC85B11")));
        string response=$"HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: {hash}\r\n\r\n";
        await stream.WriteAsync(Encoding.ASCII.GetBytes(response),_limit.Token);
        _web=WebSocket.CreateFromStream(stream,true,null,TimeSpan.FromSeconds(5));
    }
    public bool Pending => _server.Pending();
    public async Task Send(string frame,bool fragment=false,WebSocketMessageType type=WebSocketMessageType.Text)
    {
        var bytes=Encoding.UTF8.GetBytes(frame);
        if(fragment)await _web!.SendAsync(bytes.AsMemory(0,5),type,false,_limit.Token);
        await _web!.SendAsync(bytes.AsMemory(fragment?5:0),type,true,_limit.Token);
    }
    public async Task<JsonElement> Expect(string name)
    {
        var buffer=new byte[2048];
        int n=0;
        while(true)
        {
            var part=await _web!.ReceiveAsync(buffer.AsMemory(n),_limit.Token);
            if(part.MessageType!=WebSocketMessageType.Text)throw new Exception("Not a JSON command.");
            n+=part.Count;
            if(part.EndOfMessage)break;
        }
        var root=JsonSerializer.Deserialize<JsonElement>(buffer.AsSpan(0,n));
        if (root.GetProperty("command").GetString()!=name||root.GetProperty("type").GetString()!="command")
            throw new Exception($"Expected {name}.");
        return root;
    }
    public Task Close()=>_web!.CloseOutputAsync(WebSocketCloseStatus.NormalClosure,"Done",_limit.Token);
    public void Dispose(){_web?.Dispose();_peer?.Dispose();_server.Stop();_limit.Dispose();}
}
