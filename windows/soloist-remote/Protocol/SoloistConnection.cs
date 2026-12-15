using System.Net;
using System.Net.WebSockets;
using System.Text.Json;

namespace RoomDial.Protocol;

public sealed class SoloistConnection : IDisposable
{
    private readonly object _sync = new();
    private readonly State _state = new();
    private readonly SemaphoreSlim _sendLock = new(1,1);
    private readonly ClientWebSocket _socket = new();
    private readonly CancellationTokenSource _end = new();
    private int _started, _disposed;
    private readonly CancellationToken _cancel;
    public const int MaximumFrameSize = 256 * 1024;
    internal TimeSpan Timeout { get; init; } = TimeSpan.FromSeconds(6);

    public SoloistConnection() => _cancel = _end.Token;
    public Snapshot Snapshot { get { lock (_sync) return _state.Value; }}
    public event Action<Snapshot, string?>? Changed;

    // Await until disconnect. A new connection always requires a new instance and a fresh user action.
    public Task RunAsync(CancellationToken cancellation = default) => ConnectAsync(SoloistEndpoint.Discover(), cancellation);

    internal async Task ConnectAsync(ushort port, CancellationToken cancellation = default)
    {
        if (port < 1024) throw new ArgumentOutOfRangeException(nameof(port));
        if (Interlocked.Exchange(ref _started,1) != 0) throw new InvalidOperationException("Reconnect with a new connection.");
        using var linked = CancellationTokenSource.CreateLinkedTokenSource(cancellation, _cancel);
        using var transport = new HttpMessageInvoker(new SocketsHttpHandler {
            AllowAutoRedirect=false,UseProxy=false,UseCookies=false,Credentials=null,
            ConnectTimeout=Timeout,MaxResponseHeadersLength=16
        });
        _socket.Options.KeepAliveInterval = TimeSpan.FromSeconds(20);
        var frame = new byte[MaximumFrameSize];
        try
        {
            using (var open = CancellationTokenSource.CreateLinkedTokenSource(linked.Token))
            {
                open.CancelAfter(Timeout);
                await _socket.ConnectAsync(new Uri($"ws://127.0.0.1:{port}/"),transport, open.Token).ConfigureAwait(false);
            }
            long? deadline=Environment.TickCount64+(long)Timeout.TotalMilliseconds;
            while (!linked.Token.IsCancellationRequested)
            {
                int length=0;
                int fragments=0;
                using var read = CancellationTokenSource.CreateLinkedTokenSource(linked.Token);
                if (deadline is long until)
                {
                    long remaining=until-Environment.TickCount64;
                    if (remaining<=0) throw new TimeoutException("Soloist did not send an updated state.");
                    read.CancelAfter(TimeSpan.FromMilliseconds(remaining));
                }
                while (true)
                {
                    var part=await _socket.ReceiveAsync(frame.AsMemory(length),read.Token).ConfigureAwait(false);
                    if (part.MessageType==WebSocketMessageType.Close) return;
                    if (part.MessageType!=WebSocketMessageType.Text || ++fragments>256)
                        throw new InvalidDataException("Expected a bounded JSON event.");
                    length+=part.Count;
                    if (part.EndOfMessage) break;
                    if (length==frame.Length) throw new InvalidDataException("Event too large.");
                    if (fragments==1 && deadline is null) read.CancelAfter(Timeout);
                }
                Snapshot now;
                (bool Refresh,string? Notice) delta;
                lock (_sync)
                {
                    delta=_state.Apply(frame.AsMemory(0,length));
                    now=_state.Value;
                }
                if (now.Phase!=Phase.Reading) deadline=null;
                else if (deadline is null) deadline=Environment.TickCount64+(long)Timeout.TotalMilliseconds;
                Changed?.Invoke(now,delta.Notice);
                if (delta.Refresh)
                    await SendAsync(() => JsonSerializer.SerializeToUtf8Bytes(new {type="command",command="get_state"}),linked.Token).ConfigureAwait(false);
            }
        }
        catch (OperationCanceledException) when (linked.IsCancellationRequested) { }
        catch (OperationCanceledException ex) { throw new TimeoutException("Soloist did not reply.",ex); }
        catch (Exception ex) when (linked.IsCancellationRequested && ex is WebSocketException or ObjectDisposedException) { }
        finally
        {
            Snapshot end;
            lock (_sync) { _state.Reset(); end=_state.Value; }
            Changed?.Invoke(end,null);
            Dispose();
        }
    }

    public Task RequestAsync(Control action,long generation,string? link=null,int? positionMs=null,
        CancellationToken cancellation=default) => SendAsync(()=>_state.MakeCommand(action,generation,link,positionMs),cancellation);

    private async Task SendAsync(Func<byte[]> build,CancellationToken cancellation)
    {
        using var send=CancellationTokenSource.CreateLinkedTokenSource(cancellation,_cancel);
        send.CancelAfter(Timeout);
        await _sendLock.WaitAsync(send.Token).ConfigureAwait(false);
        try
        {
            ValueTask dispatch;
            lock (_sync)
            {
                var bytes=build();
                send.Token.ThrowIfCancellationRequested();
                dispatch=_socket.SendAsync(bytes.AsMemory(),WebSocketMessageType.Text,true,send.Token);
            }
            await dispatch.ConfigureAwait(false);
        }
        finally { _sendLock.Release(); }
    }
    public void Dispose()
    {
        if (Interlocked.Exchange(ref _disposed,1)!=0) return;
        _end.Cancel();
        _socket.Dispose();
        _end.Dispose();
    }
}
