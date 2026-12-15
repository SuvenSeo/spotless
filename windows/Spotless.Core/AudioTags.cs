using System.Buffers.Binary;
using System.Globalization;
using System.Text;

namespace Spotless.Core;

/// <summary>
/// Bounded, read-only tag extraction. No audio is decoded or converted here. A missing
/// duration means unknown; the platform player is authoritative once the track opens.
/// </summary>
internal sealed partial class AudioTags
{
    public string? Title, Artist, Album, AlbumArtist;
    public int Year, TrackNumber, DiscNumber;
    public TimeSpan Duration;
    public byte[]? Picture;
    private const int MaxTag = 16 * 1024 * 1024;
    private const int MaxText = 128 * 1024;
    private readonly Stream _stream;
    private readonly CancellationToken _token;
    private int _bytes = 2 * MaxTag;
    private int _remainingFields = 8192;

    private AudioTags(Stream stream, CancellationToken ct)
    {
        _stream = stream;
        _token = ct;
    }

    public static AudioTags Read(Stream stream, string extension, CancellationToken ct)
    {
        var tags = new AudioTags(stream, ct);
        try
        {
            switch (extension.ToLowerInvariant())
            {
                case ".flac": tags.Flac(); break;
                case ".wav": tags.Wave(); break;
                case ".mp3": tags.Mpeg(false); break;
                case ".aac": tags.Mpeg(true); break;
                case ".m4a": tags.Mp4(); break;
            }
        }
        catch (Exception error) when (LocalFiles.IsFileError(error) || error is InvalidDataException or OverflowException)
        {
            // Missing, broken or unsupported metadata must not hide a playable file.
        }
        return tags;
    }

    private void Step()
    {
        _token.ThrowIfCancellationRequested();
        if (--_remainingFields < 0) throw new InvalidDataException("Too many tag fields.");
    }

    private byte[] Read(long count)
    {
        Step();
        if (count < 0 || count > MaxTag || count > _bytes || count > _stream.Length - _stream.Position)
            throw new InvalidDataException("Invalid or oversized tag.");
        _bytes -= (int)count;
        var buffer = new byte[(int)count];
        _stream.ReadExactly(buffer);
        return buffer;
    }

    private void Seconds(double duration)
    {
        if (double.IsFinite(duration) && duration is > 0 and < 31_536_000)
            Duration = TimeSpan.FromSeconds(duration);
    }

    private static int Number(string text)
    {
        int count = 0;
        while (count < text.Length && char.IsAsciiDigit(text[count])) ++count;
        return count is > 0 and <= 6 && int.TryParse(text.AsSpan(0, count), NumberStyles.None,
            CultureInfo.InvariantCulture, out var n) ? n : 0;
    }

    private void Field(string key, string value)
    {
        if (value.Length > 4096) return;
        int terminator = value.IndexOf('\0');
        if (terminator >= 0) value = value[..terminator];
        value = value.Trim().Trim('\uFEFF', '\uFFFE').Replace('\r', ' ').Replace('\n', ' ').Replace('\t', ' ');
        if (string.IsNullOrWhiteSpace(value)) return;
        switch (key.ToUpperInvariant())
        {
            case "TIT2": case "TT2": case "TITLE": case "INAM": case "©NAM": Title ??= value; break;
            case "TPE1": case "TP1": case "ARTIST": case "IART": case "©ART": Artist ??= value; break;
            case "TALB": case "TAL": case "ALBUM": case "IPRD": case "©ALB": Album ??= value; break;
            case "TPE2": case "TP2": case "ALBUMARTIST": case "ALBUM ARTIST": case "ALBUM_ARTIST":
            case "AART": AlbumArtist ??= value; break;
            case "TDRC": case "TYER": case "TYE": case "DATE": case "YEAR": case "ICRD": case "©DAY":
                if (Year == 0 && Number(value) is >= 1000 and <= 9999 and var year) Year = year;
                break;
            case "TRCK": case "TRK": case "TRACK": case "TRACKNUMBER": case "ITRK": case "IPRT":
                if (TrackNumber == 0) TrackNumber = Number(value);
                break;
            case "TPOS": case "TPA": case "DISC": case "DISCNUMBER":
                if (DiscNumber == 0) DiscNumber = Number(value);
                break;
            case "TLEN":
                if (Duration == default && double.TryParse(value, NumberStyles.None, CultureInfo.InvariantCulture, out var ms))
                    Seconds(ms / 1000.0);
                break;
        }
    }

