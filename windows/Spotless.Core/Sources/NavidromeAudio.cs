namespace Spotless.Core.Sources;

/// <summary>
/// Deletes abandoned buffers. TransferOwnership is only for the native playback coordinator:
/// it must release the file after the player's final handle closes.
/// </summary>
public sealed class NavidromeBuffer : IDisposable
{
    private string? _path;
    internal NavidromeBuffer(string path) => _path = path;

    public string TransferOwnership() => Interlocked.Exchange(ref _path, null)
        ?? throw new ObjectDisposedException(nameof(NavidromeBuffer));

    public void Dispose()
    {
        if (Interlocked.Exchange(ref _path, null) is not { } path) return;
        try { File.Delete(path); }
        catch (Exception e) when (LocalFiles.IsFileError(e)) { /* Playback coordinator also sweeps stale buffers. */ }
    }
}

public sealed partial class NavidromeSession
{
    public const long MaxAudioBytes = 512L * 1024 * 1024;

    // Fetch only on a play gesture. Reading one original into a private, transient file keeps
    // the key away from Media Foundation and the filesystem, and makes seeking independent
    // of range support. No URL, catalog filename or server-supplied path reaches the decoder.
    public Task<NavidromeBuffer> BufferAsync(NavidromeSong song, CancellationToken ct = default,
        IProgress<int>? progress = null)
    {
        RequireOwner(song);
        if (!song.Supported) throw new NavidromeError(NavidromeIssue.Format);
        if (song.Bytes > MaxAudioBytes) throw new NavidromeError(NavidromeIssue.Large);
        return RunAsync(async token =>
        {
            using var response = await RequestAsync("stream", token, ("id", song.Id), ("format", "raw")).ConfigureAwait(false);
            var headers = response.Content.Headers;
            string mime = headers.ContentType?.MediaType?.ToLowerInvariant() ?? "";
            if (mime is "application/json" or "text/json")
            {
                using var _ = await ReadEnvelopeAsync(response, token).ConfigureAwait(false);
                throw new NavidromeError(NavidromeIssue.Response);
            }
            if (!(mime.StartsWith("audio/", StringComparison.Ordinal) || mime is "application/octet-stream" or "video/mp4"))
                throw new NavidromeError(NavidromeIssue.Format);
            if (headers.ContentRange != null || (headers.ContentLength != null && song.Bytes != null && headers.ContentLength != song.Bytes))
                throw new NavidromeError(NavidromeIssue.Response);
            long? expected = headers.ContentLength ?? song.Bytes;
            if (expected > MaxAudioBytes) throw new NavidromeError(NavidromeIssue.Large);
            // Reject ambiguous EOF: an interrupted chunked response must not become a short song.
            if (expected is null or < 44) throw new NavidromeError(NavidromeIssue.Response);

            await using var stream = await response.Content.ReadAsStreamAsync(token).ConfigureAwait(false);
            using var idle = CancellationTokenSource.CreateLinkedTokenSource(token);
            var data = new byte[128 * 1024];
            idle.CancelAfter(TimeSpan.FromSeconds(30));
            await stream.ReadExactlyAsync(data.AsMemory(0, 44), idle.Token).ConfigureAwait(false);
            if (!Recognized(data, song.Suffix)) throw new NavidromeError(NavidromeIssue.Format);

            string folder = Path.Combine(Path.GetTempPath(), "Spotless-Navidrome");
            string path = Path.Combine(folder, $"{Guid.NewGuid():N}.{song.Suffix}");
            NavidromeBuffer? owned = null;
            try
            {
                await using (var output = OpenPrivateBuffer(folder, path))
                {
                    owned = new NavidromeBuffer(path);
                    int count = 44;
                    long received = 0;
                    int reported = -1;
                    do
                    {
                        received += count;
                        if (received > expected.Value) throw new NavidromeError(NavidromeIssue.Response);
                        try { await output.WriteAsync(data.AsMemory(0, count), token).ConfigureAwait(false); }
                        catch (IOException) { throw new NavidromeError(NavidromeIssue.Storage); }
                        int percent = (int)(received * 100 / expected.Value);
                        if (reported != percent) { progress?.Report(percent); reported = percent; }
                        idle.CancelAfter(TimeSpan.FromSeconds(30));
                        count = await stream.ReadAsync(data.AsMemory(), idle.Token).ConfigureAwait(false);
                    } while (count > 0);
                    if (received != expected.Value) throw new NavidromeError(NavidromeIssue.Response);
                    try { await output.FlushAsync(token).ConfigureAwait(false); }
                    catch (IOException) { throw new NavidromeError(NavidromeIssue.Storage); }
                }
                token.ThrowIfCancellationRequested();
                if (!LocalFiles.TryFile(path, out var file, MaxAudioBytes) || file.Length != expected.Value)
                    throw new NavidromeError(NavidromeIssue.Storage);
                var ready = owned;
                owned = null;
                return ready;
            }
            finally { owned?.Dispose(); }
        }, ct, timeoutSeconds: 300);
    }

    private static FileStream OpenPrivateBuffer(string directory, string path)
    {
        try
        {
            if (!LocalFiles.IsLocalPath(directory) || !LocalFiles.SafeParents(Directory.GetParent(directory)))
                throw new NavidromeError(NavidromeIssue.Storage);
            var folder = OperatingSystem.IsWindows()
                ? Directory.CreateDirectory(directory)
                : Directory.CreateDirectory(directory, UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
            if (!LocalFiles.SafeParents(folder)) throw new NavidromeError(NavidromeIssue.Storage);
            var options = new FileStreamOptions
            {
                Mode = FileMode.CreateNew, Access = FileAccess.Write, Share = FileShare.None,
                Options = FileOptions.Asynchronous | FileOptions.SequentialScan
            };
            if (!OperatingSystem.IsWindows()) options.UnixCreateMode = UnixFileMode.UserRead | UnixFileMode.UserWrite;
            return new FileStream(path, options);
        }
        catch (Exception e) when (LocalFiles.IsFileError(e)) { throw new NavidromeError(NavidromeIssue.Storage); }
    }

    // Container sanity only; these checks do not determine the decoded codec or claim lossless.
    private static bool Recognized(ReadOnlySpan<byte> start, string suffix) => suffix switch
    {
        "flac" => start.StartsWith("fLaC"u8) && (start[4] & 0x7F) == 0 && start[5] == 0 && start[6] == 0 && start[7] == 34
            && (start[18] | start[19] | (start[20] >> 4)) != 0,
        "m4a" => start[4..].StartsWith("ftyp"u8),
        "wav" => (start.StartsWith("RIFF"u8) || start.StartsWith("RF64"u8)) && start[8..].StartsWith("WAVE"u8),
        "aac" => start.StartsWith("ID3"u8) || start[0] == 0xFF && (start[1] & 0xF6) == 0xF0,
        "mp3" => start.StartsWith("ID3"u8) || start[0] == 0xFF && (start[1] & 0xE6) == 0xE2,
        _ => false
    };
}
