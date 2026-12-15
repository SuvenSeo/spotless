using System.Net;
using System.Text;
using System.Text.Json;
using Spotless.Core.Jamendo;

// No outbound requests or credentials. Exercise the production discovery → refresh →
// stream path using generated metadata and the five original Spotless demo tracks.
int checks = 0;
void Check(bool ok, string reason)
{
    if (!ok) throw new InvalidOperationException(reason);
    checks++;
}
async Task Fails(Func<Task> operation, JamendoProblem problem)
{
    try { await operation(); }
    catch (JamendoException e)
    {
        Check(e.Problem == problem, $"Expected {problem} got {e.Problem}.");
        Check(!e.ToString().Contains("local-check-id") && !e.ToString().Contains("not-a-stream"),"Sensitive response echoed.");
        return;
    }
    throw new InvalidOperationException("Expected a failure, got a success.");
}
static HttpResponseMessage Json(object body) => new(HttpStatusCode.OK)
    { Content = new StringContent(JsonSerializer.Serialize(body),Encoding.UTF8,"application/json") };
static HttpResponseMessage Page(params object[] rows) => Json(new
{
    headers = new { status="success", code=0, results_count=rows.Length },
    results = rows
});
static HttpResponseMessage Blob(byte[] bytes,string type)
{
    var response = new HttpResponseMessage(HttpStatusCode.OK) { Content = new ByteArrayContent(bytes) };
    response.Content.Headers.ContentType = new(type);
    return response;
}
static HttpResponseMessage Redirect(string url)
{
    var r = new HttpResponseMessage(HttpStatusCode.Redirect);
    r.Headers.Location = new Uri(url);
    return r;
}
static object Row(int id=71, int duration=24, string name="Original", string artist="Credited Artist",
    string license="http://creativecommons.org/licenses/by-nc-nd/3.0/", string? audio=null,
    string image="https://usercontent.jamendo.com/?type=track&id=71&width=200",string codec="mp32") => new
{
    id=id.ToString(System.Globalization.CultureInfo.InvariantCulture), name, artist_name=artist, album_name="",
    image, album_image="", license_ccurl=license, duration,
    audio = audio ?? $"https://prod-1.storage.jamendo.com/?trackid={id}&format={codec}&from=app-local-check-id",
    audiodownload_allowed=false, audiodownload="https://example.invalid/not-a-stream",
    shareurl="https://example.invalid/no-untrusted-redirect"
};

const string id = "local-check-id";
string demo = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory,"../../../../Spotless.Windows/Assets/Demo"));
using var manifest = JsonDocument.Parse(File.ReadAllBytes(Path.Combine(demo,"demo.json")));
var tracks = manifest.RootElement.EnumerateArray().Select(t => (
    Bytes: File.ReadAllBytes(Path.Combine(demo,t.GetProperty("path").GetString()!)),
    Seconds: t.GetProperty("seconds").GetInt32(),
    Cover: File.ReadAllBytes(Path.Combine(demo,t.GetProperty("art").GetString()!))
)).ToList();
Check(tracks.Count == 5,"No complete demo fixtures.");
var fixture = tracks[0];
foreach (var row in tracks)
{
    var api = new Sequence();
    using var source = new JamendoSource(id,api);
    api.Add(() => Page(Row(duration:row.Seconds)));
    api.Add(() => Blob(row.Cover,"image/jpeg"));
    api.Add(() => Page(Row(duration:row.Seconds,codec:"flac")));
    api.Add(() => Redirect("https://prod-2.storage.jamendo.com/content/71/file.flac"));
    api.Add(() => Blob(row.Bytes,"audio/flac"));
    var results = await source.SearchAsync("தமிழ் & हिंदी + demo?");
    var song = results.Tracks.Single();
    Check(song.Page.AbsoluteUri == "https://www.jamendo.com/track/71","Creator backlink.");
    Check(song.Artist == "Credited Artist" && song.Album == "","Single metadata.");
    Check(song.LicenseLabel == "CC BY-NC-ND 3.0" && song.License.AbsoluteUri == "https://creativecommons.org/licenses/by-nc-nd/3.0/","License attribution.");
    Check((await source.CoverAsync(song))?.SequenceEqual(row.Cover)==true,"Album image.");
    using var stream = await source.OpenAsync(song,JamendoFormat.Flac);
    Check(stream.Position==0 && stream.CanSeek && stream.Length == row.Bytes.Length,"Not seekable from first sample.");
    Check(stream.GetBuffer().AsSpan(0,(int)stream.Length).SequenceEqual(row.Bytes),"Audio changed.");
    Check(api.Seen.Count==5 && api.Seen[0].Query.Contains("type=single+albumtrack") &&
        api.Seen[0].Query.Contains("search=" + Uri.EscapeDataString("தமிழ் & हिंदी + demo?")),"Search injection.");
    Check(api.Seen[2].Query.Contains("&id=71") && api.Seen[2].Query.Contains("audioformat=flac"),"Refresh by exact ID.");
    Check(api.Seen.All(u => u.Scheme == "https" && u.Host.EndsWith(".jamendo.com") &&
        (u.Host == "api.jamendo.com" || !u.Query.Contains("client_id=")) && !u.AbsolutePath.Contains("download")),"Incorrect endpoint.");
    Check(!JamendoMedia.Matches(row.Bytes.AsSpan(0,row.Bytes.Length-1),JamendoFormat.Flac,song.Duration),"Truncated FLAC.");
    Check(!JamendoMedia.Matches(row.Bytes,JamendoFormat.Flac,song.Duration.Add(TimeSpan.FromSeconds(180))),"Preview length.");
    Check(!JamendoMedia.Matches(row.Bytes,JamendoFormat.Mp3,song.Duration),"FLAC mislabeled as MP3.");
    var damaged = row.Bytes.ToArray(); damaged[^32] ^= 1;
    Check(!JamendoMedia.Matches(damaged,JamendoFormat.Flac,song.Duration),"FLAC frame corruption accepted.");
}

