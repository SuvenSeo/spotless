using System.Text;

namespace Spotless.Core;

internal sealed partial class AudioTags
{
    private void Mp4() => Boxes(_stream.Length, "file", 0);

    private void Boxes(long end, string parent, int depth)
    {
        if (depth > 8) return;
        while (end - _stream.Position >= 8)
        {
            var start = _stream.Position;
            var header = Read(8).AsSpan();
            ulong size = Big32(header);
            var name = Encoding.Latin1.GetString(header[4..]);
            if (size == 1 && end - _stream.Position >= 8) size = Big64(Read(8));
            else if (size == 0) size = (ulong)(end - start);
            if (size > (ulong)(end - start) || size < (ulong)(_stream.Position - start)) break;
            long next = start + (long)size;
            long length = next - _stream.Position;
            if (name is "moov" or "udta" or "ilst")
                Boxes(next, name, depth + 1);
            else if (name == "meta" && length >= 4)
            {
                _stream.Position += 4; // FullBox version and flags
                Boxes(next, name, depth + 1);
            }
            else if (parent == "moov" && name == "mvhd" && length >= 20)
            {
                var mvhd = Read(Math.Min(32, length)).AsSpan();
                if (mvhd[0] == 0 && Big32(mvhd[12..]) is > 0 and var scale)
                    Seconds((double)Big32(mvhd[16..]) / scale);
                else if (mvhd[0] == 1 && mvhd.Length >= 32 && Big32(mvhd[20..]) is > 0 and var largeScale)
                    Seconds((double)Big64(mvhd[24..]) / largeScale);
            }
            else if (parent == "ilst" && name is "©nam" or "©ART" or "©alb" or "aART" or "©day" or "trkn" or "disk" or "covr")
                Boxes(next, name, depth + 1);
            else if (name == "data" && length >= 8 && length <= 8 + (parent == "covr" ? CoverFiles.MaxImageBytes : MaxText))
            {
                var value = Read(length).AsSpan();
                uint encoding = Big32(value) & 0x00ffffff;
                var bytes = value[8..];
                if (parent == "covr" && Picture == null && CoverFiles.ImageExtension(bytes) != null)
                    Picture = bytes.ToArray();
                else if (parent == "trkn" && bytes.Length >= 4) TrackNumber = Big16(bytes[2..]);
                else if (parent == "disk" && bytes.Length >= 4) DiscNumber = Big16(bytes[2..]);
                else if (encoding is 1 or 2 && parent != "covr")
                    Field(parent, (encoding == 2 ? Encoding.BigEndianUnicode : Encoding.UTF8).GetString(bytes));
            }
            // Skip mdat and unneeded sample tables without ever loading the audio.
            _stream.Position = next;
        }
    }
}
