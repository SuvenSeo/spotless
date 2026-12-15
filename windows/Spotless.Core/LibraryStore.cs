using System.Text.Json;

namespace Spotless.Core;

public sealed class Playlist
{
    public Guid Id { get; set; } = Guid.NewGuid();
    public string Name { get; set; } = "New playlist";
    public List<string> TrackIds { get; set; } = [];
}

public sealed class LibraryState
{
    public List<string> Folders { get; set; } = [];
    public List<string> Files { get; set; } = [];
    public HashSet<string> Favorites { get; set; } = new(LibraryIndex.PathComparer);
    public List<Playlist> Playlists { get; set; } = [];
    public Dictionary<string, string> Settings { get; set; } = [];
    public QueueSnapshot Queue { get; set; } = new();

    internal LibraryState Snapshot()
    {
        var queue = Queue ?? new QueueSnapshot();
        return new LibraryState
        {
            Folders = [.. Folders], Files = [.. Files],
            Favorites = new(Favorites, LibraryIndex.PathComparer),
            Settings = new(Settings),
            Playlists = Playlists.Select(p => new Playlist
            {
                Id = p.Id, Name = p.Name, TrackIds = [.. p.TrackIds]
            }).ToList(),
            Queue = new QueueSnapshot
            {
                CurrentId = queue.CurrentId, Repeat = queue.Repeat, Shuffle = queue.Shuffle,
                Items = [.. queue.Items], OriginalOrder = [.. queue.OriginalOrder]
            }
        };
    }

    // Never discard offline paths: removable drives can come back.
    internal void Normalize()
    {
        Folders = Clean(Folders).Distinct(LibraryIndex.PathComparer).ToList();
        Files = Clean(Files).Distinct(LibraryIndex.PathComparer).ToList();
        Favorites = new(Clean(Favorites), LibraryIndex.PathComparer);
        Settings = (Settings ?? []).Where(p => p.Value != null).ToDictionary(p => p.Key, p => p.Value);
        Playlists = (Playlists ?? []).Where(p => p != null).ToList();
        var ids = new HashSet<Guid>();
        foreach (var playlist in Playlists)
        {
            if (playlist.Id == Guid.Empty || !ids.Add(playlist.Id))
                do { playlist.Id = Guid.NewGuid(); } while (!ids.Add(playlist.Id));
            if (string.IsNullOrWhiteSpace(playlist.Name)) playlist.Name = "New playlist";
            playlist.TrackIds = Clean(playlist.TrackIds).ToList();
        }
        var queue = new PlaybackQueue();
        queue.Restore(Queue);
        Queue = queue.Snapshot();
    }

    private static IEnumerable<string> Clean(IEnumerable<string>? paths) =>
        (paths ?? []).Where(path => !string.IsNullOrWhiteSpace(path));
}

/// <summary>
/// Local JSON store. A snapshot is captured on the caller's thread before queuing I/O.
/// Temporary writes never touch the user's music or overwrite a readable file in place.
/// </summary>
public sealed class LibraryStore
{
    private const int MaxBytes = 64 * 1024 * 1024;
    private readonly SemaphoreSlim _gate = new(1, 1);
    private readonly string _directory;
    private readonly string _file;
    private readonly string _backup;
    private bool _recoveredBackup;

    public LibraryStore(string directory)
    {
        ArgumentException.ThrowIfNullOrWhiteSpace(directory);
        _directory = Path.GetFullPath(directory);
        _file = Path.Combine(_directory, "library.json");
        _backup = _file + ".bak";
    }

    public async Task<LibraryState> LoadAsync(CancellationToken ct = default)
    {
        await _gate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            return await Task.Run(async () =>
            {
                bool unreadable = false;
                foreach (string path in new[] { _file, _backup })
                {
                    ct.ThrowIfCancellationRequested();
                    try
                    {
                        await using var file = new FileStream(path, FileMode.Open, FileAccess.Read, FileShare.Read | FileShare.Delete,
                            65536, FileOptions.Asynchronous | FileOptions.SequentialScan);
                        if (file.Length > MaxBytes) throw new InvalidDataException("Library exceeds 64 MiB.");
                        var state = await JsonSerializer.DeserializeAsync<LibraryState>(file, cancellationToken: ct)
                            .ConfigureAwait(false) ?? throw new JsonException("Missing library state.");
                        state.Normalize();
                        _recoveredBackup = path == _backup;
                        return state;
                    }
                    catch (FileNotFoundException) { }
                    catch (DirectoryNotFoundException) { }
                    catch (Exception error) when (error is JsonException or InvalidDataException or IOException or UnauthorizedAccessException)
                    {
                        unreadable = true;
                    }
                }
                if (unreadable)
                    throw new InvalidDataException("The library and its backup could not be read. No music files were changed.");
                return new LibraryState();
            }, ct).ConfigureAwait(false);
        }
        finally { _gate.Release(); }
    }

    public async Task SaveAsync(LibraryState state, CancellationToken ct = default)
    {
        ArgumentNullException.ThrowIfNull(state);
        ct.ThrowIfCancellationRequested();
        var snapshot = state.Snapshot();
        await _gate.WaitAsync(ct).ConfigureAwait(false);
        try
        {
            await Task.Run(async () =>
            {
                Directory.CreateDirectory(_directory);
                var temporary = Path.Combine(_directory, $"library-{Guid.NewGuid():N}.tmp");
                try
                {
                    await using (var output = new FileStream(temporary, FileMode.CreateNew, FileAccess.Write,
                        FileShare.None, 65536, FileOptions.Asynchronous | FileOptions.SequentialScan))
                    {
                        await JsonSerializer.SerializeAsync(output, snapshot, cancellationToken: ct).ConfigureAwait(false);
                        if (output.Position > MaxBytes) throw new InvalidDataException("Library exceeds 64 MiB.");
                        output.Flush(flushToDisk: true);
                    }
                    ct.ThrowIfCancellationRequested();
                    // Never rotate a known-corrupt primary into the sole good backup.
                    if (_recoveredBackup) File.Move(temporary, _file, overwrite: true);
                    else if (File.Exists(_file)) File.Replace(temporary, _file, _backup);
                    else File.Move(temporary, _file);
                    _recoveredBackup = false;
                }
                finally
                {
                    try { File.Delete(temporary); }
                    catch (Exception error) when (error is IOException or UnauthorizedAccessException) { }
                }
            }, ct).ConfigureAwait(false);
        }
        finally { _gate.Release(); }
    }
}
