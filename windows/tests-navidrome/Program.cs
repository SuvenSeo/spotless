using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.Json;
using Spotless.Core.Sources;

var key = "nds_" + new string('X', 22);
var checks = 0;
void Check(bool ok, string label)
{
    checks++;
    if (!ok) throw new InvalidOperationException("Failed: " + label);
}

async Task Reject(NavidromeIssue issue, Func<Task> work)
{
    try { await work(); }
    catch (NavidromeError e)
    {
        Check(e.Issue == issue, "expected " + issue + ", received " + e.Issue);
        Check(!e.ToString().Contains(key, StringComparison.Ordinal), "no credential echo");
        return;
    }
    throw new InvalidOperationException("Expected rejection " + issue);
}

var root = new DirectoryInfo(AppContext.BaseDirectory);
while (root != null && !Directory.Exists(Path.Combine(root.FullName, "Spotless.Windows", "Assets", "Demo"))) root = root.Parent;
if (root == null) throw new DirectoryNotFoundException("Run from the Spotless source tree.");
string demo = Path.Combine(root.FullName, "Spotless.Windows", "Assets", "Demo");
string original = Path.Combine(demo, "ocean", "Blue Hour.flac");
var file = await File.ReadAllBytesAsync(original);
var cover = await File.ReadAllBytesAsync(Path.Combine(demo, "ocean", "cover.jpg"));
Check(file.Length > 50_000 && file.AsSpan(0, 4).SequenceEqual("fLaC"u8), "real FLAC fixture");
foreach (var address in new[] { "http://server.invalid", "http://127.0.0.1.example.com", "ftp://localhost",
    "https://fake@invalid", "https://invalid/path?x=1", "https://invalid/path#frag", "http://localhost/%2f",
    "https://server.invalid/../path", "https://invalid/rest/", @"https://server.invalid\wrong", "https://localhost:0", "" })
    await Reject(NavidromeIssue.Address, () => { using var _ = new NavidromeSession(address, key); return Task.CompletedTask; });
foreach (var bad in new[] { "", "test", key + "x", "nds_" + new string('.', 22), "nds_" + new string('a', 21) })
    await Reject(NavidromeIssue.Key, () => { using var _ = new NavidromeSession("https://server.invalid", bad); return Task.CompletedTask; });
foreach (var address in new[] { "http://localhost:4533", "http://127.0.0.1/music", "http://[::1]:4533",
    "https://music.example.com/collection-2/path_3/" })
{
    using var probe = new NavidromeSession(address, key);
    Check(probe.Host.Length > 2, "approved endpoint shape");
}

using var listener = new TcpListener(IPAddress.Loopback, 0);
listener.Start();
var baseUrl = $"http://127.0.0.1:{((IPEndPoint)listener.LocalEndpoint).Port}/music";
using var client = new NavidromeSession(baseUrl, key);
byte[] Response(object body) => JsonSerializer.SerializeToUtf8Bytes(new Dictionary<string, object> { ["subsonic-response"] = body });
byte[] Page(object[] rows) => Response(new { status = "ok", searchResult3 = new { song = rows } });
var audioId = "../object?id=1&apiKey=should-not-send";
var first = new { id = audioId, title = "நிலா · राग", artist = "Test & Test", album = "Case",
    duration = 26, suffix = "FLAC", size = file.Length, coverArt = "al-no-path", path = "../untrusted.flac" };
using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(45));

async Task<Dictionary<string, string>> Serve(string action, byte[] payload, string mime = "application/json",
    int status = 200, string extra = "", long? length = null)
{
    using var connection = await listener.AcceptTcpClientAsync(deadline.Token);
    await using var io = connection.GetStream();
    using var reader = new StreamReader(io, Encoding.ASCII, false, 8192, true);
    string? firstLine = await reader.ReadLineAsync(deadline.Token);
    Check(firstLine == $"POST /music/rest/{action} HTTP/1.1", "no query string on " + action);
    int bytes = 0;
    while (await reader.ReadLineAsync(deadline.Token) is { Length: > 0 } line)
    {
        Check(!line.Contains(key, StringComparison.Ordinal), "no key in headers");
        if (line.StartsWith("Content-Length:", StringComparison.OrdinalIgnoreCase))
            bytes = int.Parse(line.Split(':')[1]);
    }
    Check(bytes is > 0 and < 8192, "bounded form");
    var body = new char[bytes];
    Check(await reader.ReadBlockAsync(body.AsMemory(), deadline.Token) == bytes, "complete form");
    var parameters = new string(body).Split('&').Select(k => k.Split('=',2))
        .ToDictionary(k => k[0], k => WebUtility.UrlDecode(k[1]), StringComparer.Ordinal);
    Check(parameters["apiKey"] == key && parameters["f"] == "json" && parameters["c"] == "Spotless" &&
          parameters["v"] == "1.16.1" && !parameters.Keys.Any(k => k is "u" or "p" or "t" or "s"), "API key auth only");
    var headers = $"HTTP/1.1 {status} Test\r\nConnection: close\r\nContent-Type: {mime}\r\nContent-Length: {length ?? payload.Length}\r\n{extra}\r\n";
    await io.WriteAsync(Encoding.ASCII.GetBytes(headers), deadline.Token);
    if (payload.Length > 0) await io.WriteAsync(payload, deadline.Token);
    return parameters;
}

