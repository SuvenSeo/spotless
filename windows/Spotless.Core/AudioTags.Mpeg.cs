using System.Buffers.Binary;
using System.Text;

namespace Spotless.Core;

internal sealed partial class AudioTags
{
    private void Mpeg(bool aac)
    {
        long audioStart = 0;
        if (_stream.Length >= 10)
        {
            var header = Read(10).AsSpan();
            if (header[..3].SequenceEqual("ID3"u8))
            {
                int size = Synchsafe(header[6..]);
                if (size < 0 || size > _stream.Length - 10) return;
                audioStart = size + 10L + (header[3] == 4 && (header[5] & 0x10) != 0 ? 10 : 0);
                if (size <= MaxTag - 10)
                {
                    _stream.Position = 0;
                    Id3(Read(10 + size));
                }
            }
        }
        long audioEnd = _stream.Length;
        if (!aac && audioEnd - audioStart >= 128)
        {
            _stream.Position = audioEnd - 128;
            var legacy = Read(128).AsSpan();
            if (legacy[..3].SequenceEqual("TAG"u8))
            {
                Field("TITLE", Encoding.Latin1.GetString(legacy.Slice(3, 30)));
                Field("ARTIST", Encoding.Latin1.GetString(legacy.Slice(33, 30)));
                Field("ALBUM", Encoding.Latin1.GetString(legacy.Slice(63, 30)));
                Field("YEAR", Encoding.Latin1.GetString(legacy.Slice(93, 4)));
                if (legacy[125] == 0 && TrackNumber == 0) TrackNumber = legacy[126];
                audioEnd -= 128;
            }
        }
        if (audioEnd <= audioStart) return;
        _stream.Position = audioStart;
        var head = Read(Math.Min(MaxText, audioEnd - audioStart));
        if (aac) Adts(head, audioEnd - audioStart);
        else MpegDuration(head, audioEnd - audioStart);
    }

    private static int Synchsafe(ReadOnlySpan<byte> bytes)
    {
        if (bytes.Length < 4 || (bytes[0] | bytes[1] | bytes[2] | bytes[3]) >= 128) return -1;
        return (bytes[0] << 21) | (bytes[1] << 14) | (bytes[2] << 7) | bytes[3];
    }

    private static byte[] Desynchronize(ReadOnlySpan<byte> bytes)
    {
        var decoded = new byte[bytes.Length];
        int length = 0;
        for (int i = 0; i < bytes.Length; i++)
        {
            decoded[length++] = bytes[i];
            if (bytes[i] == 0xff && i + 1 < bytes.Length && bytes[i + 1] == 0) ++i;
        }
        return length == decoded.Length ? decoded : decoded[..length];
    }

    private void Id3(ReadOnlySpan<byte> data)
    {
        if (data.Length < 10 || !data[..3].SequenceEqual("ID3"u8) || data[3] is < 2 or > 4) return;
        int version = data[3], flags = data[5], size = Synchsafe(data[6..]);
        if (size < 0 || size > data.Length - 10) return;
        data = data.Slice(10, size);
        if ((flags & 0x80) != 0 && version < 4) data = Desynchronize(data);
        if ((flags & 0x40) != 0)
        {
            if (version == 2 || data.Length < 4) return;
            long extra = version == 4 ? Synchsafe(data) : 4L + Big32(data);
            if (extra < 4 || extra > data.Length) return;
            data = data[(int)extra..];
        }
        int headerSize = version == 2 ? 6 : 10;
        while (data.Length >= headerSize && data[0] != 0)
        {
            Step();
            string code = Encoding.ASCII.GetString(data[..(version == 2 ? 3 : 4)]);
            long length = version switch
            {
                2 => Big24(data[3..]),
                3 => Big32(data[4..]),
                _ => Synchsafe(data[4..])
            };
            int format = version == 2 ? 0 : data[9];
            if (length <= 0 || length > data.Length - headerSize) break;
            var block = data.Slice(headerSize, (int)length);
            data = data[(headerSize + (int)length)..];
            // Ignore encrypted/compressed frames; never interpret them as strings or images.
            if ((version == 3 && (format & 0xc0) != 0) || (version == 4 && (format & 0x0c) != 0)) continue;
            if (version == 4 && ((format & 2) != 0 || (flags & 0x80) != 0)) block = Desynchronize(block);
            int skip = (version == 3 && (format & 0x20) != 0) || (version == 4 && (format & 0x40) != 0) ? 1 : 0;
            if (version == 4 && (format & 1) != 0) skip += 4;
            if (block.Length <= skip) continue;
            block = block[skip..];
            if (code is "APIC" or "PIC") Apic(block, version == 2);
            else if (code[0] == 'T' && block.Length is > 1 and <= MaxText)
                Field(code, DecodeText(block[0], block[1..]));
        }
    }

