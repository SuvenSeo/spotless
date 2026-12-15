#if SPOTIFY_OFFICIAL_OFFLINE
using System.Buffers.Binary;
using System.Net;
using System.Net.Http.Headers;
using System.Text;
using Spotless.Core;

namespace Spotless.Windows.SpotifyOfficial;

internal static partial class OfflineChecks
{
    private sealed class ArtworkWire(Func<HttpRequestMessage,CancellationToken,Task<HttpResponseMessage>> handle) : HttpMessageHandler
    {
        private int requests;
        internal int Requests => Volatile.Read(ref requests);
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken stop)
        {
            Interlocked.Increment(ref requests);
            return handle(request,stop);
        }
    }
    private static async Task CheckSpotifyArtworkAsync()
    {
        var sample=Convert.FromBase64String("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+njWQAAAAASUVORK5CYII=");
        var origin=new Uri("https://i.scdn.co/image/synthetic");
        Check(SpotifyArtworkUri.IsAllowed(origin),"known official CDN");
        Check(SpotifyArtworkUri.IsAllowed(new Uri("https://image-cdn-ak.spotifycdn.com/image/synthetic")),"official custom art CDN");
        foreach(string unsafeAddress in new[]{
            "http://i.scdn.co/image/x","https://i.scdn.co.evil.invalid/image/x","https://evil.scdn.co/image/x",
            "https://someone@i.scdn.co/image/x","https://i.scdn.co:444/image/x","https://i.scdn.co/image/x#other",
            "https://127.0.0.1/image/x","file:///c:/logo.png","https://open.spotify.com/track/fake",
            "https://spotifycdn.com/image/x","https://mosaic.scdn.co:443/image/x"
        }) Check(!SpotifyArtworkUri.IsAllowed(new Uri(unsafeAddress)),"unapproved host, path exposure or scheme");
        Check(SpotifyArtworkCache.SupportedDimensions(sample),"bounded fixture PNG");
        byte[] malformed=sample.ToArray();
        BinaryPrimitives.WriteUInt32BigEndian(malformed.AsSpan(16,4),500_000);
        Check(!SpotifyArtworkCache.SupportedDimensions(malformed),"oversized decoded dimensions");
        Check(!SpotifyArtworkCache.SupportedDimensions("<svg>not a raster</svg>"u8),"vector payload is never decoded");
        var fakeData=new byte[32];
        "RIFF"u8.CopyTo(fakeData); "WEBPVP8X"u8.CopyTo(fakeData.AsSpan(8));
        fakeData[20]=2;
        Check(!SpotifyArtworkCache.SupportedDimensions(fakeData),"animated WebP rejected");
        var r=new Random(4253);
        for(int i=0;i<12_000;i++)
        {
            var input=new byte[r.Next(0,196)];
            r.NextBytes(input);
            _=SpotifyArtworkCache.SupportedDimensions(input);
        }
        Check(true,"random hostile payloads stay in bounds");
        static HttpResponseMessage Raster(byte[] bytes)
        {
            var body=new ByteArrayContent(bytes);
            body.Headers.ContentType=new MediaTypeHeaderValue("image/png");
            return new HttpResponseMessage(HttpStatusCode.OK){Content=body};
        }
        var gate=new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var started=new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var manager=new ArtworkWire(async (req,ct)=>
        {
            Check(req.Method==HttpMethod.Get && req.RequestUri==origin &&
                req.Headers.Authorization==null && !req.Headers.Contains("Cookie") && req.Headers.Referrer==null,
                "anonymous official request only");
            started.TrySetResult();
            await gate.Task.WaitAsync(ct);
            return Raster(sample);
        });
        using(var cache=new SpotifyArtworkCache(manager))
        {
            Check(await cache.GetAsync(new Uri("https://i.scdn.co.evil.invalid/"),default)==null&&manager.Requests==0,
                "unapproved URI never reaches transport");
            using var leaving=new CancellationTokenSource();
            var first=cache.GetAsync(origin,leaving.Token);
            await started.Task.WaitAsync(TimeSpan.FromSeconds(2));
            var sameUrl=Enumerable.Range(0,12).Select(_=>cache.GetAsync(origin,default)).ToArray();
            leaving.Cancel();
            try{await first;throw new InvalidOperationException("Viewport cancellation lost.");}
            catch(OperationCanceledException) {Check(true,"leaving viewport canceled this waiter only");}
            gate.TrySetResult();
            var returned=await Task.WhenAll(sameUrl);
            Check(returned.All(item=>item?.SequenceEqual(sample)==true)&&manager.Requests==1,"same cover shares one transfer");
            Check(await cache.GetAsync(origin,default)!=null&&manager.Requests==1,"short memory-only cache");
            cache.Dispose();
            Check(await cache.GetAsync(origin,default)==null&&manager.Requests==1,"signed-out session cannot reuse art");
        }
        var bad=new ArtworkWire((req,_)=>Task.FromResult(req.RequestUri!.AbsolutePath switch
        {
            "/redirect" => new HttpResponseMessage(HttpStatusCode.Found)
                {Headers={Location=new Uri("https://evil.invalid/cannot-follow")}},
            "/oversized" => Raster(new byte[SpotifyArtworkCache.MaxImageBytes+1]),
            "/mime" => new HttpResponseMessage(HttpStatusCode.OK)
                {Content=new StringContent("<svg>fake</svg>",Encoding.UTF8,"image/svg+xml")},
            _ => Raster(malformed)
        }));
        using(var cache=new SpotifyArtworkCache(bad))
        {
            foreach(string path in new[]{"/redirect","/oversized","/mime","/oversized-pixels"})
                Check(await cache.GetAsync(new Uri("https://i.scdn.co"+path),default)==null,"bad response kept as placeholder");
            Check(bad.Requests==4,"no redirect or repeat request");
            Check(await cache.GetAsync(new Uri("https://i.scdn.co/redirect"),default)==null&&bad.Requests==4,
                "failed covers briefly deduplicate");
        }
        var inFlight=new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var later=new TaskCompletionSource(TaskCreationOptions.RunContinuationsAsynchronously);
        var sloth=new ArtworkWire(async (_,_)=>{inFlight.TrySetResult();await later.Task;return Raster(sample);});
        using(var cache=new SpotifyArtworkCache(sloth))
        {
            var pending=cache.GetAsync(origin,default);
            await inFlight.Task.WaitAsync(TimeSpan.FromSeconds(2));
            cache.Dispose();
            later.TrySetResult();
            Check(await pending.WaitAsync(TimeSpan.FromSeconds(2))==null,"late response after sign-out discarded");
        }
        Check(SpotifyHandoff.ForVerifiedLink(new Uri("https://open.spotify.com/album/"+Id(765)),
            SpotifyHandoffKind.Album,Id(765))?.NativeLink.OriginalString=="spotify:album:"+Id(765),"official album handoff only");
    }
}
#endif
