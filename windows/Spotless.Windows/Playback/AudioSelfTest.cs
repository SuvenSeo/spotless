using System.Diagnostics;
using System.Text.Json;
using Microsoft.UI.Dispatching;
using Spotless.Core;
using global::Windows.Devices.Enumeration;
using global::Windows.Media.Core;
using global::Windows.Media.Devices;
using global::Windows.Media.MediaProperties;
using global::Windows.Media.Transcoding;
using global::Windows.Storage;
using static Spotless.Windows.Playback.PlaybackChecks;

namespace Spotless.Windows.Playback;

/// <summary>
/// Explicit QA entry point, never run during ordinary launch. Requires the
/// generated tone.wav/tone.flac pair in the supplied local directory. No
/// library access, no configured account, and no normal user settings.
/// </summary>
public static class AudioSelfTest
{
    public static async Task<string> RunAsync(string fixturesDirectory)
    {
        var dispatcher = DispatcherQueue.GetForCurrentThread()
            ?? throw new InvalidOperationException("Run audio tests on the WinUI dispatcher.");
        var wav = Path.Combine(fixturesDirectory, "tone.wav");
        var flac = Path.Combine(fixturesDirectory, "tone.flac");
        Require(LocalFiles.TryFile(wav, out _, 2_000_000) && LocalFiles.TryFile(flac, out _, 2_000_000),
            "Missing generated local WAV/FLAC fixtures.");

        var intentIterations = CheckIntents();
        var reference = AnalyzeTone(await File.ReadAllBytesAsync(wav));
        var prefix = new byte[4];
        await using (var input = File.OpenRead(flac)) await input.ReadExactlyAsync(prefix);
        Require(prefix.AsSpan().SequenceEqual("fLaC"u8), "The FLAC fixture does not contain native FLAC.");
        var flacDuration = await OpenFileSourceAsync(flac);
        var wavDuration = await OpenFileSourceAsync(wav);
        var output = await DecodeFlacAsync(flac);
        Require(dispatcher.HasThreadAccess, "WinUI synchronization context missing.");
        var endpoint = await HasRenderEndpointAsync();
        var changes = 0;
        var ends = 0;
        var onUi = true;
        var systemControls = false;
        var source = "";
        using var engine = new AudioEngine();
        engine.Changed += () =>
        {
            changes++;
            onUi &= dispatcher.HasThreadAccess;
        };
        engine.Ended += () =>
        {
            ends++;
            onUi &= dispatcher.HasThreadAccess;
        };

        // These exercise the actual engine even when a hosted runner cannot
        // render audio. Every wait has a bound; no media errors are accepted.
        engine.Volume = 1.5;
        Require(engine.Volume == 1, "Invalid high volume.");
        engine.Volume = -1;
        engine.Volume = double.NaN;
        Require(engine.Volume == 0, "Invalid low/NaN volume.");
        await engine.LoadAsync("https://example.invalid/tone.flac");
        Require(engine.Error.Length != 0 && !engine.IsPlaying && ends == 0, "Network source was not rejected.");
        await engine.LoadAsync(Path.Combine(fixturesDirectory, Guid.NewGuid().ToString("N") + ".flac"));
        Require(engine.Error.Length != 0 && !engine.IsLoading && ends == 0, "Missing file not rejected.");

        var superseded = new List<Task>();
        for (var i = 0; i < 48; i++)
        {
            superseded.Add(engine.LoadAsync(i % 2 == 0 ? wav : flac));
            engine.Pause();
            engine.Seek(TimeSpan.FromSeconds(1));
        }
        engine.Stop();
        await Task.WhenAll(superseded).WaitAsync(TimeSpan.FromSeconds(5));
        await Task.Delay(80);
        Require(engine.Path.Length == 0 && !engine.WantsPlay && !engine.IsPlaying &&
            !engine.IsLoading && engine.Error.Length == 0 && ends == 0, "A superseded load revived.");

        if (endpoint)
        {
            var open = engine.LoadAsync(flac, play: true, title: "Reference tone", artist: "Spotless QA");
            engine.Pause();
            engine.Seek(TimeSpan.FromMilliseconds(500));
            engine.Seek(TimeSpan.FromSeconds(1));
            await open.WaitAsync(TimeSpan.FromSeconds(25));
            await UntilAsync(engine, () => !engine.IsLoading && engine.CanSeek &&
                Math.Abs((engine.Position - TimeSpan.FromSeconds(1)).TotalMilliseconds) < 200, "deferred seek");
            Require(!engine.IsPlaying && !engine.WantsPlay && engine.Duration.TotalSeconds is > 3.8 and < 4.2,
                "Pause during open failed or duration is incorrect.");
            source = engine.SourceDetails;
            systemControls = engine.HasSystemControls;
            engine.Play();
            await UntilAsync(engine, () => engine.IsPlaying && engine.Position.TotalSeconds > 1.2, "FLAC play");
            engine.Toggle();
            await UntilAsync(engine, () => !engine.IsPlaying && !engine.IsLoading, "pause");
            var pausePosition = engine.Position;
            await Task.Delay(240);
            Require(Math.Abs((engine.Position - pausePosition).TotalMilliseconds) < 120,
                "Position kept advancing after Pause.");
            engine.Seek(TimeSpan.Zero);
            await UntilAsync(engine, () => engine.Position.TotalSeconds < 0.15, "rewind");
            engine.Toggle();
            await UntilAsync(engine, () => engine.IsPlaying && engine.Position.TotalSeconds > 0.12, "resume");

            // Replace a playing decoder, including two occurrences of the same path.
            var obsolete = engine.LoadAsync(wav);
            var latest = engine.LoadAsync(wav);
            await Task.WhenAll(obsolete, latest).WaitAsync(TimeSpan.FromSeconds(25));
            await UntilAsync(engine, () => engine.IsPlaying && engine.Path == wav &&
                engine.Position.TotalSeconds > 0.12, "WAV next");
            Require(ends == 0, "A replaced file raised an end event.");
            engine.Seek(TimeSpan.FromSeconds(3.25));
            await UntilAsync(engine, () => ends == 1, "single end");
            Require(!engine.IsPlaying && !engine.WantsPlay, "Unexpected autoplay at end.");
            engine.Play();
            await UntilAsync(engine, () => engine.IsPlaying && engine.Position.TotalSeconds is > 0.1 and < 2,
                "replay after end");
            engine.Stop();
            Require(!engine.IsPlaying && !engine.WantsPlay && engine.Position == TimeSpan.Zero && ends == 1,
                "Stop did not clear playback.");
        }

        var closing = engine.LoadAsync(wav);
        var beforeDispose = changes;
        engine.Dispose();
        await closing.WaitAsync(TimeSpan.FromSeconds(5));
        await Task.Delay(100);
        Require(!engine.IsPlaying && !engine.IsLoading && changes == beforeDispose && onUi,
            "A closed engine emitted late events or left its dispatcher.");
        return JsonSerializer.Serialize(new
        {
            decode = "passed",
            transport = endpoint ? "passed" : "no-audio-device",
            details = new
            {
                intentIterations,
                openedSources = new { flacDuration, wavDuration },
                reference,
                decodedFlac = output,
                exactDecodedPcm = output.PcmSha256 == reference.PcmSha256,
                supersededLoads = superseded.Count,
                changes,
                ends,
                systemControls,
                source
            }
        });
    }

