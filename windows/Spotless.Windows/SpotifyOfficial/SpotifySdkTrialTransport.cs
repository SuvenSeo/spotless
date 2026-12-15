#if SPOTLESS_SPOTIFY_SDK_TRIAL || SPOTIFY_PERSONAL_FIXTURE
using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Text.Json;

namespace Spotless.Windows.SpotifyOfficial;

internal enum SpotifyTrialProblem
{
    NotConfigured, Denied, InvalidGrant, IdentityChanged, DeviceMissing,
    DeviceRestricted, ApiAccessDenied, RateLimited, Network, InvalidResponse
}

internal sealed class SpotifyTrialException(SpotifyTrialProblem problem) : Exception(problem.ToString())
{
    internal SpotifyTrialProblem Problem => problem;
}

internal sealed class SpotifySdkTrialTransport : IDisposable
{
    private const string TokenUrl = "https://accounts.spotify.com/api/token";
    private const string Player = "https://api.spotify.com/v1/me/player";
    private const string Me = "https://api.spotify.com/v1/me";
    private const string Tracks = "https://api.spotify.com/v1/tracks/";
    private static readonly HashSet<string> NeededScopes =
        SpotifyAuthorization.TrialScopes.Split(' ').ToHashSet(StringComparer.Ordinal);
    private readonly string app;
    private readonly HttpClient http;
    private readonly Func<Uri, CancellationToken, Task<string?>>? fixture;
    private readonly TimeProvider time;
    private readonly SemaphoreSlim serial = new(1, 1);
    private readonly CancellationTokenSource disconnected = new();
    private string? account;
    private Grant? token;
    private int disposed;
    private DateTimeOffset retryAt;
    private sealed record Grant(string Access, string Refresh, DateTimeOffset Expiry);
    internal record Observation(string? Device, string? Track, bool IsPlaying);
    internal record TrackDisplay(string Uri, string Title, string Artist, string Artwork, string Link);

    internal SpotifySdkTrialTransport(SpotifyLibraryRegistration approved)
        : this(approved, new SocketsHttpHandler { AllowAutoRedirect=false, UseCookies=false, UseProxy=false,
            ConnectTimeout=TimeSpan.FromSeconds(4), PooledConnectionLifetime=TimeSpan.FromMinutes(2) }, null, TimeProvider.System) {}

    // For service tests only. Neither a browser nor a socket is opened when a fixture is injected.
    internal SpotifySdkTrialTransport(SpotifyLibraryRegistration approved, HttpMessageHandler handler,
        Func<Uri, CancellationToken, Task<string?>>? authorize, TimeProvider clock)
    {
        if (!approved.ReadOnlyLibraryAuthorized || !SpotifyAuthorization.ValidClientId(approved.ClientId))
            throw new SpotifyTrialException(SpotifyTrialProblem.NotConfigured);
        app = approved.ClientId;
        http = new HttpClient(handler, disposeHandler:true) { Timeout=Timeout.InfiniteTimeSpan };
        time=clock;
        fixture=authorize;
    }

    internal Task ConnectAsync(CancellationToken stop) => RunAsync(async ct =>
    {
        SpotifyAuthorization request;
        string? code;
        bool denied;
        if (fixture == null)
            (request, code, denied) = await SpotifyBrowserPrompt.RunAsync(app, ct, SpotifyAuthorization.TrialScopes)
                .ConfigureAwait(false);
        else
        {
            request = new(app, 54544, SpotifyAuthorization.TrialScopes);
            string? callback = await fixture(request.BrowserUri, ct).ConfigureAwait(false);
            ct.ThrowIfCancellationRequested();
            if (callback == null) throw new OperationCanceledException();
            if (!request.TryAccept(callback, out code, out denied))
                throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
        }
        if (denied) throw new SpotifyTrialException(SpotifyTrialProblem.Denied);
        var grant = await RequestGrantAsync(new()
        {
            ["grant_type"]="authorization_code", ["code"]=code!, ["code_verifier"]=request.Verifier,
            ["redirect_uri"]=request.RedirectUri
        }, null, ct).ConfigureAwait(false);
        string identity = await IdentityAsync(grant.Access, ct).ConfigureAwait(false);
        ct.ThrowIfCancellationRequested();
        token = grant;
        account = identity;
        return true;
    }, stop);

    internal Task<string> AccessForSdkAsync(CancellationToken stop) => RunAsync(AccessAsync, stop);

