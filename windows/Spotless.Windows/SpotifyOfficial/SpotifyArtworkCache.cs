using System.Buffers.Binary;
using System.Net;
using System.Net.Http;
using Spotless.Core;

namespace Spotless.Windows.SpotifyOfficial;

/// <summary>Account-lifetime, anonymous artwork requests; no Spotify token, cookies, redirects, files or disk cache.</summary>
internal sealed class SpotifyArtworkCache : IDisposable
{
    internal const int MaxImageBytes = 1_500_000;
    private const int CacheBytes = 8_000_000, MaxEntries = 96, MaxFlights = 36;
    private readonly object gate = new();
    private readonly HttpClient http;
    private readonly SemaphoreSlim slots = new(4,4);
    private readonly CancellationTokenSource lifetime = new();
    private readonly Dictionary<Uri, Flight> flights = new();
    private readonly Dictionary<Uri, Stored> cache = new();
    private long sequence;
    private int storedBytes;
    private bool closed;
    private sealed class Flight(CancellationTokenSource stop)
    {
        internal readonly CancellationTokenSource Stop=stop;
        internal Task<byte[]?> Job=null!;
        internal int Waiters=1;
    }
    private sealed record Stored(byte[]? Bytes, DateTimeOffset Until, long Used);

    internal SpotifyArtworkCache() : this(new SocketsHttpHandler
    {
        AllowAutoRedirect=false, UseCookies=false, UseProxy=false, Credentials=null,
        AutomaticDecompression=DecompressionMethods.None, ConnectTimeout=TimeSpan.FromSeconds(3),
        PooledConnectionLifetime=TimeSpan.FromMinutes(3)
    }) {}

    internal SpotifyArtworkCache(HttpMessageHandler transport) => http = new HttpClient(transport,true)
        { Timeout=Timeout.InfiniteTimeSpan };

