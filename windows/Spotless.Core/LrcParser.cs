using System.Globalization;
using System.Text;
using System.Text.RegularExpressions;

namespace Spotless.Core;

public sealed record LyricLine(TimeSpan Time, string Text);

public static class LrcParser
{
    private const int MaxBytes = 2 * 1024 * 1024;
    private const int MaxCues = 32_768;
    private static readonly Regex WordStamp = new(@"<\d{1,4}:\d{1,2}(?:[.:]\d{1,3})?>",
        RegexOptions.NonBacktracking | RegexOptions.CultureInvariant);

    public static Task<IReadOnlyList<LyricLine>> LoadAsync(string audioPath, CancellationToken ct = default)
    {
        if (ct.IsCancellationRequested) return Task.FromCanceled<IReadOnlyList<LyricLine>>(ct);
        if (string.IsNullOrWhiteSpace(audioPath)) return Task.FromResult<IReadOnlyList<LyricLine>>([]);
        return LoadFileAsync(Path.ChangeExtension(audioPath, ".lrc"), ct);
    }

    public static Task<IReadOnlyList<LyricLine>> LoadFileAsync(string lyricPath, CancellationToken ct = default) =>
        Task.Run<IReadOnlyList<LyricLine>>(async () =>
        {
            try
            {
                if (!string.Equals(Path.GetExtension(lyricPath), ".lrc", StringComparison.OrdinalIgnoreCase)
                    || !LocalFiles.TryFile(lyricPath, out var file, MaxBytes)) return [];
                await using var source = new FileStream(file.FullName, FileMode.Open, FileAccess.Read,
                    FileShare.ReadWrite | FileShare.Delete, 16_384, FileOptions.Asynchronous | FileOptions.SequentialScan);
                long size = source.Length;
                if (size <= 0 || size > MaxBytes) return [];
                var bytes = new byte[(int)size];
                await source.ReadExactlyAsync(bytes, ct).ConfigureAwait(false);
                using var reader = new StreamReader(new MemoryStream(bytes), Encoding.UTF8, detectEncodingFromByteOrderMarks: true);
                return Parse(await reader.ReadToEndAsync(ct).ConfigureAwait(false), ct);
            }
            catch (Exception error) when (LocalFiles.IsFileError(error)) { return []; }
        }, ct);

    public static IReadOnlyList<LyricLine> Parse(string text) => Parse(text, CancellationToken.None);

    private static IReadOnlyList<LyricLine> Parse(string text, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(text) || text.Length > MaxBytes) return [];
        var entries = new List<LyricLine>();
        using var reader = new StringReader(text);
        int offset = 0;
        while (entries.Count < MaxCues && reader.ReadLine() is { } raw)
        {
            ct.ThrowIfCancellationRequested();
            if (raw.Length > 16_384) continue;
            var line = raw.AsSpan().TrimStart('\uFEFF').Trim();
            var stamps = new List<TimeSpan>();
            while (line.StartsWith("[") && line.IndexOf(']') is > 0 and var end)
            {
                var marked = line;
                var tag = line[1..end].Trim();
                line = line[(end + 1)..].TrimStart();
                if (tag.StartsWith("offset:", StringComparison.OrdinalIgnoreCase)
                    && int.TryParse(tag[7..].Trim(), NumberStyles.Integer, CultureInfo.InvariantCulture, out int milliseconds))
                    offset = milliseconds;
                else if (TryTime(tag, out var time))
                {
                    if (stamps.Count >= 128) break;
                    stamps.Add(time);
                }
                else if (stamps.Count > 0)
                {
                    // A bracketed lyric or stage direction after a timestamp is content.
                    line = marked;
                    break;
                }
            }
            if (stamps.Count == 0 || line.IsEmpty) continue;
            string lyric = WordStamp.Replace(line.ToString(), "").Trim();
            if (lyric.Length == 0) continue;
            foreach (var time in stamps)
            {
                if (entries.Count == MaxCues) break;
                entries.Add(new LyricLine(time, lyric));
            }
        }
        return entries.OrderBy(entry => entry.Time)
            .Select(entry => entry with { Time = TimeSpan.FromMilliseconds(Math.Max(0, entry.Time.TotalMilliseconds + offset)) })
            .ToArray();

    }

    private static bool TryTime(ReadOnlySpan<char> tag, out TimeSpan time)
    {
        time = default;
        int split = tag.IndexOf(':');
        if (split is < 1 or > 5 || !int.TryParse(tag[..split], NumberStyles.None, CultureInfo.InvariantCulture, out var minutes))
            return false;
        var rest = tag[(split + 1)..];
        int divider = rest.IndexOfAny('.', ':', ',');
        var secondsText = divider < 0 ? rest : rest[..divider];
        if (secondsText.Length is < 1 or > 2
            || !int.TryParse(secondsText, NumberStyles.None, CultureInfo.InvariantCulture, out var seconds) || seconds >= 60)
            return false;
        int fraction = 0;
        if (divider >= 0)
        {
            var digits = rest[(divider + 1)..];
            if (digits.Length is < 1 or > 3 || !int.TryParse(digits, NumberStyles.None, CultureInfo.InvariantCulture, out fraction))
                return false;
            fraction *= digits.Length == 1 ? 100 : digits.Length == 2 ? 10 : 1;
        }
        time = TimeSpan.FromMilliseconds((minutes * 60L + seconds) * 1000 + fraction);
        return true;
    }

    public static int FindIndex(IReadOnlyList<LyricLine> lines, TimeSpan position)
    {
        int low = 0, high = lines.Count;
        while (low < high)
        {
            int middle = low + (high - low) / 2;
            if (lines[middle].Time <= position) low = middle + 1;
            else high = middle;
        }
        return low - 1;
    }
}