var query = "தமிழ் / हिंदी + A&B";
var rows = Enumerable.Range(0, 25).Select(i => (object)(first with { id = i == 0 ? first.id : $"s{i}" })).ToArray();
var task = Serve("search3", Page(rows));
var page = await client.SearchAsync(query, 0);
var form = await task;
Check(form["query"] == query && form["songOffset"] == "0" && form["songCount"] == "25", "Unicode search survived");
Check(page.Songs.Count == 24 && page.NextOffset == 24 && page.Songs[0].Title == first.title, "next page and title");
var song = page.Songs[0];
Check(song.Seconds == 26 && song.Supported && song.HasArt, "native playable original");
task = Serve("search3", Page([first with { suffix = "ogg" }]));
var next = await client.SearchAsync(query, 24);
Check((await task)["songOffset"] == "24" && next.NextOffset == null && !next.Songs[0].Supported, "last page");
await Reject(NavidromeIssue.Format, () => client.BufferAsync(next.Songs[0]));
task = Serve("getCoverArt", cover, "image/jpeg");
var artwork = await client.CoverAsync(song);
Check((await task)["id"] == first.coverArt && artwork != null && cover.SequenceEqual(artwork), "bounded same-origin artwork");

task = Serve("stream", file, "audio/flac");
using (var buffered = await client.BufferAsync(song))
{
    var request = await task;
    Check(request["id"] == audioId && request["format"] == "raw" && !request.ContainsKey("maxBitRate"), "original, no downsample");
    var path = buffered.TransferOwnership();
    try
    {
        Check(Path.GetDirectoryName(path) == Path.Combine(Path.GetTempPath(), "Spotless-Navidrome") &&
              Guid.TryParseExact(Path.GetFileNameWithoutExtension(path), "N", out _) &&
              Path.GetExtension(path) == ".flac", "private random file");
        Check(SHA256.HashData(file).SequenceEqual(SHA256.HashData(await File.ReadAllBytesAsync(path))), "full song byte equality");
    }
    finally { File.Delete(path); }
}

using (var second = new NavidromeSession(baseUrl, key))
    await Reject(NavidromeIssue.Key, () => second.BufferAsync(song));
var directory = Path.Combine(Path.GetTempPath(), "Spotless-Navidrome");
var prior = Directory.GetFiles(directory).ToHashSet(StringComparer.Ordinal);
task = Serve("stream", file, "audio/flac");
using (var unclaimed = await client.BufferAsync(song)) { await task; }
Check(prior.SetEquals(Directory.GetFiles(directory)), "abandoned file released");
task = Serve("stream", new byte[128], "audio/flac", length: file.Length);
await Reject(NavidromeIssue.Format, () => client.BufferAsync(song));
await task;
task = Serve("stream", file[..8192], "audio/flac", length: file.Length);
await Reject(NavidromeIssue.Network, () => client.BufferAsync(song));
await task;
Check(prior.SetEquals(Directory.GetFiles(directory)), "truncated stream released");
task = Serve("stream", file[..44], "text/html");
await Reject(NavidromeIssue.Format, () => client.BufferAsync(song));
await task;
task = Serve("stream", file[..44], "audio/flac");
await Reject(NavidromeIssue.Response, () => client.BufferAsync(song));
await task;
task = Serve("stream", Response(new { status = "failed", error = new { code=70, message=key } }));
await Reject(NavidromeIssue.Missing, () => client.BufferAsync(song));
await task;
task = Serve("search3", Page([first with { size=600*1024*1024 }]));
var huge = await client.SearchAsync("", 0);
await task;
await Reject(NavidromeIssue.Large, () => client.BufferAsync(huge.Songs[0]));
task = Serve("search3", []);
await Reject(NavidromeIssue.Response, () => client.SearchAsync("", 0));
await task;
task = Serve("search3", [], length: 4_000_000);
await Reject(NavidromeIssue.Response, () => client.SearchAsync("", 0));
await task;
foreach (var (http, issue) in new[] { (307, NavidromeIssue.Redirect), (302, NavidromeIssue.Redirect),
    (403, NavidromeIssue.Access), (429, NavidromeIssue.Busy), (503, NavidromeIssue.Busy), (500, NavidromeIssue.Network) })
{
    task = Serve("search3", [], status: http, extra: "Location: " + baseUrl + "/not-allowed\r\n");
    await Reject(issue, () => client.SearchAsync("", 0)); await task;
}
using (var cancel = new CancellationTokenSource())
{
    var inFlight = client.BufferAsync(song, cancel.Token);
    using var hanging = await listener.AcceptTcpClientAsync(deadline.Token);
    cancel.Cancel();
    try { using var _ = await inFlight; throw new InvalidOperationException("Cancellation ignored"); }
    catch (OperationCanceledException) { Check(true, "cancelled pending track"); }
}
task = Serve("search3", Response(new { status = "failed", error = new { code = 44, message = key } }));
await Reject(NavidromeIssue.Key, () => client.SearchAsync("", 0));
await task;
await Reject(NavidromeIssue.Key, () => client.SearchAsync("", 0));
Check(!listener.Pending(), "do not retry a refused key");
Console.WriteLine($"PASS {checks} Navidrome original, security, pagination and recovery checks; no external service contacted.");