    private static async Task<double?> OpenFileSourceAsync(string path)
    {
        using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(15));
        var file = await StorageFile.GetFileFromPathAsync(path).AsTask(deadline.Token);
        using var source = MediaSource.CreateFromStorageFile(file);
        await source.OpenAsync().AsTask(deadline.Token);
        Require(source.IsOpen, "Windows did not open the local media source.");
        var duration = source.Duration?.TotalSeconds;
        Require(duration is null or (> 3.8 and < 4.2), "Windows reported an unexpected duration.");
        return duration;
    }

    private static async Task<Signal> DecodeFlacAsync(string path)
    {
        // Windows Media Foundation decode, independent of whether a sound card
        // is present. The temporary file is created exclusively and never reused.
        var original = await StorageFile.GetFileFromPathAsync(path);
        var folder = await StorageFolder.GetFolderFromPathAsync(Path.TrimEndingDirectorySeparator(Path.GetTempPath()));
        var target = await folder.CreateFileAsync($"Spotless-QA-{Guid.NewGuid():N}.wav",
            CreationCollisionOption.FailIfExists);
        try
        {
            var transcoder = new MediaTranscoder { HardwareAccelerationEnabled = false };
            var profile = MediaEncodingProfile.CreateWav(AudioEncodingQuality.High);
            profile.Audio = AudioEncodingProperties.CreatePcm(44100, 2, 16);
            using var deadline = new CancellationTokenSource(TimeSpan.FromSeconds(45));
            var prepared = await transcoder.PrepareFileTranscodeAsync(original, target, profile)
                .AsTask(deadline.Token);
            Require(prepared.CanTranscode, $"FLAC decode unavailable: {prepared.FailureReason}.");
            await prepared.TranscodeAsync().AsTask(deadline.Token);
            Require(new FileInfo(target.Path).Length <= 2_000_000, "Unexpected decoded length.");
            return AnalyzeTone(await File.ReadAllBytesAsync(target.Path, deadline.Token));
        }
        finally { await target.DeleteAsync(StorageDeleteOption.PermanentDelete); }
    }

    private static async Task<bool> HasRenderEndpointAsync()
    {
        try
        {
            var devices = await DeviceInformation.FindAllAsync(MediaDevice.GetAudioRenderSelector());
            return devices.Any(d => d.IsEnabled) &&
                !string.IsNullOrEmpty(MediaDevice.GetDefaultAudioRenderId(AudioDeviceRole.Default));
        }
        catch (Exception e) when (e.HResult is unchecked((int)0x80070490)
                                  or unchecked((int)0x80070426) or unchecked((int)0x88890010))
        {
            // No default device, Windows Audio stopped, or AudioClient service absent.
            return false;
        }
    }

    private static async Task UntilAsync(AudioEngine engine, Func<bool> predicate, string stage)
    {
        var clock = Stopwatch.StartNew();
        while (true)
        {
            Require(engine.Error.Length == 0, $"{stage}: {engine.Error}");
            if (predicate()) return;
            if (clock.Elapsed > TimeSpan.FromSeconds(8))
                throw new TimeoutException($"Timed out waiting for {stage}: playing={engine.IsPlaying}, " +
                    $"loading={engine.IsLoading}, position={engine.Position}, duration={engine.Duration}.");
            await Task.Delay(25);
        }
    }
}