    private static string DecodeText(byte encoding, ReadOnlySpan<byte> bytes) => encoding switch
    {
        0 => Encoding.Latin1.GetString(bytes),
        1 when bytes.Length >= 2 && bytes[0] == 0xfe && bytes[1] == 0xff => Encoding.BigEndianUnicode.GetString(bytes[2..]),
        1 => Encoding.Unicode.GetString(bytes),
        2 => Encoding.BigEndianUnicode.GetString(bytes),
        3 => Encoding.UTF8.GetString(bytes),
        _ => string.Empty
    };

    private void Apic(ReadOnlySpan<byte> bytes, bool legacy)
    {
        if (bytes.Length < 6 || bytes.Length > CoverFiles.MaxImageBytes + MaxText) return;
        int encoding = bytes[0];
        if (encoding > 3) return;
        int typeIndex = legacy ? 4 : bytes[1..].IndexOf((byte)0) + 2;
        if (typeIndex < 2 || typeIndex >= bytes.Length - 1 || (bytes[typeIndex] != 3 && Picture != null)) return;
        var tail = bytes[(typeIndex + 1)..];
        int step = encoding is 1 or 2 ? 2 : 1;
        for (int i = 0; i + step <= tail.Length && i < MaxText; i += step)
        {
            if (tail[i] != 0 || (step == 2 && tail[i + 1] != 0)) continue;
            var image = tail[(i + step)..];
            if (CoverFiles.ImageExtension(image) != null) Picture = image.ToArray();
            return;
        }
    }

    private void MpegDuration(ReadOnlySpan<byte> head, long audioBytes)
    {
        ReadOnlySpan<int> rates = [44100, 48000, 32000];
        ReadOnlySpan<int> mpeg1 = [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320];
        ReadOnlySpan<int> mpeg2 = [0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160];
        for (int i = 0; i <= head.Length - 4; i++)
        {
            if (head[i] != 0xff || (head[i + 1] & 0xe6) != 0xe2) continue;
            int version = (head[i + 1] >> 3) & 3;
            int rateIndex = (head[i + 2] >> 2) & 3;
            int bitrateIndex = head[i + 2] >> 4;
            if (version == 1 || rateIndex == 3 || bitrateIndex is 0 or 15) continue;
            int sampleRate = rates[rateIndex] / (version == 3 ? 1 : version == 2 ? 2 : 4);
            int kbps = version == 3 ? mpeg1[bitrateIndex] : mpeg2[bitrateIndex];
            int sampleCount = version == 3 ? 1152 : 576;
            int frameLength = sampleCount * kbps * 1000 / (sampleRate * 8) + ((head[i + 2] >> 1) & 1);
            if (frameLength > audioBytes - i) continue;
            if (i + frameLength + 1 < head.Length &&
                (head[i + frameLength] != 0xff || (head[i + frameLength + 1] & 0xfe) != (head[i + 1] & 0xfe)))
                continue;
            bool mono = (head[i + 3] >> 6) == 3;
            int xing = i + 4 + (version == 3 ? (mono ? 17 : 32) : (mono ? 9 : 17));
            if (xing + 12 <= head.Length
                && (head.Slice(xing, 4).SequenceEqual("Xing"u8) || head.Slice(xing, 4).SequenceEqual("Info"u8))
                && (Big32(head[(xing + 4)..]) & 1) != 0)
            {
                Seconds(Big32(head[(xing + 8)..]) * (double)sampleCount / sampleRate);
                return;
            }
            if (i + 54 <= head.Length && head.Slice(i + 36, 4).SequenceEqual("VBRI"u8))
            {
                Seconds(Big32(head[(i + 50)..]) * (double)sampleCount / sampleRate);
                return;
            }
            if (Duration == default) Seconds((audioBytes - i) * 8.0 / (kbps * 1000));
            return;
        }
    }

    // Estimate ADTS duration from complete frames within the bounded prefix. The
    // playback engine replaces this value with the definitive duration when loaded.
    private void Adts(ReadOnlySpan<byte> head, long audioBytes)
    {
        ReadOnlySpan<int> rates = [96000, 88200, 64000, 48000, 44100, 32000, 24000,
            22050, 16000, 12000, 11025, 8000, 7350];
        int pos = 0;
        double seconds = 0;
        while (pos + 7 <= head.Length)
        {
            if (head[pos] != 0xff || (head[pos + 1] & 0xf6) != 0xf0) break;
            int rate = (head[pos + 2] >> 2) & 15;
            int length = ((head[pos + 3] & 3) << 11) | (head[pos + 4] << 3) | (head[pos + 5] >> 5);
            if (rate >= rates.Length || length < 7 || pos + length > head.Length) break;
            seconds += 1024.0 * ((head[pos + 6] & 3) + 1) / rates[rate];
            pos += length;
        }
        if (pos > 0) Seconds(seconds * audioBytes / pos);
    }
}
