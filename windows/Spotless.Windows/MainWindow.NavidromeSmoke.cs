#if SPOTLESS_MUSIC_SOURCES_SMOKE
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Automation.Provider;
using Microsoft.UI.Xaml.Controls;
using Spotless.Windows.Playback;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Exercise the actual buttons, client, private file handoff and close path.
    // No real server, persisted identity, external network or Spotify data.
    private async Task<object> RunNavidromeSourceSmokeAsync(byte[] sample)
    {
        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(55));
        using var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start(1);
        string address = $"http://127.0.0.1:{((IPEndPoint)listener.LocalEndpoint).Port}/music";
        string key = "nds_" + Guid.NewGuid().ToString("N")[..22];
        const string query = "நிலா · राग + A&B";
        var row = new { id = "fixture-1", title = query, artist = "Fixture", suffix = "flac", size = sample.Length };
        var page = JsonSerializer.SerializeToUtf8Bytes(new Dictionary<string, object>
        {
            ["subsonic-response"] = new { status = "ok", searchResult3 = new { song = new[] { row } } }
        });
        string queue = JsonSerializer.Serialize(_queue.Snapshot());

        async Task Until(Func<bool> ready, string detail, int seconds = 6)
        {
            long expires = Environment.TickCount64 + seconds * 1000;
            while (!ready() && Environment.TickCount64 < expires) await Task.Delay(25, deadline.Token);
            RequireUi(ready(), "Navidrome: " + detail);
        }

        async Task Click(string id)
        {
            await Until(() => FindUi(Shell, id) is Button { IsLoaded: true, IsEnabled: true }, id + " is unavailable.");
            var peer = FrameworkElementAutomationPeer.CreatePeerForElement((Button)FindUi(Shell, id)!);
            if (peer?.GetPattern(PatternInterface.Invoke) is not IInvokeProvider invoke)
                throw new InvalidOperationException("Navidrome: cannot invoke " + id);
            invoke.Invoke();
        }

        async Task Reply(string? expectedQuery, bool supersede = false)
        {
            using var turn = CancellationTokenSource.CreateLinkedTokenSource(deadline.Token);
            turn.CancelAfter(TimeSpan.FromSeconds(8));
            var token = turn.Token;
            using var peer = await listener.AcceptTcpClientAsync(token);
            await using var stream = peer.GetStream();
            using var reader = new StreamReader(stream, Encoding.ASCII, false, 4096, true);
            string action = expectedQuery == null ? "stream" : "search3";
            RequireUi(await reader.ReadLineAsync(token) == $"POST /music/rest/{action} HTTP/1.1",
                "Navidrome used a non-local path, query credential or wrong method.");
            int length = 0;
            while (await reader.ReadLineAsync(token) is { Length: > 0 } header)
            {
                RequireUi(!header.Contains(key, StringComparison.Ordinal), "Navidrome leaked a key into a header.");
                if (header.StartsWith("Content-Length:", StringComparison.OrdinalIgnoreCase))
                    length = int.Parse(header.Split(':')[1]);
            }
            RequireUi(length is > 0 and <= 8192, "Navidrome form length invalid.");
            var body = new char[length];
            RequireUi(await reader.ReadBlockAsync(body.AsMemory(), token) == length, "Navidrome form was incomplete.");
            var form = new string(body).Split('&').Select(item => item.Split('=', 2))
                .ToDictionary(item => item[0], item => WebUtility.UrlDecode(item[1]));
            RequireUi(form["apiKey"] == key && (expectedQuery != null ? form["query"] == expectedQuery :
                form["id"] == row.id && form["format"] == "raw"), "Navidrome sent the wrong request.");
            if (supersede)
            {
                RequireUi(_navPlay != null, "Navidrome attempted a stream without an active selection.");
                ClaimExternalAudioIntent(); // A different source won before a late reply.
            }
            byte[] data = expectedQuery == null ? sample : page;
            string type = expectedQuery == null ? "audio/flac" : "application/json";
            var head = $"HTTP/1.1 200 OK\r\nConnection: close\r\nContent-Type: {type}\r\nContent-Length: {data.Length}\r\n\r\n";
            await stream.WriteAsync(Encoding.ASCII.GetBytes(head), token);
            await stream.WriteAsync(data, token);
        }

        try
        {
            Navigate("navidrome");
            await Until(() => FindUi(Shell, "NavidromeAddress") is TextBox { IsLoaded: true }, "address missing.");
            ((TextBox)FindUi(Shell, "NavidromeAddress")!).Text = address;
            await Until(() => _navAddress == address, "server address wasn't applied.");
            var password = (PasswordBox)FindUi(Shell, "NavidromeKey")!;
            password.Password = key;
            await Click("NavidromeConnect");
            await Reply("");
            await Until(() => FindUi(Shell, "NavidromeSearch") is TextBox { IsLoaded: true }, "library not opened.");
            RequireUi(password.Password == "" && _navSession != null, "Navidrome retained a key in the form.");
            ((TextBox)FindUi(Shell, "NavidromeSearch")!).Text = query;
            await Click("NavidromeSubmit");
            await Reply(query);
            await Until(() => _navBrowse == null && _navResults?.Query == query, "Unicode query was lost.");
            await Click("NavidromePlay0");
            await Reply(null, supersede: true);
            await Until(() => _navPlay == null, "late playback did not finish.");
            RequireUi(_sourcePlayer == null && _navSelection == null, "Superseded audio started after a source switch.");

            await Click("NavidromePlay0");
            await Reply(null);
            await Until(() => IsExternalAudioActive(NavProvider), "full-file handoff failed.");
            var decoder = _sourcePlayer!.Audio;
            string lease = decoder.Path;
            RequireUi(ExternalAudioWindow.IsNavidromeLease(lease), "A server path or URL reached the player.");
            RequireUi((await File.ReadAllBytesAsync(lease, deadline.Token)).SequenceEqual(sample),
                "Navidrome changed the original audio.");
            await Until(() => !decoder.IsLoading, "decoder did not resolve.", 23);
            bool opened = decoder.IsOpen && decoder.Error.Length == 0;
            var seconds = decoder.Duration.TotalSeconds;
            var decoderError = decoder.Error;
            if (opened) decoder.Pause();
            RequireUi(!_audio.IsPlaying && _audio.Path.Length == 0, "Another player was left active.");
            Activate();
            await Click("NavidromeDisconnect");
            await Until(() => _navSession == null && _navResults == null && _sourcePlayer == null &&
                FindUi(Shell, "NavidromeKey") is PasswordBox { IsLoaded: true, Password: "" },
                "disconnect did not clear the form, account and player.");
            await Until(() => !File.Exists(lease), "disconnect left a private audio buffer behind.");
            RequireUi(queue == JsonSerializer.Serialize(_queue.Snapshot()), "Navidrome changed the local queue.");
            var decodedOriginal = await DecodeNavidromeLeaseAsync(sample);
            return new { loopbackOnly = true, nativeConnect = true, unicodeSearch = true, stalePlayIgnored = true,
                originalBytes = sample.Length, decoderOpened = opened, durationSeconds = seconds, decoderError, decodedOriginal,
                disconnected = true, bufferDeleted = true, localQueuePreserved = true };
        }
        finally
        {
            CloseNavidrome();
            Navigate("sources");
        }
    }
}
#endif
