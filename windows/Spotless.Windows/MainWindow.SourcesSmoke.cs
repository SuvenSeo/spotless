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
            var navidrome = await RunNavidromeSourceSmokeAsync(sample);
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
            for (int index=0; index<8; index++)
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
            var youtube = await ProbeYouTubeAsync();
            var evidence = new { nativePages=3, spotifyAbsent=true, windowOpened=true, decoderOpened=opened,
                decoderFormat=format, durationSeconds=seconds, decoderError=error, rapidWindows, sourceMime, navidrome, youtube,
                audioRenderEndpoints, actualHardwarePlaybackVerified=false, liveAccountVerified=false };
            await File.WriteAllTextAsync(report,JsonSerializer.Serialize(evidence));
            await SaveAsync();
            Environment.Exit(0);
        }
        catch (Exception e)
        {
            await File.WriteAllTextAsync(report,JsonSerializer.Serialize(new {error=e.ToString()}));
            Environment.Exit(1);
        }
    }
}
#endif
