using System.Buffers.Binary;
using System.Security.Cryptography;

namespace Spotless.Windows.Playback;

/// <summary>Deterministic checks shared by the Windows smoke test and the portable QA harness.</summary>
internal static class PlaybackChecks
{
    internal static void Require(bool condition, string message)
    {
        if (!condition) throw new InvalidDataException(message);
    }

    internal static int CheckIntents()
    {
        const int iterations = 4096;
        for (var n = 1; n <= iterations; n++)
        {
            var duration = TimeSpan.FromMilliseconds(n);
            var intent = new TransportIntent(true);
            var priorEnd = intent.Revision;
            intent.Pause();
            Require(!intent.AcceptEnd(priorEnd) && !intent.WantsPlay, "Paused intent advanced.");
            intent.Play();
            Require(!intent.AcceptEnd(priorEnd), "Old end advanced a replay.");
            var beforeSeek = intent.Revision;
            intent.Seek(TimeSpan.MaxValue);
            intent.Seek(TimeSpan.MinValue);
            Require(!intent.AcceptEnd(intent.Revision), "End won over pending seek.");
            Require(intent.TakeSeek(duration) == TimeSpan.Zero, "Latest seek was not clamped at zero.");
            Require(!intent.AcceptEnd(beforeSeek), "Old end advanced after seek.");
            intent.Seek(duration + TimeSpan.FromSeconds(1));
            Require(intent.TakeSeek(duration) == duration && intent.TakeSeek(duration) == null,
                "Seek was not clamped or was applied twice.");
            var beforeEnd = intent.Revision;
            Require(intent.AcceptEnd(beforeEnd) && !intent.AcceptEnd(beforeEnd),
                "Completion was lost or applied twice.");
            intent.Play();
            Require(intent.TakeSeek(duration) == TimeSpan.Zero && intent.WantsPlay && !intent.AtEnd,
                "Replay didn't rewind.");
            intent.Pause();
            intent.Seek(TimeSpan.FromTicks(n));
            Require(!intent.WantsPlay && intent.TakeSeek(duration) == TimeSpan.FromTicks(n),
                "Seeking a paused file changed play intent.");
        }
        return iterations;
    }

    internal sealed record Signal(int Frames, double FrequencyHz, double Rms, string PcmSha256);

    // Only for the bounded, generated 44.1kHz stereo PCM16 fixture. Walk RIFF
    // chunks instead of assuming a 44-byte header: Windows may add LIST, fact,
    // WAVEFORMATEXTENSIBLE or other chunks before/after the sample data.
    internal static Signal AnalyzeTone(ReadOnlySpan<byte> wav)
    {
        Require(wav.Length is >= 44 and <= 2_000_000 && wav[..4].SequenceEqual("RIFF"u8)
            && wav[8..12].SequenceEqual("WAVE"u8), "Invalid WAVE header.");
        var length = BinaryPrimitives.ReadUInt32LittleEndian(wav[4..]);
        Require(length >= 36 && length <= wav.Length - 8, "Invalid RIFF size.");
        wav = wav[..((int)length + 8)];
        var verified = false;
        ReadOnlySpan<byte> pcm = default;
        for (var offset = 12; offset <= wav.Length - 8;)
        {
            var name = wav.Slice(offset, 4);
            var size = BinaryPrimitives.ReadUInt32LittleEndian(wav[(offset + 4)..]);
            offset += 8;
            Require(size <= wav.Length - offset, "WAVE chunk is truncated.");
            var data = wav.Slice(offset, (int)size);
            if (name.SequenceEqual("fmt "u8))
            {
                Require(!verified && size >= 16, "Invalid WAVE format chunk.");
                var encoding = BinaryPrimitives.ReadUInt16LittleEndian(data);
                var isPcm = encoding == 1 || (encoding == 0xfffe && size >= 40 &&
                    new Guid(data.Slice(24, 16)) == new Guid("00000001-0000-0010-8000-00aa00389b71"));
                Require(isPcm && BinaryPrimitives.ReadUInt16LittleEndian(data[2..]) == 2
                    && BinaryPrimitives.ReadUInt32LittleEndian(data[4..]) == 44100
                    && BinaryPrimitives.ReadUInt16LittleEndian(data[12..]) == 4
                    && BinaryPrimitives.ReadUInt16LittleEndian(data[14..]) == 16,
                    "Expected uncompressed 44.1 kHz stereo PCM16.");
                verified = true;
            }
            if (name.SequenceEqual("data"u8))
            {
                Require(pcm.IsEmpty && size > 0 && size % 4 == 0, "Invalid PCM chunk.");
                pcm = data;
            }
            offset += (int)(size + size % 2);
        }
        var frames = pcm.Length / 4;
        Require(verified && Math.Abs(frames - 176400) <= 2205, "Expected four seconds of decoded audio.");
        double energy = 0;
        double difference = 0;
        var crossings = 0;
        var previous = 0;
        for (var offset = 0; offset < pcm.Length; offset += 4)
        {
            var left = BinaryPrimitives.ReadInt16LittleEndian(pcm[offset..]);
            var right = BinaryPrimitives.ReadInt16LittleEndian(pcm[(offset + 2)..]);
            if (previous <= 0 && left > 0) crossings++;
            previous = left;
            energy += (double)left * left;
            difference += Math.Abs(left - right);
        }
        var hz = crossings * 44100.0 / frames;
        var rms = Math.Sqrt(energy / frames);
        Require(hz is > 438 and < 442 && rms is > 6800 and < 7350 && difference / frames < 5,
            $"Decoded audio is not the expected stereo reference tone: {hz:F2} Hz / RMS {rms:F1}.");
        return new(frames, Math.Round(hz, 3), Math.Round(rms, 3), Convert.ToHexString(SHA256.HashData(pcm)));
    }
}
