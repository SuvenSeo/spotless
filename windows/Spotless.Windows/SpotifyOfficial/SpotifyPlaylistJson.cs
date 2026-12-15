using System.Globalization;
using System.Text.Json;
using Spotless.Core;

namespace Spotless.Windows.SpotifyOfficial;

internal sealed partial class SpotifyPlaylistClient
{
    private const string ItemPath = "/v1/playlists/", ItemEnd = "/items";

    private static bool ValidId(string? value) => SpotifyArtworkUri.IsCatalogId(value);
    private static bool IsMetadataPath(string path)
    {
        if (path is "/v1/me" or PlaylistsPath) return true;
        return path.StartsWith(ItemPath, StringComparison.Ordinal) && path.EndsWith(ItemEnd, StringComparison.Ordinal) &&
            path.Length == ItemPath.Length + 22 + ItemEnd.Length && ValidId(path.Substring(ItemPath.Length, 22));
    }

    private static int NextOffset(JsonElement next, string path)
    {
        string prefix = Api + path + "?";
        string? url = next.ValueKind == JsonValueKind.String ? next.GetString() : null;
        if (url is not { Length: > 0 and <= 2048 } || !url.StartsWith(prefix, StringComparison.Ordinal) ||
            url.Contains('#') || url.Any(char.IsControl))
            throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
        var pairs = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (string pair in url[prefix.Length..].Split('&'))
        {
            int equals = pair.IndexOf('=');
            if (equals <= 0 || !pairs.TryAdd(pair[..equals], pair[(equals + 1)..]))
                throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
        }
        // Accept only the cursor in a single approved path with the requested limit, never fetch this URL.
        if (!pairs.TryGetValue("offset", out string? raw) || !int.TryParse(raw, NumberStyles.None, CultureInfo.InvariantCulture, out int offset) ||
            offset <= 0 || !pairs.TryGetValue("limit", out string? limit) || limit != PageSize.ToString(CultureInfo.InvariantCulture))
            throw new SpotifyLibraryException(SpotifyReadProblem.InvalidResponse);
        return offset;
    }

    private static SpotifyPlaylist? ParseHeader(JsonElement item, string account)
    {
        string? id = String(item, "id"), title = Label(item, "name");
        if (!ValidId(id) || title == null) return null;
        string? owner = Label(Object(item, "owner"), "display_name");
        var counts = Object(item, "items");
        if (counts.ValueKind == JsonValueKind.Undefined) counts = Object(item, "tracks");
        int? total = Int(counts, "total", out int n) && n >= 0 ? n : null;
        var tracks = new SpotifyCollection<SpotifyTrackSlot>(SpotifyReadStatus.NotRequested, [], total);
        return new(id!, title, owner, Link("playlist", id!), PickArtwork(item, 480), tracks, Label(item, "snapshot_id"), account);
    }

    private static SpotifyTrackSlot ParseTrack(JsonElement slot, int pos)
    {
        string? rawDate = String(slot, "added_at");
        DateTimeOffset? date = DateTimeOffset.TryParse(rawDate, CultureInfo.InvariantCulture, DateTimeStyles.None, out var time)
            ? time : null;
        if (slot.ValueKind != JsonValueKind.Object) return new(pos, null, null, null, null, null, SpotifyItemStatus.Unavailable);
        // If the documented current field is present and null it is explicitly unavailable.
        // Read the documented deprecated alias only if the current field is absent.
        if (!slot.TryGetProperty("item", out var item) && !slot.TryGetProperty("track", out item))
            return new(pos, null, null, null, null, null, SpotifyItemStatus.Unknown, AddedAt: date);
        if (item.ValueKind != JsonValueKind.Object)
            return new(pos, null, null, null, null, null, SpotifyItemStatus.Unavailable, AddedAt: date);
        string? title = Label(item, "name"), uri = String(item, "uri");
        if (Boolean(slot, "is_local") || Boolean(item, "is_local") || uri?.StartsWith("spotify:local:", StringComparison.Ordinal) == true)
            return new(pos, null, title, null, null, null, SpotifyItemStatus.LocalFile, AddedAt: date);
        if (String(item, "type") != "track")
            return new(pos, null, title, null, null, null, SpotifyItemStatus.Unsupported, AddedAt: date);
        string? id = String(item, "id"), artist = null;
        if (Object(item, "artists") is { ValueKind: JsonValueKind.Array } artists)
        {
            var creators = artists.EnumerateArray().Take(8).Select(e => Label(e, "name")).OfType<string>().ToArray();
            if (creators.Length > 0) artist = string.Join(", ", creators);
        }
        var albumData = Object(item, "album");
        string? album = Label(albumData, "name");
        string? albumId = String(albumData, "id");
        TimeSpan? duration = Int(item, "duration_ms", out int millis) && millis is >= 0 and <= 86_400_000
            ? TimeSpan.FromMilliseconds(millis) : null;
        bool restricted = String(Object(item, "restrictions"), "reason") is { Length: > 0 } ||
            Object(item, "is_playable").ValueKind == JsonValueKind.False;
        bool listed = ValidId(id) && title != null;
        return new(pos, listed ? id : null, title, artist, album, listed ? Link("track", id!) : null,
            restricted ? SpotifyItemStatus.Restricted : listed ? SpotifyItemStatus.Listed : SpotifyItemStatus.Unknown,
            duration, date, listed && !restricted ? PickArtwork(albumData, 160) : null,
            listed && !restricted && ValidId(albumId) ? albumId : null);
    }

    private static Uri Link(string type, string id) => new("https://open.spotify.com/" + type + "/" + id);

    private static Uri? PickArtwork(JsonElement item, int idealPixels)
    {
        if (Object(item, "images") is not { ValueKind: JsonValueKind.Array } images) return null;
        Uri? best = null;
        int bestRank = -1, bestSize = 0;
        foreach (var image in images.EnumerateArray().Take(8))
        {
            string? text = String(image, "url");
            if (text is not { Length: > 0 and <= 2048 } || !Uri.TryCreate(text, UriKind.Absolute, out var uri) ||
                !SpotifyArtworkUri.IsAllowed(uri)) continue;
            int side = Int(image,"width",out int w) && Int(image,"height",out int h) && w is >0 and <=4096 && h is >0 and <=4096
                ? Math.Min(w,h) : 0;
            // Prefer the closest adequate provider resolution, then the largest small copy.
            // Some playlists report URLs with unknown sizes; their first accepted image remains valid.
            int rank = side >= idealPixels ? 2 : side > 0 ? 1 : 0;
            if (rank > bestRank || rank == bestRank && (rank == 2 ? side < bestSize : side > bestSize))
                (best,bestRank,bestSize) = (uri,rank,side);
        }
        return best;
    }

    private static JsonElement Object(JsonElement parent, string name) =>
        parent.ValueKind == JsonValueKind.Object && parent.TryGetProperty(name, out var element) ? element : default;
    private static string? String(JsonElement parent, string name) =>
        Object(parent, name) is { ValueKind: JsonValueKind.String } value ? value.GetString() : null;
    private static string? Label(JsonElement parent, string name) =>
        String(parent, name) is { Length: > 0 and <= 512 } label &&
        !string.IsNullOrWhiteSpace(label) && !label.Any(char.IsControl) ? label : null;
    private static bool Boolean(JsonElement parent, string name) => Object(parent, name).ValueKind == JsonValueKind.True;
    private static bool Int(JsonElement parent, string name, out int number)
    {
        number = default;
        return Object(parent, name) is { ValueKind: JsonValueKind.Number } value && value.TryGetInt32(out number);
    }
}
