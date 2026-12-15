#if SPOTLESS_MUSIC_SOURCES_SMOKE
using System.Buffers.Binary;
using System.Collections.Concurrent;
using System.Net;
using System.Text;
using System.Text.Json;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Automation.Provider;
using Microsoft.UI.Xaml.Controls;
using Spotless.Core.Jamendo;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private Func<string, JamendoSource>? _jamendoSmokeFactory;

    // A compiler- and CI-gated controls test. Every network response is supplied
    // by the in-process wire below. There is no provider session or real client ID.
    private async Task<object> RunJamendoControlSmokeAsync(string samplePath, byte[] sample)
    {
        RequireUi(_smoke && _jamendo == null, "Jamendo: not an isolated smoke profile.");
        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(80));
        var token = deadline.Token;
        const string query = "தென்றல் / राग + Soul & Élan";
        const string firstName = query + " (Original fixture)";
        const string secondName = "Blue Studio / नीला";
        const string firstId = "2039000001", secondId = "2039000002";
        const string artist = "Generated audio fixture";
        string fakeId = "smoke_" + Guid.NewGuid().ToString("N")[..20];
        var queueAtStart = JsonSerializer.Serialize(_queue.Snapshot());
        var coverPath = Path.Combine(Path.GetDirectoryName(samplePath)!, "cover.jpg");
        byte[] cover = await File.ReadAllBytesAsync(coverPath, token);
        var nextPath = Directory.EnumerateFiles(_demoPath, "*.flac", SearchOption.AllDirectories)
            .First(p => !string.Equals(p, samplePath, StringComparison.OrdinalIgnoreCase));
        byte[] nextAudio = await File.ReadAllBytesAsync(nextPath, token);
        int firstSeconds = Seconds(sample), nextSeconds = Seconds(nextAudio);
        object Row(string id, string title, int seconds, string codec) => new
        {
            id, name = title, artist_name = artist, album_name = "",
            duration = seconds,
            license_ccurl = "https://creativecommons.org/licenses/by-nc-nd/4.0/",
            image = $"https://usercontent.jamendo.com/?type=track&id={id}&width=200",
            audio = $"https://prod-1.storage.jamendo.com/?trackid={id}&format={codec}&from=app-{fakeId}",
            // Must never be used, even when a playable rendition fails.
            audiodownload = "https://off-domain.invalid/download",
            audiodownload_allowed = false
        };
        object Page(string codec) => PageOf(Row(firstId, firstName, firstSeconds, codec), Row(secondId, secondName, nextSeconds, codec));
        static object PageOf(params object[] rows) => new
        {
            headers = new { status = "success", code = 0, results_count = rows.Length },
            results = rows
        };

        var wire = new JamendoSmokeWire(fakeId, firstId, secondId, cover);
        _jamendoSmokeFactory = id => new JamendoSource(id, wire.NewHandler());

        async Task Until(Func<bool> ready, string detail, int seconds = 7)
        {
            long expires = Environment.TickCount64 + (seconds * 1000L);
            while (!ready() && Environment.TickCount64 < expires) await Task.Delay(25, token);
            wire.ThrowIfUnexpected();
            RequireUi(ready(), "Jamendo: " + detail);
        }

        async Task Click(string id, DependencyObject? root = null, bool byName = false)
        {
            Button? Find()
            {
                var surface = root ?? Shell;
                return byName ? VisibleUi<Button>(surface).FirstOrDefault(item => AutomationProperties.GetName(item) == id) :
                    FindUi(surface, id) as Button;
            }
            await Until(() => Find() is {IsLoaded:true, IsEnabled:true}, id + " is unavailable.");
            var button = Find()!;
            var peer = FrameworkElementAutomationPeer.CreatePeerForElement(button);
            if (peer?.GetPattern(PatternInterface.Invoke) is not IInvokeProvider invoke)
                throw new InvalidOperationException("Jamendo: no native Invoke on " + id);
            invoke.Invoke();
        }

        Task Observe(JamendoSmokeStep step) =>
            Until(() => step.Observed.Task.IsCompletedSuccessfully, "The native control did not send its request.");
        string Status() => (FindUi(Shell, "JamendoStatus") as TextBlock)?.Text ?? "";
        Task Problem(JamendoProblem problem) => Until(() => Status() == new JamendoException(problem).Message,
            "The expected " + problem + " state was not surfaced.");
        PasswordBox ClientId() => (PasswordBox)FindUi(Shell, "JamendoClientId")!;
        TextBox Search() => (TextBox)FindUi(Shell, "JamendoSearch")!;
        JamendoSmokeStep Song(string id, string title, int seconds) =>
            wire.Metadata("id", id, "flac", _ => FromJson(PageOf(Row(id,title,seconds,"flac"))));
        JamendoSmokeStep Media(string id, byte[] data) =>
            wire.Storage(id, _ => Task.FromResult(JamendoSmokeWire.Blob(data, "audio/flac")));

        try
        {
            Navigate("sources");
            await Click("SpotlessSourceJamendo");
            await Until(() => ClientId() is {IsLoaded:true, Password:""}, "The app client ID is missing.");
            RequireUi(wire.Requests == 0, "Jamendo contacted its provider before any consent.");

            ClientId().Password = "bad&value";
            await Click("JamendoConnect");
            await Problem(JamendoProblem.ClientId);
            RequireUi(wire.Requests == 0, "Malformed credentials reached the wire.");

            var suspended = wire.Metadata("order", "popularity_week", "mp32", _ => FromJson(new
            {
                headers = new { status = "failed", code = 11, error_message = "Never show " + fakeId },
                results = Array.Empty<object>()
            }));
            var field = ClientId();
            field.Password = fakeId;
            await Click("JamendoConnect");
            await Observe(suspended);
            await Problem(JamendoProblem.Suspended);
            RequireUi(field.Password.Length == 0 && _jamendo == null && !Status().Contains(fakeId, StringComparison.Ordinal),
                "Jamendo retained or exposed credentials after a failed connect.");

            var connection = wire.Metadata("order", "popularity_week", "mp32", _ => FromJson(Page("mp32")));
            field.Password = fakeId;
            await Click("JamendoConnect");
            await Observe(connection);
            await Until(() => Search() is {IsLoaded:true} && _jamendo != null && _jamLoading == null,
                "Connect did not open the library.");
            RequireUi(field.Password.Length == 0, "Jamendo retained client ID in its setup control.");

            var stalled = wire.Metadata("search", "Canceled search", "mp32", async cancel =>
            {
                await Task.Delay(Timeout.InfiniteTimeSpan, cancel);
                throw new InvalidOperationException("Unreachable fixture.");
            });
            Search().Text = "Canceled search";
            await Click("JamendoFind");
            await Observe(stalled);
            await Click("JamendoCancel");
            await Until(() => Status() == "Request canceled." && _jamLoading == null,
                "Cancel did not abort the underlying API request.");
            await stalled.Settled.Task.WaitAsync(token);
            RequireUi(_jamSubmitted == "" && _jamResults?.Tracks.Count == 2,
                "Cancel replaced the last good results.");

            var filtered = wire.Metadata("search", query, "mp32", _ => FromJson(Page("mp32")));
            Search().Text = query;
            await Click("JamendoFind");
            await Observe(filtered);
            await Until(() => _jamLoading == null && _jamSubmitted == query &&
                FindUi(Shell, "JamendoPlay" + firstId) is Button {IsLoaded:true}, "Unicode search did not show the results.");
            await Until(() => FindUi(Shell,"JamendoArt" + firstId) is { } art &&
                VisibleUi<Image>(art).Any(image => image.Source != null), "A bundled cover did not render.");
            var links = VisibleUi<HyperlinkButton>(Shell).Select(x => x.NavigateUri?.AbsoluteUri).ToArray();
            string trackLink = $"https://www.jamendo.com/track/{firstId}";
            const string licenseLink = "https://creativecommons.org/licenses/by-nc-nd/4.0/";
            RequireUi(links.Contains(trackLink) && links.Contains(licenseLink),
                "Jamendo content was missing the license or original recording link.");
            var quality = (ComboBox)FindUi(Shell, "JamendoFormat")!;
            quality.SelectedIndex = 1;
            await Until(() => _jamFormat == JamendoFormat.Flac, "The quality control did not select FLAC.");

            // A transient source connection failure must not create a player,
            // show the client ID or silently choose the format of the result page.
            _ = Song(firstId,firstName,firstSeconds);
            var networkFailure = wire.Storage(firstId, _ => throw new HttpRequestException("Private upstream: " + fakeId));
            await Click("JamendoPlay" + firstId);
            await Observe(networkFailure);
            await Problem(JamendoProblem.Network);
            RequireUi(_sourcePlayer == null && _jamOpening == null && !Status().Contains(fakeId,StringComparison.Ordinal),
                "A failed load opened a player or exposed details.");

            // An exact recording may resolve after another source has won.
            _ = Song(firstId,firstName,firstSeconds);
            var release = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
            var superseded = wire.Storage(firstId, async cancel =>
            {
                await release.Task.WaitAsync(cancel);
                return JamendoSmokeWire.Blob(sample,"audio/flac");
            });
            await Click("JamendoPlay" + firstId);
            await Observe(superseded);
            RequireUi(_jamOpening != null,"The selected recording was not pending.");
            ClaimExternalAudioIntent();
            release.SetResult(true);
            await Until(() => _jamOpening == null, "Superseded playback did not settle.");
            RequireUi(_sourcePlayer == null && _jamIndex == -1, "Late Jamendo audio started after losing its intent.");

            _ = Song(firstId,firstName,firstSeconds);
            _ = Media(firstId,sample);
            await Click("JamendoPlay" + firstId);
            await Until(() => IsExternalAudioActive("Jamendo"), "Verified FLAC did not reach the native transport.");
            var player = _sourcePlayer!;
            var window = (DependencyObject)player.Content;
            await Until(() => VisibleUi<HyperlinkButton>(window).Any(x => x.NavigateUri?.AbsoluteUri == trackLink) &&
                VisibleUi<HyperlinkButton>(window).Any(x => x.NavigateUri?.AbsoluteUri == licenseLink) &&
                VisibleUi<TextBlock>(window).Any(x => x.Text == firstName) &&
                VisibleUi<TextBlock>(window).Any(x => x.Text == artist),
                "Now Playing did not retain the recording and its credits.");
            await Until(() => _jamOpening == null && !player.Audio.IsLoading, "First decoder did not resolve.",23);
            bool opened = player.Audio.IsOpen && player.Audio.Error.Length == 0;
            string decoderError = player.Audio.Error;
            double decodedSeconds = player.Audio.Duration.TotalSeconds;
            bool pauseRetained = false;
            if (opened)
            {
                RequireUi(Math.Abs(decodedSeconds - firstSeconds) <= 2, "Windows reported a truncated recording.");
                await Click("SpotlessSourceToggle", window);
                await Until(() => !player.Audio.WantsPlay, "Native transport ignored Pause.");
                pauseRetained = true;
            }

            // An unavailable next recording remains retryable on the same page.
            _ = Song(secondId,secondName,nextSeconds);
            var unavailable = wire.Storage(secondId, _ => Task.FromResult(new HttpResponseMessage(HttpStatusCode.NotFound)));
            await Click("Next",window,byName:true);
            await Observe(unavailable);
            await Until(() => _jamOpening == null, "Unavailable Next did not settle.");
            RequireUi(ReferenceEquals(_sourcePlayer,player) && _jamIndex == 0,
                "Failed Next replaced the current player or advanced the queue.");
            _ = Song(secondId,secondName,nextSeconds);
            _ = Media(secondId,nextAudio);
            await Click("Next",window,byName:true);
            await Until(() => _sourcePlayer != null && !ReferenceEquals(_sourcePlayer,player) && _jamIndex == 1,
                "Next did not recover after the provider became available.");
            var next = _sourcePlayer!;
            await Until(() => _jamOpening == null && !next.Audio.IsLoading, "Next decoder did not resolve.",23);
            bool nextOpened = next.Audio.IsOpen && next.Audio.Error.Length == 0;
            double nextDecodedSeconds = next.Audio.Duration.TotalSeconds;
            string nextDecoderError = next.Audio.Error;
            if (nextOpened)
            {
                RequireUi(Math.Abs(nextDecodedSeconds - nextSeconds) <= 2, "Next playback was truncated.");
                next.Audio.Pause();
            }

            Activate();
            await Click("JamendoDisconnect");
            await Until(() => _jamendo == null && _jamResults == null && _jamOpening == null && _jamLoading == null &&
                _sourcePlayer == null && ClientId() is {IsLoaded:true, Password:""},
                "Disconnect did not clear the session, native audio and form.");
            RequireUi(_jamQueue.Count == 0 && _jamIndex == -1 && _audio.Path == "" && !_audio.IsPlaying &&
                queueAtStart == JsonSerializer.Serialize(_queue.Snapshot()),
                "The source changed local playback or did not reset its own queue.");
            wire.AssertFinished();

            return new { injectedOnly = true, controlsInvoked = true, suspendedApp = true, unicodeSearch = true,
                cancelRetainedResults = true, creditsVisible = true, decodedCover = true, networkFailureRecovered = true,
                staleAudioIgnored = true, nextRetried = true, disconnected = true, localQueuePreserved = true,
                decoderOpened = opened, decodedSeconds, decoderError, pauseRetained,
                nextDecoderOpened = nextOpened, nextDecodedSeconds, nextDecoderError,
                syntheticAudioBytes = new[] {sample.Length,nextAudio.Length}, requestCount = wire.Requests,
                liveProviderVerified = false, speakersVerified = false };
        }
        finally
        {
            _jamendoSmokeFactory = null;
            StopExternalAudio("Jamendo");
            CloseJamendo();
            Navigate("sources");
        }

        static int Seconds(byte[] file)
        {
            RequireUi(file.Length >= 42 && file.AsSpan().StartsWith("fLaC"u8), "Jamendo: expected original FLAC fixture.");
            ulong info = BinaryPrimitives.ReadUInt64BigEndian(file.AsSpan(18,8));
            return (int)Math.Round((info & 0xfffffffffUL) / (double)(info >> 44));
        }
        static Task<HttpResponseMessage> FromJson(object obj) => Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK)
            {Content = new StringContent(JsonSerializer.Serialize(obj),Encoding.UTF8,"application/json")});
    }

    private sealed class JamendoSmokeStep(string host, string selector, string value, string format,
        Func<CancellationToken,Task<HttpResponseMessage>> response)
    {
        public string Host { get; } = host;
        public string Selector { get; } = selector;
        public string Value { get; } = value;
        public string Format { get; } = format;
        public Func<CancellationToken,Task<HttpResponseMessage>> Response { get; } = response;
        public TaskCompletionSource<bool> Observed { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
        public TaskCompletionSource<bool> Settled { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
    }

    private sealed class JamendoSmokeWire(string fakeId, string firstId, string secondId, byte[] cover)
    {
        private readonly ConcurrentQueue<JamendoSmokeStep> _pending = new();
        private readonly ConcurrentQueue<string> _unexpected = new();
        private int _requests;
        public int Requests => Volatile.Read(ref _requests);
        public HttpMessageHandler NewHandler() => new Handler(this);
        public JamendoSmokeStep Metadata(string selector, string value, string format, Func<CancellationToken,Task<HttpResponseMessage>> reply) =>
            Enqueue(new("api.jamendo.com", selector, value, format, reply));
        public JamendoSmokeStep Storage(string id, Func<CancellationToken,Task<HttpResponseMessage>> reply) =>
            Enqueue(new("prod-1.storage.jamendo.com", "trackid", id, "flac", reply));

        private JamendoSmokeStep Enqueue(JamendoSmokeStep step) { _pending.Enqueue(step); return step; }
        public void ThrowIfUnexpected()
        {
            if (_unexpected.TryPeek(out var detail)) throw new InvalidOperationException("Jamendo fixture: " + detail);
        }
        public void AssertFinished()
        {
            ThrowIfUnexpected();
            RequireUi(_pending.IsEmpty, "Jamendo omitted a required request.");
        }

        private async Task<HttpResponseMessage> Reply(HttpRequestMessage request, CancellationToken token)
        {
            Interlocked.Increment(ref _requests);
            var uri = request.RequestUri;
            if (uri == null || uri.Scheme != "https" || !uri.IsDefaultPort || uri.UserInfo.Length != 0 ||
                request.Method != HttpMethod.Get || request.Headers.Authorization != null ||
                request.Headers.Referrer != null || request.Headers.Contains("Cookie"))
                return Unexpected("Invalid scheme, method or credential header.");
            Dictionary<string,string> query;
            try
            {
                query = uri.Query.TrimStart('?').Split('&',StringSplitOptions.RemoveEmptyEntries)
                    .Select(p => p.Split('=',2)).ToDictionary(p => WebUtility.UrlDecode(p[0]),
                        p => p.Length == 2 ? WebUtility.UrlDecode(p[1]) : "",StringComparer.OrdinalIgnoreCase);
            }
            catch (ArgumentException) { return Unexpected("Duplicate or malformed query parameters."); }

            if (uri.Host == "usercontent.jamendo.com")
            {
                if (!query.TryGetValue("id",out var coverId) || (coverId != firstId && coverId != secondId) ||
                    query.ContainsKey("client_id") || uri.Query.Contains(fakeId,StringComparison.Ordinal))
                    return Unexpected("Artwork request left track scope or revealed a credential.");
                return Blob(cover,"image/jpeg");
            }
            if (!_pending.TryDequeue(out var step)) return Unexpected("An unscheduled metadata or audio request occurred.");
            try
            {
                bool metadata = step.Host == "api.jamendo.com";
                bool common = uri.Host == step.Host &&
                    query.GetValueOrDefault(step.Selector) == step.Value && uri.AbsolutePath == (metadata ? "/v3.0/tracks/" : "/");
                bool correct = metadata
                    ? query.GetValueOrDefault("client_id") == fakeId && query.GetValueOrDefault("audioformat") == step.Format &&
                        query.GetValueOrDefault("type") == "single albumtrack" &&
                        query.GetValueOrDefault("limit") == (step.Selector == "id" ? "1" : "20")
                    : query.GetValueOrDefault("from") == "app-" + fakeId && !query.ContainsKey("client_id") &&
                        query.GetValueOrDefault("format") == step.Format;
                if (!common || !correct) return Unexpected("A request used the wrong provider, scope, identity, recording or codec.");
                step.Observed.TrySetResult(true);
                return await step.Response(token).ConfigureAwait(false);
            }
            finally { step.Settled.TrySetResult(true); }
        }

        private HttpResponseMessage Unexpected(string why)
        {
            _unexpected.Enqueue(why);
            return new HttpResponseMessage(HttpStatusCode.BadRequest);
        }

        public static HttpResponseMessage Blob(byte[] bytes, string mime)
        {
            var content = new ByteArrayContent(bytes);
            content.Headers.ContentType = new(mime);
            return new HttpResponseMessage(HttpStatusCode.OK) { Content = content };
        }

        private sealed class Handler(JamendoSmokeWire service) : HttpMessageHandler
        {
            protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken token) =>
                service.Reply(request, token);
        }
    }
}
#endif