var page = new Sequence();
using (var source = new JamendoSource(id,page))
{
    page.Add(() => Page(Enumerable.Range(0,20).Select(i => i switch
    {
        0 => Row(0),
        1 => Row(i,artist:""),
        2 => Row(i,name:""),
        3 => Row(i,license:"https://creativecommons.org.invalid/licenses/by-sa/3.0/"),
        4 => Row(i,duration:0),
        5 => Row(i,license:"https://creativecommons.org/publicdomain/zero/1.0/"),
        6 => Row(5),
        _ => Row(i)
    }).ToArray()));
    page.Add(() => Page());
    var first = await source.SearchAsync("");
    Check(first.Tracks.Count == 14 && first.Omitted == 6 && first.NextOffset == 20,"Raw cursor or license filtering.");
    Check(first.Tracks[0].LicenseLabel=="CC0 1.0","CC0 support.");
    var end = await source.SearchAsync("",first.NextOffset!.Value);
    Check(end.NextOffset == null && page.Seen[1].Query.Contains("offset=20") &&
        page.Seen[0].Query.Contains("order=popularity_week"),"Empty final page.");
}
foreach (var key in new [] {"", "a", "abc&foo", "a/b+c", new string('z',65)})
    await Fails(() => { using var s = new JamendoSource(key,new Sequence()); return Task.CompletedTask; },JamendoProblem.ClientId);
