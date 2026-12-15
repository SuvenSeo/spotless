using System.Buffers.Binary;
using System.Security.Cryptography;

namespace Spotless.Core;

internal sealed class CoverFiles
{
    public const int MaxImageBytes = 10 * 1024 * 1024;
    private readonly Dictionary<string, string?> _folders = new(LibraryIndex.PathComparer);
    private readonly HashSet<string> _written = new(LibraryIndex.PathComparer);
    private static readonly string[] Extensions = [".jpg", ".jpeg", ".png"];
    private static readonly string[] Names = ["cover", "folder", "front"];

    public string? Find(FileInfo audio, byte[]? picture)
    {
        if (picture != null && ImageExtension(picture) is { } extension)
        {
            try
            {
                var appData = Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData);
                if (!string.IsNullOrEmpty(appData))
                {
                    string directory = Path.Combine(appData, "Spotless", "Artwork");
                    string hash = Convert.ToHexString(SHA256.HashData(picture));
                    string path = Path.Combine(directory, hash + extension);
                    if (_written.Contains(path)) return path;
                    Directory.CreateDirectory(directory);
                    if (LocalFiles.SafeParents(new DirectoryInfo(directory)))
                    {
                        if (!File.Exists(path))
                        {
                            string scratch = Path.Combine(directory, $"{Guid.NewGuid():N}.tmp");
                            try
                            {
                                using (var file = new FileStream(scratch, FileMode.CreateNew, FileAccess.Write, FileShare.None))
                                    file.Write(picture);
                                try { File.Move(scratch, path); }
                                catch (IOException) when (File.Exists(path)) { } // Published by another scan.
                            }
                            finally { File.Delete(scratch); }
                        }
                        if (LocalFiles.TryFile(path, out var cached, MaxImageBytes) && cached.Length == picture.Length)
                        {
                            _written.Add(path);
                            return path;
                        }
                    }
                }
            }
            catch (Exception error) when (LocalFiles.IsFileError(error)) { /* Keep importing without embedded art. */ }
        }

        var dir = audio.DirectoryName;
        if (dir == null) return null;
        string? individual = Check(dir, Path.GetFileNameWithoutExtension(audio.Name));
        if (individual != null) return individual;
        if (_folders.TryGetValue(dir, out var cover)) return cover;
        foreach (var name in Names)
        {
            cover = Check(dir, name);
            if (cover != null) break;
        }
        _folders[dir] = cover;
        return cover;
    }

    private static string? Check(string directory, string fileName)
    {
        foreach (var extension in Extensions)
        {
            try
            {
                var candidate = new FileInfo(Path.Combine(directory, fileName + extension));
                if (!LocalFiles.OrdinaryFile(candidate, MaxImageBytes)) continue;
                using var stream = candidate.OpenRead();
                var header = new byte[(int)Math.Min(131_072, candidate.Length)];
                stream.ReadExactly(header);
                if (ImageExtension(header) != null) return candidate.FullName;
            }
            catch (Exception error) when (LocalFiles.IsFileError(error)) { }
        }
        return null;
    }

    // Read dimensions before the UI decodes a bitmap. Reject giant images and
    // never interpret linked APIC URLs or arbitrary MIME types as artwork.
    internal static string? ImageExtension(ReadOnlySpan<byte> image)
    {
        if (image.Length < 24 || image.Length > MaxImageBytes) return null;
        if (image[0] == 137 && image[1..8].SequenceEqual("PNG\r\n\u001a\n"u8)
            && image[12..16].SequenceEqual("IHDR"u8))
        {
            return Valid(BinaryPrimitives.ReadUInt32BigEndian(image[16..]),
                BinaryPrimitives.ReadUInt32BigEndian(image[20..])) ? ".png" : null;
        }
        if (image[0] != 0xff || image[1] != 0xd8) return null;
        int pos = 2;
        while (pos + 9 < image.Length && pos < 131_072 && image[pos] == 0xff)
        {
            while (pos < image.Length && image[pos] == 0xff) pos++;
            if (pos + 8 >= image.Length) break;
            int marker = image[pos++];
            if (marker is 0xd9 or 0xda) break;
            int size = BinaryPrimitives.ReadUInt16BigEndian(image[pos..]);
            if (size < 2 || pos + size > image.Length) break;
            if (size >= 8 && marker is >= 0xc0 and <= 0xcf and not (0xc4 or 0xc8 or 0xcc))
                return Valid(BinaryPrimitives.ReadUInt16BigEndian(image[(pos + 3)..]),
                    BinaryPrimitives.ReadUInt16BigEndian(image[(pos + 5)..])) ? ".jpg" : null;
            pos += size;
        }
        return null;

        static bool Valid(uint width, uint height) => width is > 0 and <= 8192 && height is > 0 and <= 8192
            && width * height <= 24_000_000;
    }
}