    internal Task<TrackDisplay> ReadTrackForDisplayAsync(string uri, CancellationToken stop)
    {
        if (!SpotifySdkTrialEvidence.ValidTrack(uri)) throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
        string id=uri[14..];
        return RunAsync(async ct =>
        {
            string access=await AccessAsync(ct).ConfigureAwait(false);
            using var doc=await GetAsync(Tracks+id,access,ct).ConfigureAwait(false);
            var item=doc!.RootElement;
            if (Text(item,"uri")!=uri || Text(item,"id")!=id || !Label(Text(item,"name")) ||
                Value(item,"is_playable").ValueKind==JsonValueKind.False ||
                !Flag(item,"explicit") && Value(item,"explicit").ValueKind!=JsonValueKind.False)
                throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
            var artists=Value(item,"artists");
            var images=Value(Value(item,"album"),"images");
            if (artists.ValueKind!=JsonValueKind.Array||images.ValueKind!=JsonValueKind.Array)
                throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
            var artist=string.Join(", ",artists.EnumerateArray().Take(8).Select(row=>Text(row,"name")).Where(Label));
            var cover=images.EnumerateArray().Select(row=>Text(row,"url")).FirstOrDefault(OfficialCover);
            if (string.IsNullOrWhiteSpace(artist)||cover==null) throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
            // Includes the explicit-content label when provided. Image returned as-is by Spotify.
            string title=Text(item,"name")!+(Flag(item,"explicit") ? " (Explicit)" : "");
            return new TrackDisplay(uri,title,artist,cover,"https://open.spotify.com/track/"+id);
        },stop);
    }

    internal Task PlayOnlyHereAsync(string device, string track, CancellationToken stop)
    {
        if (!SpotifySdkTrialEvidence.ValidDevice(device) || !SpotifySdkTrialEvidence.ValidTrack(track))
            throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
        return RunAsync(async ct =>
        {
            string access = await AccessAsync(ct).ConfigureAwait(false);
            var target = await GetDeviceAsync(access, device, ct).ConfigureAwait(false);
            if (!target.Active)
            {
                // This route only runs after the visible Play here action. It never picks another device.
                await WriteAsync(Player, new { device_ids = new[] { device }, play = false }, access, ct).ConfigureAwait(false);
                for (int i = 0; i < 4 && !target.Active; i++)
                {
                    await Task.Delay(TimeSpan.FromMilliseconds(550), ct).ConfigureAwait(false);
                    target = await GetDeviceAsync(access, device, ct).ConfigureAwait(false);
                }
                if (!target.Active) throw new SpotifyTrialException(SpotifyTrialProblem.DeviceMissing);
            }
            await WriteAsync(Player + "/play?device_id=" + Uri.EscapeDataString(device),
                new { uris = new[] { track } }, access, ct).ConfigureAwait(false);
            return true;
        }, stop);
    }

    internal Task<Observation> ObserveAsync(CancellationToken stop) => RunAsync(async ct =>
    {
        string access = await AccessAsync(ct).ConfigureAwait(false);
        using var doc = await GetAsync(Player, access, ct, emptyOk: true).ConfigureAwait(false);
        if (doc == null) return new Observation(null, null, false);
        var o = doc.RootElement;
        return new Observation(Text(Value(o,"device"),"id"), Text(Value(o,"item"),"uri"), Flag(o,"is_playing"));
    }, stop);

    private async Task<(bool Active, bool Restricted)> GetDeviceAsync(string access, string id, CancellationToken ct)
    {
        using var doc = await GetAsync(Player+"/devices",access,ct).ConfigureAwait(false);
        var devices = Value(doc!.RootElement,"devices");
        if (devices.ValueKind != JsonValueKind.Array) throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
        foreach (var device in devices.EnumerateArray())
        {
            if (Text(device,"id") != id) continue;
            if (Value(device, "is_restricted").ValueKind != JsonValueKind.False)
                throw new SpotifyTrialException(SpotifyTrialProblem.DeviceRestricted);
            return (Flag(device,"is_active"), false);
        }
        throw new SpotifyTrialException(SpotifyTrialProblem.DeviceMissing);
    }

    private async Task<string> AccessAsync(CancellationToken ct)
    {
        if (token is not { } grant || account == null) throw new SpotifyTrialException(SpotifyTrialProblem.InvalidGrant);
        if (grant.Expiry > time.GetUtcNow().AddSeconds(30)) return grant.Access;
        var next = await RequestGrantAsync(new() { ["grant_type"]="refresh_token", ["refresh_token"]=grant.Refresh },grant,ct)
            .ConfigureAwait(false);
        string identity = await IdentityAsync(next.Access,ct).ConfigureAwait(false);
        ct.ThrowIfCancellationRequested();
        if (identity != account) { token=null; account=null; throw new SpotifyTrialException(SpotifyTrialProblem.IdentityChanged); }
        token=next;
        return next.Access;
    }