    private static ushort Big16(ReadOnlySpan<byte> bytes) => BinaryPrimitives.ReadUInt16BigEndian(bytes);
    private static uint Big32(ReadOnlySpan<byte> bytes) => BinaryPrimitives.ReadUInt32BigEndian(bytes);
    private static ulong Big64(ReadOnlySpan<byte> bytes) => BinaryPrimitives.ReadUInt64BigEndian(bytes);
    private static uint Little32(ReadOnlySpan<byte> bytes) => BinaryPrimitives.ReadUInt32LittleEndian(bytes);
    private static int Big24(ReadOnlySpan<byte> bytes) => (bytes[0] << 16) | (bytes[1] << 8) | bytes[2];

    private void Flac()
    {
        if (!Read(4).AsSpan().SequenceEqual("fLaC"u8)) return;
        for (int blocks = 0; blocks < 1024; blocks++)
        {
            var header = Read(4);
            int type = header[0] & 127;
            int size = Big24(header.AsSpan(1));
            if (size > _stream.Length - _stream.Position) break;
            if (type == 0 && size == 34)
            {
                ulong info = Big64(Read(34).AsSpan(10));
                ulong rate = info >> 44;
                ulong samples = info & 0xfffffffffUL;
                if (rate > 0) Seconds((double)samples / rate);
            }
            else if (type == 4) Vorbis(Read(size));
            else if (type == 6 && size <= CoverFiles.MaxImageBytes + MaxText)
                FlacPicture(Read(size));
            else _stream.Position += size;
            if ((header[0] & 128) != 0) break;
        }
    }

    private void Vorbis(ReadOnlySpan<byte> data)
    {
        if (data.Length < 8) return;
        uint vendorSize = Little32(data);
        if (vendorSize > data.Length - 8) return;
        data = data[(4 + (int)vendorSize)..];
        uint count = Little32(data);
        data = data[4..];
        for (int i = 0; i < count && data.Length >= 4; i++)
        {
            Step();
            uint size = Little32(data);
            data = data[4..];
            if (size > data.Length) break;
            var field = data[..(int)size];
            data = data[(int)size..];
            int split = field.IndexOf((byte)'=');
            if (split is > 0 and <= 128 && field.Length <= MaxText)
                Field(Encoding.UTF8.GetString(field[..split]), Encoding.UTF8.GetString(field[(split + 1)..]));
        }
    }

    private void FlacPicture(ReadOnlySpan<byte> data)
    {
        if (data.Length < 32) return;
        uint type = Big32(data);
        if (type != 3 && Picture != null) return;
        data = data[4..];
        for (int i = 0; i < 2; i++)
        {
            if (data.Length < 4) return;
            uint skip = Big32(data);
            if (skip > data.Length - 4) return;
            data = data[((int)skip + 4)..];
        }
        if (data.Length < 20) return;
        uint length = Big32(data[16..]);
        if (length <= data.Length - 20 && length <= CoverFiles.MaxImageBytes)
        {
            var image = data.Slice(20, (int)length);
            if (CoverFiles.ImageExtension(image) != null) Picture = image.ToArray();
        }
    }

    private void Wave()
    {
        var header = Read(12).AsSpan();
        if (!header[..4].SequenceEqual("RIFF"u8) || !header[8..].SequenceEqual("WAVE"u8)) return;
        uint bytesPerSecond = 0;
        long payload = 0;
        while (_stream.Length - _stream.Position >= 8)
        {
            var chunk = Read(8).AsSpan();
            uint size = Little32(chunk[4..]);
            if (size > _stream.Length - _stream.Position) break;
            long end = _stream.Position + size + (size & 1);
            if (chunk[..4].SequenceEqual("fmt "u8) && size >= 16)
                bytesPerSecond = Little32(Read(16).AsSpan(8));
            else if (chunk[..4].SequenceEqual("data"u8)) payload += size;
            else if (chunk[..4].SequenceEqual("LIST"u8) && size is >= 4 and <= MaxText * 8)
                RiffInfo(Read(size));
            else if ((chunk[..4].SequenceEqual("id3 "u8) || chunk[..4].SequenceEqual("ID3 "u8)) && size is >= 10 and <= MaxTag)
                Id3(Read(size));
            if (bytesPerSecond != 0 && payload > 0) Seconds((double)payload / bytesPerSecond);
            if (end > _stream.Length) break;
            _stream.Position = end;
        }
    }

    private void RiffInfo(ReadOnlySpan<byte> data)
    {
        if (!data[..4].SequenceEqual("INFO"u8)) return;
        data = data[4..];
        while (data.Length >= 8)
        {
            Step();
            uint size = Little32(data[4..]);
            if (size > data.Length - 8) break;
            if (size <= MaxText)
                Field(Encoding.ASCII.GetString(data[..4]), Encoding.UTF8.GetString(data.Slice(8, (int)size)));
            int next = (int)(8 + size + (size & 1));
            if (next > data.Length) break;
            data = data[next..];
        }
    }

}
