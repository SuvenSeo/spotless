#if SPOTIFY_PERSONAL_FIXTURE
using System.Net;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Spotless.Core;

namespace Spotless.Windows.SpotifyOfficial;

internal static class PersonalTrialChecks
{
    private const string App="SyntheticPersonalApp", Track="spotify:track:0000000000000000000031", Device="synthetic_device";
    private const string Api="https://api.spotify.com/v1", Player=Api+"/me/player", Token="https://accounts.spotify.com/api/token";
    private static int checks;
    private static void Check(bool good,string scenario)
    { if(!good)throw new InvalidOperationException("Fixture failed: "+scenario); checks++; }
    private static byte[] Envelope(ECDsa signer,byte[] payload) => JsonSerializer.SerializeToUtf8Bytes(new
    { payload=Convert.ToBase64String(payload), signature=Convert.ToBase64String(signer.SignData(payload,
        HashAlgorithmName.SHA256,DSASignatureFormat.Rfc3279DerSequence)) });
    private static HttpResponseMessage Json(object payload)=>new(HttpStatusCode.OK){Content=new StringContent(JsonSerializer.Serialize(payload))};
    private sealed class Wire : HttpMessageHandler
    {
        internal readonly Queue<Func<HttpRequestMessage, CancellationToken, Task<HttpResponseMessage>>> Messages = new();
        internal void Add(HttpMethod method,string url,HttpResponseMessage result)=>Messages.Enqueue((req,_) =>
        {
            Check(req.Method==method&&req.RequestUri?.AbsoluteUri==url&&req.Headers.Authorization?.Parameter=="fake-access","exact fixture request");
            return Task.FromResult(result);
        });
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken ct)
        {
            Check(Messages.Count>0,"no unscripted provider call");
            return Messages.Dequeue()(request,ct);
        }
    }
    private static Dictionary<string,string> Query(string value)=>value.TrimStart('?').Split('&').Select(x=>x.Split('=',2))
        .ToDictionary(x=>WebUtility.UrlDecode(x[0]),x=>WebUtility.UrlDecode(x[1]));

    private static async Task Main()
    {
        using(var defaults=SpotifyPrivateBootstrap.CreateLibraryClient())
            Check(!defaults.IsConfigured&&SpotifyPrivateBootstrap.ApprovedAttributionFile=="","ordinary build unticketed");
        Check(SpotifyPrivateBootstrap.ParseRegistration(Encoding.ASCII.GetBytes(App+"\r\n"))?.ClientId==App,"private-build input parsing");
        foreach(var bad in new[]{"https://example.invalid/?id=x","id\nactual_token","id clue","a=b",new string('a',131),""})
            Check(SpotifyPrivateBootstrap.ParseRegistration(Encoding.ASCII.GetBytes(bad))==null,"invalid or secret-shaped registration");
        string songId=Track[14..];
        string trackPage="https://open.spotify.com/track/"+songId;
        string playlistPage="https://open.spotify.com/playlist/"+songId;
        var track=SpotifyHandoff.ForVerifiedLink(new(trackPage),SpotifyHandoffKind.Track,songId);
        var playlist=SpotifyHandoff.ForVerifiedLink(new(playlistPage),SpotifyHandoffKind.Playlist,songId);
        Check(track?.NativeLink.OriginalString==Track && track.OfficialLink.AbsoluteUri==trackPage,"verified track handoff");
        Check(playlist?.NativeLink.OriginalString=="spotify:playlist:"+songId,"verified playlist handoff");
        foreach(var unsafeLink in new[]{
            trackPage+"?si=tracking",trackPage+"#fragment",trackPage+"/",
            trackPage.Replace("/track/","/playlist/"),trackPage.Replace("open.spotify.com","open.spotify.com.evil.invalid"),
            trackPage.Replace("open.spotify.com","fake@open.spotify.com"),trackPage.Replace("https:","http:"),
            trackPage.Replace("/track/","/x/../track/"),trackPage.Replace("spotify.com","spotify.com:444"),
            trackPage[..^1]+"0",Track,"file:///c:/personal"
        })
            Check(SpotifyHandoff.ForVerifiedLink(new Uri(unsafeLink),SpotifyHandoffKind.Track,songId)==null,"unverified handoff refused");
        Check(SpotifyHandoff.ForVerifiedLink(new(trackPage),SpotifyHandoffKind.Track,"unverified")==null,"metadata ID required");
        var probes=new List<string>();
        var launches=new List<string>();
        Task<bool> Supported(Uri link){probes.Add(link.OriginalString);return Task.FromResult(true);}
        Task<bool> Launch(Uri link){launches.Add(link.OriginalString);return Task.FromResult(true);}
        Check(await track!.OpenAsync(Supported,Launch)==SpotifyHandoffResult.NativeHandlerOpened &&
            probes.SequenceEqual(new[]{Track}) && launches.SequenceEqual(new[]{Track}),"native-only success");
        launches.Clear();
        Check(await track.OpenAsync(_=>Task.FromResult(false),Launch)==SpotifyHandoffResult.OfficialLinkOpened &&
            launches.SequenceEqual(new[]{trackPage}),"no handler uses official page only");
        launches.Clear();
        Check(await track.OpenAsync(Supported,uri=>{
            launches.Add(uri.OriginalString);
            return Task.FromResult(uri.Scheme=="https");
        })==SpotifyHandoffResult.OfficialLinkOpened&&launches.SequenceEqual(new[]{Track,trackPage}),"native refusal before canonical fallback");
        Check(await track.OpenAsync(Supported,uri=>uri.Scheme=="spotify"?
            throw new System.Runtime.InteropServices.COMException("unknown route"):
            Task.FromResult(false))==SpotifyHandoffResult.Failed,"native exception + rejected web is honest failure");

        using var signer=ECDsa.Create(ECCurve.NamedCurves.nistP256);
        using var wrong=ECDsa.Create(ECCurve.NamedCurves.nistP256);
        byte[] mark={137,80,78,71,13,10,26,10,3};
        DateTimeOffset now=new(2026,12,15,7,0,0,TimeSpan.Zero);
        byte[] Payload(DateTimeOffset expires,bool sdk=true) => JsonSerializer.SerializeToUtf8Bytes(new
        {
            purpose=SpotifyTrialTicket.Purpose,tier="personal",playlistAccess=true,sdkTrial=sdk,expires,
            clientId=App,attributionSha256=Convert.ToHexString(SHA256.HashData(mark))
        });
        string pub=signer.ExportSubjectPublicKeyInfoPem();
        byte[] valid=Envelope(signer,Payload(now.AddDays(2)));
        Check(SpotifyTrialTicket.Verify(valid,mark,pub,now)?.SdkAllowed==true,"signed valid private ticket");
        Check(SpotifyTrialTicket.Verify(Envelope(signer,Payload(now.AddDays(2),false)),mark,pub,now)?.SdkAllowed==false,"playlist-only ticket");
        Check(SpotifyTrialTicket.Verify(valid,mark,wrong.ExportSubjectPublicKeyInfoPem(),now)==null,"wrong issuer");
        Check(SpotifyTrialTicket.Verify(valid,new byte[]{137,80,78,71,13,10,26,10,4},pub,now)==null,"changed attribution");
        Check(SpotifyTrialTicket.Verify(Envelope(signer,Payload(now.AddSeconds(-1))),mark,pub,now)==null,"expired ticket");
        Check(SpotifyTrialTicket.Verify(Envelope(signer,Payload(now.AddDays(8))),mark,pub,now)==null,"overlong ticket");
        using var validEnvelope = JsonDocument.Parse(valid);
        var ticketRoot = validEnvelope.RootElement;
        byte[] changedSignature = Convert.FromBase64String(ticketRoot.GetProperty("signature").GetString()!);
        changedSignature[^1] ^= 1;
        byte[] tampered = JsonSerializer.SerializeToUtf8Bytes(new
        {
            payload = ticketRoot.GetProperty("payload").GetString(),
            signature = Convert.ToBase64String(changedSignature)
        });
        Check(SpotifyTrialTicket.Verify(tampered,mark,pub,now)==null,"tampered signature");
        Check(SpotifyTrialTicket.Verify("not a ticket"u8,mark,pub,now)==null,"invalid enrollment file");

        var evidence=new SpotifySdkTrialEvidence();
        Check(!evidence.Begin(Track)&&!evidence.HeardIt()&&!evidence.Ready("https://wrong.invalid"),"inactive defaults");
        Check(evidence.Ready(Device)&&evidence.Begin(Track),"explicit target");
        foreach (var input in new[] { ("other",Track,false,10,1000),(Device,"elsewhere",false,100,1000),(Device,Track,true,650,1000) })
            evidence.ObserveSdk(input.Item1,input.Item2,input.Item3,input.Item4,input.Item5);
        Check(!evidence.ProgressObserved&&!evidence.HeardIt(),"wrong engine, wrong track or paused observations");
        evidence.ObserveSdk(Device,Track,false,5,1000);
        evidence.ObserveSdk(Device,Track,false,405,1000);
        Check(evidence.ProgressObserved&&!evidence.Complete,"playhead does not prove sound");
        evidence.ObserveWebApi("other",Track,true);
        Check(!evidence.HeardIt(),"wrong API device rejected");
        evidence.ObserveWebApi(Device,Track,true);
        Check(evidence.HeardIt()&&evidence.Complete,"actual human confirmation required");
        evidence.Clear();
        Check(!evidence.Complete&&!evidence.HeardIt(),"disconnect clears proof");

        using var wire=new Wire();
        Uri? consent=null;
        Task<string?> Authorize(Uri uri,CancellationToken _)
        {
            consent=uri;
            var query=Query(uri.Query);
            Check(uri.GetLeftPart(UriPartial.Path)=="https://accounts.spotify.com/authorize"&&
                query["scope"]==SpotifyAuthorization.TrialScopes&&query["code_challenge_method"]=="S256","official separate consent");
            return Task.FromResult<string?>(query["redirect_uri"]+"?code=fixture&state="+query["state"]);
        }
        wire.Messages.Enqueue(async (req,ct)=>
        {
            var body=Query(await req.Content!.ReadAsStringAsync(ct));
            Check(req.Method==HttpMethod.Post&&req.RequestUri?.AbsoluteUri==Token&&req.Headers.Authorization==null&&
                body["client_id"]==App&&body["grant_type"]=="authorization_code"&&!body.ContainsKey("client_secret"),"secretless SDK token exchange");
            Check(body["redirect_uri"]==Query(consent!.Query)["redirect_uri"],"registered loopback echo");
            return Json(new{access_token="fake-access",refresh_token="fake-refresh",expires_in=3600,token_type="Bearer",scope=SpotifyAuthorization.TrialScopes});
        });
        wire.Add(HttpMethod.Get,Api+"/me",Json(new{account_id="SyntheticOwner"}));
        using var trial=new SpotifySdkTrialTransport(new(App,true),wire,Authorize,TimeProvider.System);
        await trial.ConnectAsync(default);
        Check(await trial.AccessForSdkAsync(default)=="fake-access","short-lived SDK token on exact grant");
        wire.Add(HttpMethod.Get,Api+"/tracks/"+Track[14..],Json(new
        {
            id=Track[14..],uri=Track,name="Synthetic track",@explicit=true,
            artists=new[]{new{name="Synthetic performer"}},
            album=new{images=new[]{new{url="https://i.scdn.co/image/synthetic"}}}
        }));
        var song=await trial.ReadTrackForDisplayAsync(Track,default);
        Check(song.Title.EndsWith("(Explicit)")&&song.Artwork=="https://i.scdn.co/image/synthetic","official artwork and classification displayed before play");
        wire.Add(HttpMethod.Get,Player+"/devices",Json(new{devices=new[]{new{id=Device,is_active=true,is_restricted=false}}}));
        wire.Messages.Enqueue(async (req,ct)=>
        {
            using var doc=JsonDocument.Parse(await req.Content!.ReadAsStringAsync(ct));
            Check(req.Method==HttpMethod.Put&&req.RequestUri?.AbsoluteUri==Player+"/play?device_id="+Device&&
                doc.RootElement.GetProperty("uris")[0].GetString()==Track,"only explicit track/SDK target");
            return new HttpResponseMessage(HttpStatusCode.NoContent);
        });
        await trial.PlayOnlyHereAsync(Device,Track,default);
        wire.Add(HttpMethod.Get,Player,Json(new{device=new{id=Device},item=new{uri=Track},is_playing=true}));
        var observed=await trial.ObserveAsync(default);
        Check(observed.Device==Device&&observed.Track==Track&&observed.IsPlaying,"distinct state check");
        try{await trial.PlayOnlyHereAsync("bad/target",Track,default);throw new Exception("Unexpected request");}
        catch(SpotifyTrialException e){Check(e.Problem==SpotifyTrialProblem.InvalidResponse,"wrong destination blocked entirely");}
        Check(wire.Messages.Count==0,"exact request sequence");
        Console.WriteLine($"PASS: {checks} private Spotify pilot assertions. No real browser, account, network, or audio.");
    }
}
#endif