    private async Task<string> IdentityAsync(string access, CancellationToken ct)
    {
        using var doc = await GetAsync(Me,access,ct).ConfigureAwait(false);
        string? id = Text(doc!.RootElement,"account_id");
        return id is { Length: > 0 and <= 256 } && id.All(c => char.IsAsciiLetterOrDigit(c) || c is '_' or '-')
            ? id : throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
    }

    private async Task<Grant> RequestGrantAsync(Dictionary<string,string> body, Grant? previous, CancellationToken ct)
    {
        body["client_id"]=app;
        using var request = new HttpRequestMessage(HttpMethod.Post,TokenUrl) { Content=new FormUrlEncodedContent(body) };
        using var reply = await ExchangeAsync(request,ct).ConfigureAwait(false);
        using var doc = await ReadAsync(reply, ct).ConfigureAwait(false);
        JsonElement raw=doc.RootElement;
        var scopes=Text(raw,"scope")?.Split(' ', StringSplitOptions.RemoveEmptyEntries).ToHashSet(StringComparer.Ordinal);
        if (scopes == null ? previous == null : !scopes.SetEquals(NeededScopes))
            throw new SpotifyTrialException(SpotifyTrialProblem.ApiAccessDenied);
        string? access=Text(raw,"access_token"), refresh=Text(raw,"refresh_token")??previous?.Refresh;
        var expires=Value(raw,"expires_in");
        if (!ValidToken(access) || !ValidToken(refresh) || !string.Equals(Text(raw,"token_type"),"Bearer",StringComparison.OrdinalIgnoreCase) ||
            expires.ValueKind!=JsonValueKind.Number || !expires.TryGetInt32(out int seconds) || seconds is <=0 or >86400)
            throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
        return new(access!,refresh!,time.GetUtcNow().AddSeconds(seconds));
    }

    private async Task<JsonDocument?> GetAsync(string url,string access,CancellationToken ct,bool emptyOk=false)
    {
        using var request = new HttpRequestMessage(HttpMethod.Get,url);
        request.Headers.Authorization=new AuthenticationHeaderValue("Bearer",access);
        using var response=await ExchangeAsync(request,ct).ConfigureAwait(false);
        return emptyOk && response.StatusCode==HttpStatusCode.NoContent ? null : await ReadAsync(response,ct).ConfigureAwait(false);
    }

    private async Task WriteAsync<T>(string url,T value,string access,CancellationToken ct)
    {
        using var request=new HttpRequestMessage(HttpMethod.Put,url){Content=JsonContent.Create(value)};
        request.Headers.Authorization=new AuthenticationHeaderValue("Bearer",access);
        using var response=await ExchangeAsync(request,ct).ConfigureAwait(false);
        if (response.StatusCode!=HttpStatusCode.NoContent) throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
    }

    private async Task<HttpResponseMessage> ExchangeAsync(HttpRequestMessage request,CancellationToken ct)
    {
        ct.ThrowIfCancellationRequested();
        if (time.GetUtcNow() < retryAt) throw new SpotifyTrialException(SpotifyTrialProblem.RateLimited);
        string target=request.RequestUri!.AbsoluteUri;
        bool known=request.Method==HttpMethod.Post ? target==TokenUrl : request.Method==HttpMethod.Get ?
            target==Me || target==Player || target==Player+"/devices" ||
                (target.StartsWith(Tracks,StringComparison.Ordinal)&&SpotifySdkTrialEvidence.ValidTrack("spotify:track:"+target[Tracks.Length..])) : request.Method==HttpMethod.Put &&
            (target==Player||target.StartsWith(Player+"/play?device_id=",StringComparison.Ordinal));
        if (!known) throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
        using var requestStop=CancellationTokenSource.CreateLinkedTokenSource(ct);
        requestStop.CancelAfter(TimeSpan.FromSeconds(8));
        HttpResponseMessage result;
        try { result=await http.SendAsync(request,HttpCompletionOption.ResponseHeadersRead,requestStop.Token).ConfigureAwait(false); }
        catch (OperationCanceledException) when (!ct.IsCancellationRequested) { throw new SpotifyTrialException(SpotifyTrialProblem.Network); }
        if (ct.IsCancellationRequested) { result.Dispose(); ct.ThrowIfCancellationRequested(); }
        if (result.StatusCode is HttpStatusCode.OK or HttpStatusCode.NoContent) return result;
        using (result)
        {
            if (result.StatusCode == HttpStatusCode.TooManyRequests)
            {
                var now=time.GetUtcNow();
                var retry=result.Headers.RetryAfter;
                var delay=retry?.Delta ?? retry?.Date - now ?? TimeSpan.FromSeconds(15);
                retryAt=now+TimeSpan.FromTicks(Math.Min(Math.Max(TimeSpan.TicksPerSecond,delay.Ticks),(DateTimeOffset.MaxValue-now).Ticks));
            }
            throw new SpotifyTrialException((int)result.StatusCode switch
            {
                400 or 401 => SpotifyTrialProblem.InvalidGrant, 403 => SpotifyTrialProblem.ApiAccessDenied,
                404 => SpotifyTrialProblem.DeviceMissing, 429 => SpotifyTrialProblem.RateLimited,
                >=500 => SpotifyTrialProblem.Network, _ => SpotifyTrialProblem.InvalidResponse
            });
        }
    }

