using System.Buffers.Binary;

namespace Spotless.Core.Jamendo;

/// <summary>
/// Reject mismatched formats, preview fragments, truncation and HTML error pages
/// before handing bytes to the platform. This is not a decoder or proof of mastering.
/// </summary>
internal static class JamendoMedia
{
    private static readonly ushort[] Crc16 = CreateTable();

    internal static bool Matches(ReadOnlySpan<byte> data, JamendoFormat format, TimeSpan expected)
    {
        if (data.Length < 42 || expected <= TimeSpan.Zero) return false;
        return format == JamendoFormat.Flac ? Flac(data, expected.TotalSeconds) : Mp3(data, expected.TotalSeconds);
    }

    private static bool Flac(ReadOnlySpan<byte> data, double expected)
    {
        if (!data.StartsWith("fLaC"u8) || (data[4] & 127) != 0 ||
            !data[5..8].SequenceEqual(new byte[] { 0, 0, 34 })) return false;
        ulong info = BinaryPrimitives.ReadUInt64BigEndian(data[18..]);
        int rate = (int)(info >> 44);
        long total = (long)(info & 0xfffffffffUL);
        if (rate <= 0 || total == 0 || Math.Abs((double)total / rate - expected) > 2) return false;
        int p = 4;
        for (int block = 0; ; block++)
        {
            if (block > 1024 || data.Length - p < 4) return false;
            int kind = data[p] & 127;
            bool last = (data[p] & 128) != 0;
            if ((block != 0 && kind == 0) || kind == 127) return false;
            int size = data[p+1] << 16 | data[p+2] << 8 | data[p+3];
            p += 4 + size;
            if (p >= data.Length) return false;
            if (last) break;
        }

        // Each complete FLAC frame, checksum included, leaves zero remainder.
        // Validate frame sequence and block sizes too: a clean cut at a frame
        // boundary must not pass merely because its first STREAMINFO looked right.
        int count = 0, crc = 0, strategy = -1;
        long samples = 0;
        for (; p < data.Length; p++)
        {
            if (crc == 0 && data[p] == 0xff && data.Length - p >= 8 &&
                (data[p+1] & 0xfe) == 0xf8)
            {
                int mode = data[p+1] & 1;
                if ((strategy < 0 || mode == strategy) && BlockSize(data[p..], mode == 0 ? count : samples) is > 0 and var block)
                {
                    strategy = mode;
                    samples += block;
                    if (samples > total) return false;
                    count++;
                }
            }
            if (count == 0) return false;
            crc = ((crc << 8) & 0xffff) ^ Crc16[(crc >> 8) ^ data[p]];
        }
        return count > 0 && samples == total && crc == 0;
    }

    private static int BlockSize(ReadOnlySpan<byte> frame, long expectedIndex)
    {
        int width = frame[2] >> 4, rate = frame[2] & 15;
        if (width == 0 || rate == 15 || (frame[3] & 1) != 0) return 0;
        int p = 4;
        byte lead = frame[p++];
        int length = 0;
        for (int mask = 128; (lead & mask) != 0; mask >>= 1) ++length;
        if (length == 1 || length > 7 || p + length >= frame.Length) return 0;
        long index = lead & (127 >> length);
        for (int i = 1; i < length; i++)
        {
            if ((frame[p] & 0xc0) != 0x80) return 0;
            index = (index << 6) | (uint)(frame[p++] & 63);
        }
        if (index != expectedIndex || p + 2 >= frame.Length) return 0;
        int size = width switch
        {
            1 => 192,
            >= 2 and <= 5 => 576 << (width-2),
            6 => frame[p] + 1,
            7 => BinaryPrimitives.ReadUInt16BigEndian(frame[p..]) + 1,
            _ => 256 << (width-8)
        };
        p += width == 6 ? 1 : width == 7 ? 2 : 0;
        p += rate == 12 ? 1 : rate is 13 or 14 ? 2 : 0;
        if (p >= frame.Length) return 0;
        int crc = 0;
        foreach (var b in frame[..p])
        {
            crc ^= b;
            for (int bit = 0; bit < 8; bit++)
                crc = ((crc << 1) ^ ((crc & 0x80) != 0 ? 7 : 0)) & 255;
        }
        return crc == frame[p] ? size : 0;
    }

    private static ushort[] CreateTable()
    {
        var table = new ushort[256];
        for (int i = 0; i < 256; i++)
        {
            int crc = i << 8;
            for (int bit = 0; bit < 8; bit++)
                crc = ((crc << 1) ^ ((crc & 0x8000) != 0 ? 0x8005 : 0)) & 0xffff;
            table[i] = (ushort)crc;
        }
        return table;
    }

    private static bool Mp3(ReadOnlySpan<byte> data, double expected)
    {
        if (data.StartsWith("ID3"u8))
        {
            if (data[3] is < 2 or > 4 || (data[6] | data[7] | data[8] | data[9]) >= 128) return false;
            int start = 10 + (data[6] << 21) + (data[7] << 14) + (data[8] << 7) + data[9];
            if (data[3] == 4 && (data[5] & 16) != 0) start += 10;
            if (start >= data.Length) return false;
            data = data[start..];
        }
        if (data.Length >= 128 && data[^128..].StartsWith("TAG"u8)) data = data[..^128];
        ReadOnlySpan<int> rates = [44100,48000,32000];
        ReadOnlySpan<int> v1 = [0,32,40,48,56,64,80,96,112,128,160,192,224,256,320];
        ReadOnlySpan<int> other = [0,8,16,24,32,40,48,56,64,80,96,112,128,144,160];
        int frames = 0;
        double seconds = 0;
        while (data.Length >= 4)
        {
            int version = (data[1] >> 3) & 3;
            int rateIndex = (data[2] >> 2) & 3;
            int bitIndex = data[2] >> 4;
            if (data[0] != 0xff || (data[1] & 0xe6) != 0xe2 || version == 1 ||
                rateIndex == 3 || bitIndex is 0 or 15) break;
            int sampleRate = rates[rateIndex] / (version == 3 ? 1 : version == 2 ? 2 : 4);
            int size = (version == 3 ? 144000 * v1[bitIndex] : 72000 * other[bitIndex]) / sampleRate + ((data[2] >> 1) & 1);
            if (size > data.Length) return false;
            seconds += (version == 3 ? 1152d : 576d) / sampleRate;
            data = data[size..];
            frames++;
        }
        return frames > 1 && data.Length < 4096 && data.IndexOfAnyExcept((byte)0) == -1 &&
            Math.Abs(seconds - expected) <= Math.Min(2, Math.Max(.75, expected / 5));
    }
}
