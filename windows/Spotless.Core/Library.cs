using System.Globalization;
using System.Text;
using System.Runtime.CompilerServices;

namespace Spotless.Core;

/// <summary>Read-only local media. Id is the absolute audio path, never a provider URL.</summary>
public sealed record Track(string Path, string Title, string Artist, string Album,
    TimeSpan Duration, int Year = 0, string? ArtPath = null, int TrackNumber = 0,
    int DiscNumber = 0, string? AlbumArtist = null)
{
    public string Id => Path;
}

public sealed record Album(string Title, string Artist, int Year, string? ArtPath, IReadOnlyList<Track> Tracks);
public sealed record Artist(string Name, string? ArtPath, IReadOnlyList<Track> Tracks);
public sealed record ScanResult(IReadOnlyList<Track> Tracks, int Skipped);
public sealed record ScanProgress(int Scanned, int Skipped);

/// <summary>Music library views; original strings, diacritics and native scripts are preserved for display.</summary>
public static class LibraryIndex
{
    public static StringComparer PathComparer =>
        OperatingSystem.IsWindows() ? StringComparer.OrdinalIgnoreCase : StringComparer.Ordinal;

    // Rebuilding a view or typing another letter must not regroup/sort or
    // normalize every song. Invalidate on any edit, even equal-length rescans.
    // The weak key keeps the catalog alive only as long as its owner.
    private static readonly ConditionalWeakTable<IReadOnlyList<Track>, Catalog> Catalogs = new();

    private sealed class Catalog
    {
        public Track[] Rows = [];
        public string[]? Terms;
        public IReadOnlyList<Album>? Albums;
        public IReadOnlyList<Artist>? Artists;

        public void Refresh(IReadOnlyList<Track> source)
        {
            if (source.Count == Rows.Length)
            {
                int index = 0;
                while (index < Rows.Length && ReferenceEquals(Rows[index], source[index])) index++;
                if (index == Rows.Length) return;
            }
            Rows = source.ToArray();
            Terms = null;
            Albums = null;
            Artists = null;
        }
    }

    private static T ReadView<T>(IEnumerable<Track> tracks, Func<Catalog, T> read)
    {
        if (tracks is not IReadOnlyList<Track> list) return read(new Catalog { Rows = tracks.ToArray() });
        var catalog = Catalogs.GetValue(list, static _ => new Catalog());
        lock (catalog)
        {
            catalog.Refresh(list);
            return read(catalog);
        }
    }

    public static IReadOnlyList<Track> Search(IEnumerable<Track> tracks, string query)
    {
        var tokens = Normalize(query).Split((char[]?)null, StringSplitOptions.RemoveEmptyEntries);
        if (tokens.Length == 0) return tracks.ToArray();
        return ReadView(tracks, catalog =>
        {
            var terms = catalog.Terms ??= catalog.Rows.Select(track => Normalize(
                $"{track.Title} {track.Artist} {track.Album} {track.AlbumArtist} {Path.GetFileName(track.Path)}"
                + (track.Year > 0 ? $" {track.Year}" : ""))).ToArray();
            var result = new List<Track>();
            for (int i = 0; i < terms.Length; i++)
            {
                bool match = true;
                foreach (string token in tokens)
                {
                    if (terms[i].Contains(token, StringComparison.Ordinal)) continue;
                    match = false;
                    break;
                }
                if (match) result.Add(catalog.Rows[i]);
            }
            return result;
        });
    }

    public static IReadOnlyList<Album> Albums(IEnumerable<Track> tracks) =>
        ReadView(tracks, static catalog => catalog.Albums ??= Array.AsReadOnly(GroupAlbums(catalog.Rows)));

    public static IReadOnlyList<Artist> Artists(IEnumerable<Track> tracks) =>
        ReadView(tracks, static catalog => catalog.Artists ??= Array.AsReadOnly(GroupArtists(catalog.Rows)));

    private static Album[] GroupAlbums(IEnumerable<Track> tracks) =>
        tracks.GroupBy(AlbumKey)
            .Select(group =>
            {
                var rows = group.OrderBy(t => t.DiscNumber).ThenBy(t => t.TrackNumber)
                    .ThenBy(t => t.Title, StringComparer.CurrentCultureIgnoreCase).ThenBy(t => t.Path, PathComparer).ToArray();
                var first = rows[0];
                return new Album(first.Album, MainArtist(first), rows.Max(t => t.Year),
                    rows.FirstOrDefault(t => t.ArtPath != null)?.ArtPath, Array.AsReadOnly(rows));
            })
            .OrderBy(a => a.Title, StringComparer.CurrentCultureIgnoreCase)
            .ThenBy(a => a.Artist, StringComparer.CurrentCultureIgnoreCase).ToArray();

    private static Artist[] GroupArtists(IEnumerable<Track> tracks) =>
        tracks.GroupBy(t => t.Artist, StringComparer.OrdinalIgnoreCase)
            .Select(group =>
            {
                var rows = group.OrderByDescending(t => t.Year)
                    .ThenBy(t => t.Album, StringComparer.CurrentCultureIgnoreCase)
                    .ThenBy(t => t.DiscNumber).ThenBy(t => t.TrackNumber)
                    .ThenBy(t => t.Title, StringComparer.CurrentCultureIgnoreCase).ToArray();
                return new Artist(group.Key, rows.FirstOrDefault(t => t.ArtPath != null)?.ArtPath, Array.AsReadOnly(rows));
            })
            .OrderBy(a => a.Name, StringComparer.CurrentCultureIgnoreCase).ToArray();

    private static string MainArtist(Track track) =>
        string.IsNullOrWhiteSpace(track.AlbumArtist) ? track.Artist : track.AlbumArtist;

    private static (string Artist, string Name) AlbumKey(Track t) =>
        (MainArtist(t).ToUpperInvariant(), t.Album.ToUpperInvariant());

    private static string Normalize(string? input)
    {
        if (string.IsNullOrEmpty(input)) return string.Empty;
        var output = new StringBuilder(input.Length);
        // Fold accents on Latin characters only. Removing all combining marks
        // would strip meaningful vowels/viramas from Tamil and Hindi names.
        var latin = false;
        string normalized;
        try { normalized = input.Normalize(NormalizationForm.FormD); }
        catch (ArgumentException) { normalized = input; } // incomplete IME input
        foreach (var c in normalized)
        {
            if (CharUnicodeInfo.GetUnicodeCategory(c) == UnicodeCategory.NonSpacingMark)
            {
                if (!latin) output.Append(c);
                continue;
            }
            latin = char.IsAsciiLetter(c);
            output.Append(char.IsLetterOrDigit(c) || char.IsSurrogate(c)
                || CharUnicodeInfo.GetUnicodeCategory(c) == UnicodeCategory.SpacingCombiningMark
                    ? char.ToUpperInvariant(c) : ' ');
        }
        return output.ToString();
    }
}