foreach (var (code,reason) in new [] {(5,JamendoProblem.ClientId),(11,JamendoProblem.Suspended),(6,JamendoProblem.Busy),(1,JamendoProblem.Service)})
{
    var api = new Sequence();
    using var source = new JamendoSource(id,api);
    api.Add(() => Json(new { headers = new { status="failed", code, error_message="local-check-id" }, results=Array.Empty<object>() }));
    await Fails(() => source.SearchAsync("fail"),reason);
    if (code==6)
    {
        await Fails(() => source.SearchAsync("no immediate retry"),JamendoProblem.Busy);
        Check(api.Seen.Count==1,"Ignored cooldown.");
    }
}
foreach (var url in new [] {"http://prod-1.storage.jamendo.com/?trackid=71&format=flac","https://evil.invalid/",
    "https://prod-1.storage.jamendo.com@evil.invalid/?trackid=71&format=flac",
    "https://prod-1.storage.jamendo.com/?trackid=73&format=flac","https://prod-1.storage.jamendo.com/?trackid=71&format=mp32",
    "https://prod-1.storage.jamendo.com/download/track/71/flac/?trackid=71&format=flac",
    "https://prod-1.storage.jamendo.com/?trackid=71&trackid=72&format=flac",
    "https://prod-1.storage.jamendo.com/?trackid=71&format=flac&client_id=local-check-id",
    "https://prod-1.storage.jamendo.com/?trackid=71&format=flac&%74rackid=72",
    "https://prod-1.storage.jamendo.com/?trackid=71&format=flac&f%6Frmat=mp32",
    "https://prod-1.storage.jamendo.com:8443/?trackid=71&format=flac",""})
{
    var api = new Sequence();
    using var source = new JamendoSource(id,api);
    api.Add(() => Page(Row(image:"file:///not-a-stream")));
    api.Add(() => Page(Row(audio:url)));
    var item = (await source.SearchAsync("safe")).Tracks.Single();
    Check(await source.CoverAsync(item)==null,"Untrusted thumbnail.");
    await Fails(() => source.OpenAsync(item,JamendoFormat.Flac),JamendoProblem.Unavailable);
    Check(api.Seen.Count==2,"Untrusted request made.");
}
foreach (var changed in new [] {Row(name:"Different",codec:"flac"),Row(id:72,codec:"flac"),Row(artist:"Other",codec:"flac"),
    Row(duration:23,codec:"flac"), Row(license:"https://creativecommons.org/licenses/by/4.0/",codec:"flac")})
{
    var api = new Sequence();
    using var source = new JamendoSource(id,api);
    api.Add(() => Page(Row()));
    api.Add(() => Page(changed));
    var item = (await source.SearchAsync("original")).Tracks.Single();
    await Fails(() => source.OpenAsync(item,JamendoFormat.Flac),JamendoProblem.Unavailable);
    Check(api.Seen.Count==2,"Changed track played.");
}
foreach (var (response,problem) in new (Func<HttpResponseMessage>,JamendoProblem)[]
{
    (() => new(HttpStatusCode.PartialContent),JamendoProblem.Unavailable),
    (() => new(HttpStatusCode.Forbidden),JamendoProblem.Unavailable),
    (() => new(HttpStatusCode.TooManyRequests),JamendoProblem.Busy),
    (() => Blob("not-a-stream"u8.ToArray(),"text/html"),JamendoProblem.Audio),
    (() => Blob(fixture.Bytes[..33],"audio/flac"),JamendoProblem.Audio),
    (() => Redirect("https://example.invalid/not-a-stream"),JamendoProblem.Protocol),
    (() => Redirect("https://prod-2.storage.jamendo.com/?trackid=72&format=flac"),JamendoProblem.Protocol),
    (() => Redirect("https://prod-2.storage.jamendo.com/?trackid=71&format=mp32"),JamendoProblem.Protocol),
    (() => { var b=Blob(fixture.Bytes,"audio/flac"); b.Content.Headers.ContentDisposition = new("Attachment"); return b; },JamendoProblem.Unavailable),
    (() => { var b=Blob(fixture.Bytes,"audio/flac"); b.Content.Headers.ContentLength=200_000_000; return b; },JamendoProblem.TooLarge),
    (() => { var b=Blob(fixture.Bytes,"audio/flac"); b.Content.Headers.ContentLength=fixture.Bytes.Length+1; return b; },JamendoProblem.Network),
    (() => throw new HttpRequestException("local-check-id not-a-stream"), JamendoProblem.Network)
})
{
    var api = new Sequence();
    using var source = new JamendoSource(id,api);
    api.Add(() => Page(Row()));
    api.Add(() => Page(Row(codec:"flac")));
    api.Add(response);
    var item = (await source.SearchAsync("original")).Tracks.Single();
    await Fails(() => source.OpenAsync(item,JamendoFormat.Flac),problem);
    Check(api.Seen.Count == 3, "Unexpected redirect or fallback.");
}
{
    var api = new Sequence();
    using var source = new JamendoSource(id,api);
    api.Add(() => Redirect("https://example.invalid/"));
    await Fails(() => source.SearchAsync("redirect"), JamendoProblem.Service);
    api.Add(() => Json(new {headers = new {status="success",code=0,results_count=12}, results=Array.Empty<object>()}));
    await Fails(() => source.SearchAsync("partial"), JamendoProblem.Protocol);
    api.Add(() => Blob("[bad"u8.ToArray(),"application/json"));
    await Fails(() => source.SearchAsync("broken"), JamendoProblem.Protocol);
    using var stop = new CancellationTokenSource();
    stop.Cancel();
    try { await source.SearchAsync("canceled",0,stop.Token); throw new InvalidOperationException("Disregarded Cancel."); }
    catch (OperationCanceledException) { Check(api.Seen.Count == 3,"Canceled request sent."); }
}

// Optional generated real-world MP3 and high-rate FLAC fixtures for local validation.
foreach (var path in args)
{
    var api = new Sequence();
    using var source = new JamendoSource(id,api);
    var bytes = File.ReadAllBytes(path);
    bool flac = path.EndsWith(".flac",StringComparison.OrdinalIgnoreCase);
    api.Add(() => Page(Row()));
    api.Add(() => Page(Row(codec:flac ? "flac" : "mp32")));
    api.Add(() => Blob(bytes,flac ? "audio/flac" : "audio/mpeg"));
    var item = (await source.SearchAsync("original")).Tracks.Single();
    using var audio = await source.OpenAsync(item,flac ? JamendoFormat.Flac : JamendoFormat.Mp3);
    Check(audio.GetBuffer().AsSpan(0,(int)audio.Length).SequenceEqual(bytes),"Original stream changed.");
    Check(!JamendoMedia.Matches(bytes.AsSpan(0,bytes.Length/2),flac ? JamendoFormat.Flac : JamendoFormat.Mp3,item.Duration),"Partial media accepted.");
}

Console.WriteLine($"Jamendo: {checks} checks passed on {tracks.Count} complete FLAC fixtures and {args.Length} optional codec fixtures. Injected responses only.");

sealed class Sequence : HttpMessageHandler
{
    public List<Uri> Seen { get; } = new();
    private readonly Queue<Func<HttpResponseMessage>> _next = new();
    public void Add(Func<HttpResponseMessage> response) => _next.Enqueue(response);
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token)
    {
        token.ThrowIfCancellationRequested();
        if (request.Method != HttpMethod.Get || request.Headers.Authorization != null ||
            request.Headers.Contains("Cookie") || request.Headers.Referrer != null)
            throw new Exception("Unexpected credentials or request.");
        Seen.Add(request.RequestUri!);
        if (_next.Count == 0) throw new Exception("Unexpected request.");
        return Task.FromResult(_next.Dequeue()());
    }
}
