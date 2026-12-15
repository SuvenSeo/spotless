using System.Buffers.Binary;
using System.Security.Cryptography;
using System.Text.Json;
using Microsoft.UI.Xaml.Controls;
using Spotless.Core;
using Spotless.Windows.SpotifyOfficial;
using global::Windows.Media.MediaProperties;
using global::Windows.Media.Transcoding;
using global::Windows.Storage;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Test-only QA branch; called only by RunSmokeAsync, never on a normal launch.
    private async Task CheckInstalledPlaybackAsync(string root)
    {
        RequireUi(_smoke && _screen=="home" && !_audio.WantsPlay && !_audio.IsPlaying,
            "Playback checks need the isolated, idle, demo smoke profile.");
        var sampleTracks = _tracks.ToArray();
        var snapshot = _queue.Snapshot();
        var startFavorite = _state.Favorites.ToArray();
        var originalFiles = _state.Files.ToArray();
        var originalFolders = _state.Folders.ToArray();
        var fixtures = Path.Combine(root, "fixtures");
        var flac = Path.Combine(fixtures, "tone.flac");
        var wav = Path.Combine(fixtures, "tone.wav");
        int clicks=0;
        async Task Click(string name,Func<bool> expected)
        {
            await WaitSpotifyUiAsync(() => FindSpotifyButton(Shell,name) is { IsLoaded:true, IsEnabled:true },
                "Missing playback control: " + name);
            InvokeSpotifyButton(FindSpotifyButton(Shell,name)!);
            await WaitSpotifyUiAsync(expected,"Change was not applied: " + name);
            clicks++;
        }
        // Same import handler the drop target and native pickers call after selection.
        await ImportAsync([fixtures,fixtures],[flac,wav,flac]);
        RequireUi(_tracks.Count==sampleTracks.Length+2 && _trackIndex[flac].Title=="Reference tone"
            && _trackIndex[wav].Duration.TotalSeconds==4 && _state.Files.Count==originalFiles.Length+2
            && _state.Folders.Count==originalFolders.Length+1, "Folder + file imports duplicated or lost tracks.");
        _queue.Replace([flac,wav,flac]);
        Navigate("lyrics");
        await WaitSpotifyUiAsync(()=>_lyricTrack==flac && _lyricLabels.Count==3 &&
            FindSpotifyText(Shell,"இசை") && FindSpotifyText(Shell,"संगीत"),
            "Timed multilingual sidecar cues were not visible in the native lyrics pane.");
        foreach(var (ms,index) in new[]{ (0,0),(1499,0),(1500,1),(3000,2),(3050,2),(1499,0),(1500,1) })
        {
            UpdateLyrics(TimeSpan.FromMilliseconds(ms));
            RequireUi(_activeLyric==index,"Forward/backward cue boundary mismatch.");
        }
        _followLyrics=false;
        await Click("Follow current line",()=>_followLyrics && _activeLyric==0);
        await Click("Queue",()=>_screen=="queue");
        var before=_queue.Items.ToArray();
        await Click("Shuffle",()=>_queue.Shuffle);
        await Click("Shuffle",()=>!_queue.Shuffle);
        RequireUi(_queue.Items.SequenceEqual(before), "Shuffling lost duplicate occurrences.");
        await Click("Repeat mode",()=>_queue.Repeat==RepeatMode.All);
        await Click("Repeat mode",()=>_queue.Repeat==RepeatMode.One);
        await Click("Repeat mode",()=>_queue.Repeat==RepeatMode.Off);
        // Force rapid lyric-task cancellations without starting audio or assuming a soundcard.
        for(int i=0;i<8;++i)
        {
            _queue.Replace([sampleTracks[i%sampleTracks.Length].Id]);
            Navigate("lyrics");
            Navigate("queue");
        }
        _queue.Replace([flac,Path.Combine(fixtures,"not-present.flac"),wav,flac]);
        Navigate("lyrics");
        await WaitSpotifyUiAsync(()=>_lyricTrack==flac && _lyricLabels.Count==3 &&
            FindSpotifyText(Shell,"இசை") && _lyricRequest==null, "Late response replaced current lyrics.");
        await Click("Queue",()=>_screen=="queue");
        var unavailable=_queue.Items[1];
        await WaitSpotifyUiAsync(()=>FindSpotifyText(Shell,"Missing file"),"Unavailable row was not visible.");
        await Click("Play this queue item",()=>_queue.Current==unavailable && _info is {IsOpen:true,Title:"Track unavailable"});
        RequireUi(!_audio.WantsPlay && !_audio.IsPlaying && _audio.Path.Length==0 && _queue.Items.Count==4,
            "Missing song advanced, removed another occurrence, or left audio running.");
        await SaveAsync();
        var restored=await _store.LoadAsync();
        RequireUi(restored.Queue.Items.SequenceEqual(_queue.Items) && restored.Queue.CurrentId==unavailable.Id &&
            restored.Favorites.SetEquals(startFavorite) && restored.Files.Contains(flac),
            "Snapshot dropped an offline item, duplicate, favorite or file.");
        _state.Files=[..originalFiles];
        _state.Folders=[..originalFolders];
        _queue.Restore(snapshot);
        Navigate("home");
        await RefreshLibraryAsync(showNotice:false);
        await SaveAsync();
        RequireUi(Current?.Id==snapshot.Items.First(t=>t.Id==snapshot.CurrentId).TrackId &&
            _tracks.Count==sampleTracks.Length && _queue.Items.SequenceEqual(snapshot.Items) && !_audio.WantsPlay,
            "Restoring demo state changed the original queue.");
        int handoffChecks = 0;
        foreach (var kind in Enum.GetValues<SpotifyHandoffKind>())
        {
            const string synthetic = "FixtureQaSong000000001";
            var type = kind.ToString().ToLowerInvariant();
            var official = new Uri($"https://open.spotify.com/{type}/{synthetic}");
            var handoff = SpotifyHandoff.ForVerifiedLink(official,kind,synthetic)
                ?? throw new InvalidOperationException("Synthetic official link was not accepted.");
            var native = $"spotify:{type}:{synthetic}";
            RequireUi(handoff.NativeLink.OriginalString==native &&
                SpotifyHandoff.ForVerifiedLink(official,kind,"FixtureQaSong000000002")==null,
                "Official-link identity was not checked.");
            foreach(int mode in new[]{0,1,2,3})
            {
                var calls = new List<string>();
                var result=await handoff.OpenAsync(u=>Task.FromResult(mode!=2),u=>{
                    calls.Add(u.OriginalString);
                    return Task.FromResult(u.Scheme=="spotify"?mode==0:mode!=3);
                });
                var expected=mode==0 ? new[]{native} : mode==2 ? new[]{official.OriginalString}
                    : new[]{native,official.OriginalString};
                RequireUi(calls.SequenceEqual(expected) && result==(mode==0 ? SpotifyHandoffResult.NativeHandlerOpened
                    : mode==3 ? SpotifyHandoffResult.Failed : SpotifyHandoffResult.OfficialLinkOpened),
                    "A verified handoff changed identity or falsely reported success.");
                handoffChecks++;
            }
        }
        var decodes=new List<object>();
        foreach(var sample in sampleTracks)
            decodes.Add(await DecodeInstalledDemoAsync(sample));
        await File.WriteAllTextAsync(Path.Combine(root,"evidence","playback-stress.json"),
            JsonSerializer.Serialize(new { status="passed", imports="folder and files callback; deduplicated",
                clicks, switchedLyricRoutes=8, cueBoundaries=7, missing="stopped and retained",
                handoffChecks, handoff="injected launcher only; no account or external app",
                decodes, audio="Windows Media Foundation decoded to PCM files; no speaker claim" }));
    }

    private static async Task<object> DecodeInstalledDemoAsync(Track track)
    {
        var file=await StorageFile.GetFileFromPathAsync(track.Path);
        var folder=await StorageFolder.GetFolderFromPathAsync(Path.TrimEndingDirectorySeparator(Path.GetTempPath()));
        var output=await folder.CreateFileAsync("Spotless-DemoQA-"+Guid.NewGuid().ToString("N")+".wav",CreationCollisionOption.FailIfExists);
        try
        {
            var header=new byte[42];
            await using(var input=File.OpenRead(track.Path))await input.ReadExactlyAsync(header);
            RequireUi(header.AsSpan(0,4).SequenceEqual("fLaC"u8),"Unexpected demo asset.");
            var rate=BinaryPrimitives.ReadUInt32BigEndian(header.AsSpan(18))>>12;
            RequireUi(rate==44100||rate==48000,"Unexpected demo sample rate.");
            var transcoder=new MediaTranscoder{HardwareAccelerationEnabled=false};
            var profile=MediaEncodingProfile.CreateWav(AudioEncodingQuality.High);
            profile.Audio=AudioEncodingProperties.CreatePcm(rate,2,16);
            using var deadline=new CancellationTokenSource(TimeSpan.FromSeconds(24));
            var prepared=await transcoder.PrepareFileTranscodeAsync(file,output,profile).AsTask(deadline.Token);
            RequireUi(prepared.CanTranscode,"Windows demo decode unavailable: "+prepared.FailureReason);
            await prepared.TranscodeAsync().AsTask(deadline.Token);
            RequireUi(new FileInfo(output.Path).Length is > 44 and < 8_000_000,"Unexpected demo output size.");
            var wav=await File.ReadAllBytesAsync(output.Path,deadline.Token);
            return InspectDemoPcm(track,wav,rate,header);
        }
        finally{await output.DeleteAsync(StorageDeleteOption.PermanentDelete);}
    }

    private static object InspectDemoPcm(Track track,ReadOnlySpan<byte> wav,uint rate,byte[] header)
    {
        RequireUi(wav[..4].SequenceEqual("RIFF"u8)&&wav[8..12].SequenceEqual("WAVE"u8),"Unexpected WAV output.");
        bool format=false;
        for(int i=12;i+8<=wav.Length;)
        {
            int len=BinaryPrimitives.ReadInt32LittleEndian(wav[(i+4)..]);
            RequireUi(len>=0&&len<=wav.Length-i-8,"Truncated WAV data.");
            var data=wav.Slice(i+8,len);
            if(wav.Slice(i,4).SequenceEqual("fmt "u8))
                format=len>=16 && BinaryPrimitives.ReadUInt16LittleEndian(data[2..])==2 &&
                    BinaryPrimitives.ReadUInt32LittleEndian(data[4..])==rate && BinaryPrimitives.ReadUInt16LittleEndian(data[14..])==16;
            if(wav.Slice(i,4).SequenceEqual("data"u8))
            {
                var frames=len/4;
                var seconds=(double)frames/rate;
                RequireUi(format && len%4==0 && Math.Abs(seconds-track.Duration.TotalSeconds)<.08 &&
                    data.ContainsAnyExcept((byte)0),"Silent, truncated or wrongly formatted native demo decode: "+track.Title);
                return new {track.Title,rate,frames,seconds,
                    matchesFlacStreamInfo=MD5.HashData(data).AsSpan().SequenceEqual(header.AsSpan(26,16)),
                    pcmSha256=Convert.ToHexString(SHA256.HashData(data))};
            }
            i+=8+len+len%2;
        }
        throw new InvalidDataException("No decoded PCM in Windows WAV.");
    }
}
