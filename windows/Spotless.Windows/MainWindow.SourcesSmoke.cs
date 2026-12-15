#if SPOTLESS_MUSIC_SOURCES_SMOKE
using System.Text.Json;
using global::Windows.Storage.Streams;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private async Task RunSourcesSmokeAsync(string root)
    {
        var report = Path.Combine(root,"evidence","music-sources.json");
        Directory.CreateDirectory(Path.GetDirectoryName(report)!);
        var independentFailures = new List<string>();
        async Task<object?> RunIndependent(string name,Func<Task<object>> run)
        {
            try { return await run(); }
            catch (Exception e)
            {
                independentFailures.Add(name);
                return new { error=e.GetType().Name, detail=e.Message };
            }
        }
        try
        {
            _ = await _ready.Task.WaitAsync(TimeSpan.FromSeconds(20));
            int audioRenderEndpoints;
            try
            {
                string selector = global::Windows.Media.Devices.MediaDevice.GetAudioRenderSelector();
                var endpoints = await global::Windows.Devices.Enumeration.DeviceInformation.FindAllAsync(selector);
                audioRenderEndpoints = endpoints.Count(x=>x.IsEnabled);
            }
            catch { audioRenderEndpoints = -1; }
            Navigate("sources");
            await Task.Delay(250);
            foreach (var source in new[] {"Locallibrary","Navidrome","Jamendo","YouTube"})
            {
                var button = FindUi(Shell, "SpotlessSource"+source);
                RequireUi(button is Button && button.ActualHeight >= 30, source + " missing from the sources page.");
            }
            var nativeWidths=new List<double>();
            foreach(var width in new[]{480,720,1035,1400})
            {
                AppWindow.Resize(new global::Windows.Graphics.SizeInt32(width, 650));
                await Task.Delay(200);
                RequireUi(VisibleUi<ScrollViewer>(Shell).Any(s=>s.ExtentHeight>0), "Sources scroll surface was unreachable.");
                foreach(var id in new[]{"SpotlessSourceNavidrome","SpotlessSourceJamendo","SpotlessSourceYouTube"})
                {
                    var control=FindUi(Shell,id);
                    RequireUi(control is Button && control.ActualWidth>=52 && control.ActualHeight>=30,
                        id+" did not retain a reachable button.");
                }
                nativeWidths.Add(Shell.ActualWidth);
            }
            Navigate("navidrome");
            await Task.Delay(120);
            RequireUi(VisibleUi<TextBlock>(Shell).Any(t=>t.Text.Contains("Navidrome", StringComparison.OrdinalIgnoreCase)),
                "Navidrome page not rendered.");
            Navigate("jamendo");
            await Task.Delay(120);
            RequireUi(VisibleUi<TextBlock>(Shell).Any(t=>t.Text.Contains("Jamendo", StringComparison.OrdinalIgnoreCase)),
                "Jamendo page not rendered.");
            Navigate("spotify");
            RequireUi(_screen=="sources" && !CanConnectSpotify, "Spotify is reachable in a separate music-source build.");

            var queueAtStart = JsonSerializer.Serialize(_queue.Snapshot());
            var bytes = new byte[44+64000]; // 2 seconds / 16kHz / mono / PCM16.
            using (var fixture = new MemoryStream(bytes))
            using (var w = new BinaryWriter(fixture))
            {
                w.Write("RIFF"u8); w.Write(bytes.Length-8); w.Write("WAVEfmt "u8); w.Write(16);
                w.Write((short)1); w.Write((short)1); w.Write(16000); w.Write(32000);
                w.Write((short)2); w.Write((short)16); w.Write("data"u8); w.Write(64000);
                for (int frame=0;frame<32000;++frame) w.Write((short)(5000*Math.Sin(2*Math.PI*330*frame/16000)));
            }
            var demoFlac = Directory.EnumerateFiles(_demoPath,"*.flac",SearchOption.AllDirectories).First();
            var sample = await File.ReadAllBytesAsync(demoFlac);
            var navidrome = await RunIndependent("Navidrome",()=>RunNavidromeSourceSmokeAsync(sample));
            string sourceMime = "";
            using (var inspect = new MemoryStream(sample,writable:false).AsRandomAccessStream())
            {
                var media = await global::Windows.Media.MediaProperties.MediaEncodingProfile.CreateFromStreamAsync(inspect);
                sourceMime = media?.Audio?.Subtype ?? "";
                RequireUi(string.Equals(sourceMime,"FLAC",StringComparison.OrdinalIgnoreCase),"WinRT did not recognize the original source as FLAC.");
            }
            // Jamendo entry uses the same buffered memory stream adapter.
            var buffer = new MemoryStream(sample,writable:false).AsRandomAccessStream();
            await PlayExternalAudioAsync(buffer,"audio/flac","Original FLAC test","Fixture","Jamendo");
            RequireUi(_sourcePlayer?.Audio is not null, "External source did not create its isolated controls.");
            var decoder = _sourcePlayer!.Audio;
            // Hosted Windows may have no audio endpoint. Record the actual result;
            // never treat a format error, lack of hardware or fixture as a live pass.
            var opened = decoder.Duration > TimeSpan.Zero && decoder.Error.Length==0;
            RequireUi(string.IsNullOrEmpty(_audio.Path)&&!_audio.IsPlaying,"Local transport was not stopped.");
            if (opened)
            {
                decoder.Pause();
                if (decoder.CanSeek) decoder.Seek(TimeSpan.FromSeconds(1));
                await Task.Delay(180);
                RequireUi(!decoder.WantsPlay,"Transport did not retain pause intent.");
            }
            var format=decoder.Format;
            var seconds=decoder.Duration.TotalSeconds;
            var error=decoder.Error;
            StopExternalAudio();
            RequireUi(_sourcePlayer is null, "The isolated source player did not close.");
            RequireUi(queueAtStart==JsonSerializer.Serialize(_queue.Snapshot()),"The local queue changed during external playback.");
            int rapidWindows=0;
            for (int index=0; index<24; index++)
            {
                var memory = new InMemoryRandomAccessStream();
                using (var writer = new DataWriter(memory))
                {
                    writer.WriteBytes(bytes);
                    await writer.StoreAsync();
                    writer.DetachStream();
                }
                memory.Seek(0);
                var pending=PlayExternalAudioAsync(memory,"audio/wav","Interruption fixture","Fixture","Jamendo");
                StopExternalAudio();
                RequireUi(!await pending, "A dismissed source unexpectedly reported success.");
                RequireUi(_sourcePlayer is null, "An interrupted source resurrected.");
                rapidWindows++;
            }
            bool pausedNextRejected;
            bool failedNewSourceRetainedPriorControls;
            {
                var initial = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
                var releaseMove = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
                var shortWait = new MemoryStream(bytes,writable:false).AsRandomAccessStream();
                var pendingSource = PlayExternalAudioAsync(shortWait,"audio/wav","Playback ownership","Fixture","Jamendo",
                    move: async _ =>
                    {
                        initial.TrySetResult(IsExternalAudioMoveCurrent("Jamendo"));
                        await releaseMove.Task;
                        return IsExternalAudioMoveCurrent("Jamendo");
                    });
                RequireUi(_sourcePlayer is { Audio.IsLoading:true, VerifyMoveRequest:not null },"External intent was not pending.");
                var prior = _sourcePlayer!;
                long manual = ClaimExternalAudioIntent();
                RequireUi(!await prior.VerifyMoveRequest!(false),"Old automatic advance overtook a newer manual request.");
                RestorePriorSourceControls(manual,prior);
                var move = prior.VerifyMoveRequest!(false);
                failedNewSourceRetainedPriorControls=initial.Task.IsCompletedSuccessfully && initial.Task.Result;
                RequireUi(failedNewSourceRetainedPriorControls,"Failed replacement disabled the older player's controls.");
                prior.Audio.Pause();
                RequireUi(!IsExternalAudioMoveCurrent("Jamendo"),"A pause did not invalidate pending Next.");
                releaseMove.TrySetResult(true);
                pausedNextRejected=!await move;
                RequireUi(pausedNextRejected,"A delayed Next ignored pause ownership.");
                StopExternalAudio();
                await pendingSource;
            }
            var jamendoControls = await RunIndependent("Jamendo",()=>RunJamendoControlSmokeAsync(demoFlac,sample));
            var youtube = await RunIndependent("YouTube",ProbeYouTubeAsync);
            var evidence = new { nativePages=3, nativeWidths, spotifyAbsent=true, windowOpened=true, decoderOpened=opened,
                decoderFormat=format, durationSeconds=seconds, decoderError=error, rapidWindows, sourceMime, navidrome, jamendoControls, youtube,
                audioRenderEndpoints, independentFailures, pausedNextRejected, failedNewSourceRetainedPriorControls, actualHardwarePlaybackVerified=false, liveAccountVerified=false };
            await File.WriteAllTextAsync(report,JsonSerializer.Serialize(evidence));
            await SaveAsync();
            Environment.Exit(independentFailures.Count==0 ? 0 : 1);
        }
        catch (Exception e)
        {
            await File.WriteAllTextAsync(report,JsonSerializer.Serialize(new {error=e.ToString()}));
            Environment.Exit(1);
        }
    }
}
#endif
