namespace Spotless.Windows.YouTube;

// The pasted URL is an input format, never a WebView navigation target. Keep
// only the video ID. In particular, don’t forward tracking, playlists or tokens.
internal sealed class YouTubeLink
{
    internal const string AppHost = "spotless.windows"; // app.manifest and registered shortcut ID
    internal const string LocalPage = "https://" + AppHost + "/player.html";
    internal const string Terms = "https://www.youtube.com/t/terms";
    internal const string GooglePolicy = "https://policies.google.com/privacy";
    internal const int MaxLength = 4096;
    internal string Id { get; }
    internal string Page => LocalPage + "#" + Id;
    internal Uri Watch => new("https://www.youtube.com/watch?v=" + Id);
    private YouTubeLink(string id) => Id = id;

    internal static YouTubeLink? Parse(string? text)
    {
        if (string.IsNullOrWhiteSpace(text) || text.Length > MaxLength) return null;
        string input = text.Trim();
        if (!input.StartsWith("https://", StringComparison.OrdinalIgnoreCase) ||
            input.Any(x => x < '!' || x > '~' || x == '\\') ||
            !Uri.TryCreate(input, UriKind.Absolute, out var uri) ||
            !uri.IsDefaultPort || uri.UserInfo.Length != 0) return null;
        // Examine the original path rather than accepting normalized traversal,
        // encoded slashes or ambiguous authorities from a pasted URL.
        int pathStart = input.IndexOf('/',8);
        if (pathStart < 0 || !input.AsSpan(8, pathStart - 8).Equals(uri.Host, StringComparison.OrdinalIgnoreCase)) return null;
        string path = input[pathStart..].Split('?', '#')[0];
        string? id = null;
        switch (uri.Host)
        {
            case "youtu.be":
                id = path[1..];
                break;
            case "youtube.com":
            case "www.youtube.com":
            case "m.youtube.com":
            case "music.youtube.com":
                if (path == "/watch")
                {
                    foreach (string pair in uri.Query.TrimStart('?').Split('&'))
                    {
                        if (!pair.StartsWith("v=",StringComparison.Ordinal)) continue;
                        if (id != null) return null;
                        id = pair[2..];
                    }
                }
                else if (path.Split('/') is ["", "shorts" or "embed" or "live", var video])
                    id = video;
                break;
            case "www.youtube-nocookie.com":
                if (path.Split('/') is ["", "embed", var embedded]) id = embedded;
                break;
        }
        return id is { Length: 11 } && id.All(x => char.IsAsciiLetterOrDigit(x) || x is '-' or '_')
            ? new YouTubeLink(id) : null;
    }

    internal static Uri? ExternalTarget(bool userInitiated,string? address) =>
        userInitiated && address is { Length: >0 and <=8192 } &&
        Uri.TryCreate(address,UriKind.Absolute,out var uri) && uri.Scheme == Uri.UriSchemeHttps &&
        uri.IsDefaultPort && uri.UserInfo.Length == 0 && !uri.IsLoopback ? uri : null;

    internal static string? Status(string? message) => message switch
    {
        "ready" => "Choose Play in the YouTube player.",
        "playing" => "Playing on YouTube",
        "paused" => "Paused",
        "ended" => "Video finished",
        "buffering" => "Buffering…",
        "error:2" => "YouTube couldn’t identify that video. Check the link.",
        "error:5" => "YouTube couldn’t play this format here. Try another video.",
        "error:100" => "This video is private or no longer available.",
        "error:101" or "error:150" => "The owner doesn’t allow this video in other apps. Try another link.",
        "error:153" => "YouTube couldn’t verify this build’s identity. Check for a Spotless update.",
        "error" => "YouTube couldn’t play this video. Check its availability or try another.",
        "timeout" => "YouTube didn’t respond. Check your connection and try Load again.",
        "hidden" => "Video stopped when the player was hidden. Choose Load to reopen it.",
        "small" => "Enlarge the window to see all YouTube controls, then choose Load.",
        _ => null
    };
}