    internal async Task<byte[]?> GetAsync(Uri? url,CancellationToken stop)
    {
        stop.ThrowIfCancellationRequested();
        if (!SpotifyArtworkUri.IsAllowed(url)) return null;
        Flight flight;
        lock(gate)
        {
            if (closed) return null;
            if (cache.TryGetValue(url!,out var stored))
            {
                if (stored.Until>DateTimeOffset.UtcNow)
                {
                    cache[url!]=stored with { Used=++sequence };
                    return stored.Bytes;
                }
                Drop(url!);
            }
            if (flights.TryGetValue(url!,out var active) && !active.Stop.IsCancellationRequested)
            { flight=active; flight.Waiters++; }
            else
            {
                if (flights.Count>=MaxFlights) return null;
                flight=new Flight(CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token));
                flights[url!]=flight;
                flight.Job=Task.Run(()=>FetchAsync(url!,flight));
            }
        }
        try { return await flight.Job.WaitAsync(stop).ConfigureAwait(false); }
        finally
        {
            lock(gate)
            {
                if (--flight.Waiters==0 && flights.TryGetValue(url!,out var still) && ReferenceEquals(flight,still))
                    flight.Stop.Cancel();
            }
        }
    }

    private async Task<byte[]?> FetchAsync(Uri uri,Flight flight)
    {
        byte[]? found=null;
        try
        {
            await slots.WaitAsync(flight.Stop.Token).ConfigureAwait(false);
            try
            {
                using var timeout=CancellationTokenSource.CreateLinkedTokenSource(flight.Stop.Token);
                timeout.CancelAfter(TimeSpan.FromSeconds(5));
                found=await TransferAsync(uri,timeout.Token).ConfigureAwait(false);
                timeout.Token.ThrowIfCancellationRequested();
            }
            finally { slots.Release(); }
            return found;
        }
        catch(Exception e) when(e is OperationCanceledException or HttpRequestException or IOException or ObjectDisposedException)
        { found=null;return null; }
        finally
        {
            lock(gate)
            {
                if (flights.TryGetValue(uri,out var still) && ReferenceEquals(flight,still))
                {
                    flights.Remove(uri);
                    if(!closed&&!flight.Stop.IsCancellationRequested)
                    {
                        Drop(uri);
                        cache[uri]=new Stored(found, DateTimeOffset.UtcNow.Add(found==null?TimeSpan.FromSeconds(20):TimeSpan.FromMinutes(8)),++sequence);
                        storedBytes+=found?.Length??0;
                        while(cache.Count>MaxEntries||storedBytes>CacheBytes)Drop(cache.MinBy(x=>x.Value.Used).Key);
                    }
                }
            }
            flight.Stop.Dispose();
        }
    }

    private async Task<byte[]?> TransferAsync(Uri uri,CancellationToken stop)
    {
        using var request=new HttpRequestMessage(HttpMethod.Get,uri);
        using var response=await http.SendAsync(request,HttpCompletionOption.ResponseHeadersRead,stop).ConfigureAwait(false);
        if(response.StatusCode!=HttpStatusCode.OK|| response.Content.Headers.ContentLength>MaxImageBytes ||
            response.Content.Headers.ContentEncoding.Count!=0 ||
            response.Content.Headers.ContentType?.MediaType is not ("image/jpeg" or "image/jpg" or "image/png" or "image/webp"))
            return null;
        await using var source=await response.Content.ReadAsStreamAsync(stop).ConfigureAwait(false);
        using var result=new MemoryStream();
        var chunk=new byte[16*1024];
        while(true)
        {
            int read=await source.ReadAsync(chunk.AsMemory(),stop).ConfigureAwait(false);
            if(read==0)break;
            if(result.Length+read>MaxImageBytes)return null;
            result.Write(chunk,0,read);
        }
        stop.ThrowIfCancellationRequested();
        return SupportedDimensions(result.GetBuffer().AsSpan(0,(int)result.Length))?result.ToArray():null;
    }

    private void Drop(Uri uri)
    {
        if(cache.Remove(uri,out var found))storedBytes-=found.Bytes?.Length??0;
    }

    /// <summary>Read bounded raster dimensions before handing a CDN response to a platform decoder.</summary>
    internal static bool SupportedDimensions(ReadOnlySpan<byte> bytes)
    {
        static bool Fits(uint w,uint h) => w is >0 and <=2304 && h is >0 and <=2304 && (ulong)w*h<=4_000_000;
        if(bytes.Length>=33 && bytes[..8].SequenceEqual(new byte[]{137,80,78,71,13,10,26,10}) &&
            bytes[12..16].SequenceEqual("IHDR"u8) && BinaryPrimitives.ReadUInt32BigEndian(bytes[8..12])==13)
        {
            // APNG is not needed; never autoplay downloaded artwork.
            for(int offset=8;offset+12<=bytes.Length;)
            {
                uint size=BinaryPrimitives.ReadUInt32BigEndian(bytes[offset..]);
                if(size>(uint)(bytes.Length-offset-12))return false;
                if(bytes.Slice(offset+4,4).SequenceEqual("acTL"u8))return false;
                if(bytes.Slice(offset+4,4).SequenceEqual("IDAT"u8))break;
                offset+=12+(int)size;
            }
            return Fits(BinaryPrimitives.ReadUInt32BigEndian(bytes[16..20]),BinaryPrimitives.ReadUInt32BigEndian(bytes[20..24]));
        }
        if(bytes.Length>=30&&bytes[..4].SequenceEqual("RIFF"u8)&&bytes[8..12].SequenceEqual("WEBP"u8))
        {
            if(bytes[12..16].SequenceEqual("VP8X"u8))
            {
                if((bytes[20]&2)!=0)return false; // animated canvas
                uint w=(uint)(1+bytes[24]+(bytes[25]<<8)+(bytes[26]<<16));
                uint h=(uint)(1+bytes[27]+(bytes[28]<<8)+(bytes[29]<<16));
                return Fits(w,h);
            }
            if(bytes[12..16].SequenceEqual("VP8 "u8)&&bytes[23]==0x9d&&bytes[24]==0x01&&bytes[25]==0x2a)
                return Fits((uint)(BinaryPrimitives.ReadUInt16LittleEndian(bytes[26..28])&0x3fff),
                    (uint)(BinaryPrimitives.ReadUInt16LittleEndian(bytes[28..30])&0x3fff));
            if(bytes[12..16].SequenceEqual("VP8L"u8)&&bytes[20]==0x2f)
            {
                uint dimensions=BinaryPrimitives.ReadUInt32LittleEndian(bytes[21..25]);
                return Fits(1+(dimensions&0x3fff),1+((dimensions>>14)&0x3fff));
            }
            return false;
        }
        if(bytes.Length<12||bytes[0]!=0xff||bytes[1]!=0xd8)return false;
        int p=2;
        while(p<bytes.Length)
        {
            if(bytes[p++]!=0xff)return false;
            while(p<bytes.Length&&bytes[p]==0xff)p++;
            if(p>=bytes.Length)return false;
            byte marker=bytes[p++];
            if(marker is 0xd9 or 0xda or 0x00)return false;
            if(marker is 0x01 or >=0xd0 and <=0xd8)continue;
            if(p+2>bytes.Length)return false;
            int size=BinaryPrimitives.ReadUInt16BigEndian(bytes[p..]);
            if(size<2||size>bytes.Length-p)return false;
            if(marker is >=0xc0 and <=0xc3 or >=0xc5 and <=0xc7 or >=0xc9 and <=0xcb or >=0xcd and <=0xcf)
                return size>=8 && Fits(BinaryPrimitives.ReadUInt16BigEndian(bytes[(p+5)..]),BinaryPrimitives.ReadUInt16BigEndian(bytes[(p+3)..]));
            p+=size;
        }
        return false;
    }

    public void Dispose()
    {
        lock(gate)
        {
            if(closed)return;
            closed=true;
            cache.Clear(); storedBytes=0;
            flights.Clear();
        }
        lifetime.Cancel();
        http.Dispose();
        lifetime.Dispose();
    }
}