    private static async Task<JsonDocument> ReadAsync(HttpResponseMessage response,CancellationToken ct)
    {
        const int limit=256*1024;
        if (response.StatusCode!=HttpStatusCode.OK || response.Content.Headers.ContentLength>limit)
            throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
        await using var stream=await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false);
        using var bytes=new MemoryStream();
        byte[] buffer=new byte[8192];
        while (true)
        {
            int n=await stream.ReadAsync(buffer.AsMemory(),ct).ConfigureAwait(false);
            if(n==0)break;
            if(bytes.Length+n>limit)throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
            bytes.Write(buffer,0,n);
        }
        ct.ThrowIfCancellationRequested();
        var doc=JsonDocument.Parse(bytes.ToArray(),new JsonDocumentOptions{MaxDepth=24});
        var seen=new HashSet<string>(StringComparer.Ordinal);
        if(doc.RootElement.ValueKind==JsonValueKind.Object&&doc.RootElement.EnumerateObject().All(x=>seen.Add(x.Name)))return doc;
        doc.Dispose();
        throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse);
    }

    private async Task<T> RunAsync<T>(Func<CancellationToken,Task<T>> op,CancellationToken stop)
    {
        using var linked=CancellationTokenSource.CreateLinkedTokenSource(disconnected.Token,stop);
        await serial.WaitAsync(linked.Token).ConfigureAwait(false);
        try
        {
            var value=await op(linked.Token).ConfigureAwait(false);
            linked.Token.ThrowIfCancellationRequested();
            return value;
        }
        catch (JsonException) { throw new SpotifyTrialException(SpotifyTrialProblem.InvalidResponse); }
        catch (HttpRequestException) { linked.Token.ThrowIfCancellationRequested(); throw new SpotifyTrialException(SpotifyTrialProblem.Network); }
        catch (IOException) { linked.Token.ThrowIfCancellationRequested(); throw new SpotifyTrialException(SpotifyTrialProblem.Network); }
        finally { serial.Release(); }
    }

    private static bool ValidToken(string? v) => v is { Length: >0 and <=8192 } && v.All(c=>c is >= '!' and < '\x7f');
    private static bool Label(string? v)=>v is {Length: >0 and <=512}&&!v.Any(char.IsControl)&&!string.IsNullOrWhiteSpace(v);
    private static bool OfficialCover(string? text)=>text is {Length: >0 and <=2048}&&Uri.TryCreate(text,UriKind.Absolute,out var uri)
        && uri.Scheme==Uri.UriSchemeHttps&&uri.IsDefaultPort&&uri.UserInfo.Length==0&&uri.Fragment.Length==0
        && uri.Host is "i.scdn.co" or "image-cdn-ak.spotifycdn.com";
    private static JsonElement Value(JsonElement parent,string name) => parent.ValueKind==JsonValueKind.Object
        && parent.TryGetProperty(name,out var value) ? value : default;
    private static string? Text(JsonElement parent,string name) => Value(parent,name) is { ValueKind:JsonValueKind.String } v ? v.GetString() : null;
    private static bool Flag(JsonElement parent,string name) => Value(parent,name).ValueKind==JsonValueKind.True;

    public void Dispose()
    {
        if(Interlocked.Exchange(ref disposed,1)!=0)return;
        disconnected.Cancel();
        token=null;
        account=null;
        http.Dispose();
    }
}
#endif
