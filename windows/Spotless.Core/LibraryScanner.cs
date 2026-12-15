using System.Diagnostics;
using System.Globalization;

namespace Spotless.Core;

/// <summary>Read-only import. Metadata errors degrade to a filename, not a library-wide failure.</summary>
public static class LibraryScanner
{
    public static IReadOnlyList<string> Extensions { get; } =
        Array.AsReadOnly(new[] { ".flac", ".mp3", ".wav", ".m4a", ".aac" });

    public static Task<ScanResult> ScanAsync(string root, CancellationToken ct = default,
        IProgress<ScanProgress>? progress = null) =>
        Task.Run(() => new Scan(ct, progress).Folder(root), ct);

    public static Task<ScanResult> ScanFilesAsync(IEnumerable<string> paths, CancellationToken ct = default,
        IProgress<ScanProgress>? progress = null) =>
        Task.Run(() => new Scan(ct, progress).Files(paths), ct);

    private sealed class Scan(CancellationToken ct, IProgress<ScanProgress>? progress)
    {
        private readonly HashSet<string> _seen = new(LibraryIndex.PathComparer);
        private readonly List<Track> _rows = [];
        private readonly CoverFiles _art = new();
        private readonly Stopwatch _lastNotification = Stopwatch.StartNew();
        private int _skipped;

        public ScanResult Folder(string root)
        {
            var pending = new Stack<DirectoryInfo>();
            try
            {
                if (LocalFiles.IsLocalPath(root))
                {
                    var folder = new DirectoryInfo(root);
                    if (LocalFiles.SafeParents(folder) && folder.Exists) pending.Push(folder);
                }
            }
            catch (Exception error) when (LocalFiles.IsFileError(error)) { }
            if (pending.Count == 0) _skipped++;

            while (pending.TryPop(out var directory))
            {
                ct.ThrowIfCancellationRequested();
                try
                {
                    directory.Refresh();
                    if (!LocalFiles.IsOrdinary(directory)) { _skipped++; continue; }
                    foreach (var entry in directory.EnumerateFileSystemInfos())
                    {
                        ct.ThrowIfCancellationRequested();
                        try
                        {
                            switch (entry)
                            {
                                case DirectoryInfo child:
                                    if (LocalFiles.IsOrdinary(child)) pending.Push(child);
                                    else _skipped++;
                                    break;
                                case FileInfo file when Supported(file.Extension):
                                    if (LocalFiles.OrdinaryFile(file)) Add(file);
                                    else _skipped++;
                                    break;
                            }
                        }
                        catch (Exception error) when (LocalFiles.IsFileError(error)) { _skipped++; }
                        Report();
                    }
                }
                catch (Exception error) when (LocalFiles.IsFileError(error)) { _skipped++; }
            }
            _rows.Sort((a, b) => LibraryIndex.PathComparer.Compare(a.Path, b.Path));
            return Complete();
        }

        public ScanResult Files(IEnumerable<string> paths)
        {
            foreach (var path in paths)
            {
                ct.ThrowIfCancellationRequested();
                if (!Supported(Path.GetExtension(path)) || !LocalFiles.TryFile(path, out var file)) _skipped++;
                else
                {
                    try { Add(file); }
                    catch (Exception error) when (LocalFiles.IsFileError(error)) { _skipped++; }
                }
                Report();
            }
            return Complete();
        }

        private static bool Supported(string? extension) =>
            extension != null && Extensions.Contains(extension, StringComparer.OrdinalIgnoreCase);

        private void Add(FileInfo file)
        {
            if (!_seen.Add(file.FullName)) return;
            using var stream = new FileStream(file.FullName, FileMode.Open, FileAccess.Read,
                FileShare.ReadWrite | FileShare.Delete, 16_384, FileOptions.None);
            var tags = AudioTags.Read(stream, file.Extension, ct);
            ct.ThrowIfCancellationRequested();
            var artwork = _art.Find(file, tags.Picture);
            var name = Path.GetFileNameWithoutExtension(file.Name);
            var artist = tags.Artist ?? tags.AlbumArtist;
            if (tags.Title == null)
            {
                // "03 - Artist - Title" and "Artist - Title" without overwriting actual metadata.
                var pieces = name.Split(" - ", 3, StringSplitOptions.TrimEntries);
                if (pieces.Length >= 2 && int.TryParse(pieces[0], NumberStyles.None,
                        CultureInfo.InvariantCulture, out var n) && n is > 0 and <= 999)
                {
                    if (tags.TrackNumber == 0) tags.TrackNumber = n;
                    name = string.Join(" - ", pieces.Skip(1));
                }
                int split = name.IndexOf(" - ", StringComparison.Ordinal);
                if (split > 0 && split + 3 < name.Length)
                {
                    artist ??= name[..split].Trim();
                    name = name[(split + 3)..].Trim();
                }
            }
            if (string.IsNullOrWhiteSpace(name)) name = file.Name;
            string? directoryName = file.Directory?.Name;
            _rows.Add(new Track(file.FullName, tags.Title ?? name, artist ?? "Unknown artist",
                tags.Album ?? (string.IsNullOrWhiteSpace(directoryName) ? "Unknown album" : directoryName),
                tags.Duration, tags.Year, artwork, tags.TrackNumber, tags.DiscNumber, tags.AlbumArtist));
        }

        private void Report()
        {
            if (progress == null || _lastNotification.ElapsedMilliseconds < 150) return;
            progress.Report(new ScanProgress(_rows.Count, _skipped));
            _lastNotification.Restart();
        }

        private ScanResult Complete()
        {
            ct.ThrowIfCancellationRequested();
            progress?.Report(new ScanProgress(_rows.Count, _skipped));
            return new ScanResult(_rows.AsReadOnly(), _skipped);
        }
    }
}
