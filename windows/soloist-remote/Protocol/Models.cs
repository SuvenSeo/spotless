using System.Globalization;
using System.Net;
using System.Net.WebSockets;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace RoomDial.Protocol;

// No host field in the public API, no background endpoint discovery and no credential access.
public static class SoloistEndpoint
{
    public static ushort Discover() => FromDirectory(Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "soloist", "data"));

    internal static ushort FromDirectory(string directory)
    {
        if (string.IsNullOrWhiteSpace(directory) || !Path.IsPathFullyQualified(directory)
            || directory.StartsWith(@"\\", StringComparison.Ordinal))
            throw new InvalidDataException("Choose a local data directory.");
        var dir = new DirectoryInfo(directory);
        if (dir.Attributes.HasFlag(FileAttributes.ReparsePoint)
            || dir.Parent is null || dir.Parent.Attributes.HasFlag(FileAttributes.ReparsePoint))
            throw new InvalidDataException("Local discovery files must not be links.");
        if (Read("ws.addr") != "127.0.0.1" || !ushort.TryParse(Read("ws.port"), NumberStyles.None,
            CultureInfo.InvariantCulture, out var port) || port < 1024)
            throw new InvalidDataException("Start Soloist with --ws 127.0.0.1:0.");
        return port;

        string Read(string name)
        {
            string file = Path.Combine(directory, name);
            if ((File.GetAttributes(file) & (FileAttributes.Directory | FileAttributes.ReparsePoint)) != 0)
                throw new InvalidDataException("Cannot follow a link.");
            using var input = new FileStream(file, FileMode.Open, FileAccess.Read, FileShare.ReadWrite);
            if (input.Length is < 1 or > 32) throw new InvalidDataException("Invalid discovery file.");
            Span<byte> bytes = stackalloc byte[(int)input.Length];
            input.ReadExactly(bytes);
            if (input.ReadByte() != -1) throw new InvalidDataException("Discovery endpoint changed.");
            return System.Text.Encoding.ASCII.GetString(bytes).TrimEnd('\r', '\n');
        }
    }
}

public sealed record Item(string Uri, string Title, string Artist, string? Cover, int DurationMs, string Ratings)
{
    // Parse, don't launch or forward, user-supplied links. No tracking parameters leave the app.
    private static readonly Regex Link = new(
        @"\A(?:spotify:(track|album|playlist):([A-Za-z0-9]{22})|https://open\.spotify\.com/(?:intl-[a-z]{2}/)?(track|album|playlist)/([A-Za-z0-9]{22})(?:\?[A-Za-z0-9_\-=&%]+)?)\z",
        RegexOptions.CultureInvariant | RegexOptions.NonBacktracking);
    public static string? Parse(string? value)
    {
        if (value is not { Length: >0 and <=512 }) return null;
        var m = Link.Match(value.Trim());
        return !m.Success ? null : m.Groups[1].Success
            ? $"spotify:{m.Groups[1].Value}:{m.Groups[2].Value}"
            : $"spotify:{m.Groups[3].Value}:{m.Groups[4].Value}";
    }
    public string? ServiceUrl => Parse(Uri) is { } valid ?
        "https://open.spotify.com/" + valid[8..].Replace(':','/') : null;
    public static bool SafeCover(string? url) => url is {Length: >0 and <=180}
        && Regex.IsMatch(url, @"\Ahttps://i\.scdn\.co/image/[a-fA-F0-9]{32,128}\z", RegexOptions.CultureInvariant);
}

[Flags]
public enum Control { None = 0, Pause = 1, Play = 2, SkipNext = 4, SkipPrev = 8, Seek = 16, Activate = 32, Queue = 64 }
public enum Phase { Disconnected, WaitingForPairing, Reading, Inactive, Idle, Buffering, Playing, Paused, Restricted }
public sealed record Snapshot(long Generation, Phase Phase, string Device, Item? Current = null,
    Control Actions = Control.None, int PositionMs = 0, long Anchor = 0, double Speed = 0, int? Upcoming = null)
{
    public bool Allowed(Control action) => (Actions & action) == action && action != Control.None;
    public int Position(long now)
    {
        if (Current is not { DurationMs: >0 }) return 0;
        // Do not let a clock adjustment move playback past the bounds of the item.
        double elapsed = Phase == Phase.Playing ? Math.Max(0d, (double)now - Anchor) * Speed : 0;
        return (int)Math.Clamp(PositionMs + elapsed, 0, Current.DurationMs);
    }
}

// The adapter returns events, not music bytes. Snapshots expire on disconnection or account change.
// Unknown events are ignored; invalid snapshots terminate the transport rather than leaving stale controls.
internal sealed class State
{
    private bool _loggedIn;
    private bool _authSeen;
    private bool _refreshPending;
    public Snapshot Value { get; private set; } = new(0,Phase.Disconnected,"");

    public void Reset()
    {
        _loggedIn = _authSeen = _refreshPending = false;
        Value = new(Value.Generation + 1, Phase.Disconnected, "");
    }

    public (bool Refresh, string? Notice) Apply(ReadOnlyMemory<byte> message)
    {
        using var doc = JsonDocument.Parse(message, new JsonDocumentOptions { MaxDepth=24 });
        var root = doc.RootElement;
        var type = Text(root,"type",48) ?? throw new InvalidDataException("Event type missing.");
        if (!_authSeen && type != "auth_state") throw new InvalidDataException("Expected authentication state.");
        if (type == "auth_state")
        {
            _authSeen = true;
            _loggedIn = Boolean(root,"logged_in");
            bool active = Boolean(root,"is_active");
            _refreshPending = _loggedIn;
            Value = new(Value.Generation + 1, _loggedIn ? Phase.Reading : Phase.WaitingForPairing, Text(root,"device_name",200) ?? "This PC");
            if (_loggedIn && !active) Value = Value with { Phase=Phase.Inactive, Actions=Control.Activate };
            return (_loggedIn, null);
        }
        if (!_loggedIn) return (false,null);
        if (type == "error") return (false,"Soloist declined the request. Check pairing and playback permissions.");
        if (type == "command_result") return (false,"Accepted. Waiting for playback status.");
        if (type == "playback_state")
        {
            _refreshPending = false;
            string name = Value.Device;
            long generation = Value.Generation + 1;
            if (!Boolean(root, "is_active"))
            {
                Value = new(generation,Phase.Inactive,name,Actions:Control.Activate);
                return (false,null);
            }
            var phase = Text(root,"status",16) switch {
                "playing"=>Phase.Playing, "paused"=>Phase.Paused, "buffering"=>Phase.Buffering,
                "idle"=>Phase.Idle, _ => Phase.Restricted
            };
            var current = ParseTrack(Get(root,"item"));
            var actions = Actions(Get(root,"available_actions"));
            if (phase == Phase.Idle) { current=null; actions &= Control.Play; }
            else if (current is null || phase == Phase.Restricted) { phase=Phase.Restricted; actions=Control.None; current=null; }
            else if (current.DurationMs <= 0) actions &= ~Control.Seek;
            Value = WithPosition(new(generation, phase, name, current, actions, Upcoming:Value.Upcoming), Get(root,"position"));
            return (false,null);
        }
        if (type == "device_changed")
        {
            string name = Text(root,"device_name",200) ?? Value.Device;
            if (!Boolean(root,"is_active"))
            {
                Value = new(Value.Generation+1,Phase.Inactive,name,Actions:Control.Activate);
                _refreshPending = false;
                return (false,null);
            }
            Value = new(Value.Generation+1,Phase.Reading,name);
            return Refresh();
        }
        if (Value.Phase == Phase.Inactive) return (false,null);
        if (type == "position_sync" && Value.Current != null)
            Value = WithPosition(Value, Get(root,"position"));
        if (type == "queue_changed" && Get(root,"upcoming") is {ValueKind: JsonValueKind.Array} remaining)
            Value = Value with { Upcoming=remaining.GetArrayLength() };
        if (type is "track_changed" or "playback_changed" or "context_changed" or "options_changed")
        {
            // Never apply previous play/seek permissions to another item.
            Value = new(Value.Generation+1,Phase.Reading,Value.Device,Upcoming:type=="track_changed"?null:Value.Upcoming);
            return Refresh();
        }
        return (false,null);
    }

    private (bool,string?) Refresh()
    {
        if (_refreshPending) return (false,null);
        _refreshPending = true;
        return (true,null);
    }

    private static Snapshot WithPosition(Snapshot s, JsonElement value)
    {
        var speed = Get(value,"speed");
        long now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        long anchor = Get(value,"timestamp_ms") is {ValueKind: JsonValueKind.Number} t && t.TryGetInt64(out var a)
            && a > now - 604800000L && a < now + 30000 ? a : now;
        return s with { PositionMs = Number(value,"position_ms"), Anchor = anchor,
            Speed = speed.ValueKind == JsonValueKind.Number && speed.TryGetDouble(out double v)
                && v is >=0 and <=4 ? v : 0 };
    }
    private static Item? ParseTrack(JsonElement e)
    {
        if (Text(e,"entity_type",24)!="track" || Item.Parse(Text(e,"uri",128)) is not { } uri
            || !uri.StartsWith("spotify:track:",StringComparison.Ordinal)) return null;
        var d=Get(e,"decorations");
        string? title=Text(Get(d,"identity"),"name",1024);
        if (title == null) return null;
        var creators=Get(d,"creators");
        var artists=creators.ValueKind == JsonValueKind.Array
            ? string.Join(", ", creators.EnumerateArray().Take(24).Select(c=>Text(Get(Get(Get(c,"entity"),"decorations"),"identity"),"name",512)).OfType<string>())
            : "";
        var artwork=Get(Get(d,"visual_identity"),"cover");
        string? cover=artwork.ValueKind == JsonValueKind.Array
            ? artwork.EnumerateArray().Take(12)
                .OrderByDescending(img=>Text(img,"size",16) switch {"xlarge"=>4,"large"=>3,"default"=>2,_=>1})
                .Select(img=>Text(img,"url",180)).FirstOrDefault(Item.SafeCover) : null;
        var playback=Get(d,"playback");
        var labels=Get(playback,"content_ratings");
        var ratings=labels.ValueKind == JsonValueKind.Array ?
            string.Join(" · ",labels.EnumerateArray().Take(12)
                .Where(label=>label.ValueKind==JsonValueKind.String).Select(label=>label.GetString())
                .Where(value=>value is { Length: >0 and <=128 } && !value.Any(char.IsControl))) : "";
        return new(uri, title, artists, cover, Number(playback,"duration_ms"), ratings);
    }
    private static JsonElement Get(JsonElement e,string key) => e.ValueKind==JsonValueKind.Object &&
        e.TryGetProperty(key,out var v) ? v : default;
    private static string? Text(JsonElement e,string key,int max)
    {
        if (Get(e,key) is not { ValueKind:JsonValueKind.String } s || s.GetString() is not { Length:>0 } t ||
            t.Length>max || t.Any(char.IsControl)) return null;
        return t;
    }
    private static int Number(JsonElement e,string key) => Get(e,key) is {ValueKind:JsonValueKind.Number} n &&
        n.TryGetInt32(out var i) && i>0 ? i : 0;
    private static bool Boolean(JsonElement e,string key) => Get(e,key).ValueKind switch
    {
        JsonValueKind.True=>true, JsonValueKind.False=>false, _=>throw new InvalidDataException("Invalid session state.")
    };
    private static Control Actions(JsonElement e)
    {
        if(e.ValueKind!=JsonValueKind.Object) return Control.None;
        Control result=Control.None;
        foreach(var prop in e.EnumerateObject())
            if(prop.Value.ValueKind==JsonValueKind.Object)
                result |= prop.Name switch {
                    "play"=>Control.Play, "pause"=>Control.Pause, "seek"=>Control.Seek, "skip_next"=>Control.SkipNext,
                    "skip_prev"=>Control.SkipPrev, "add_to_queue"=>Control.Queue, _=>Control.None
                };
        return result;
    }

    public byte[] MakeCommand(Control action, long generation, string? link=null, int? position=null)
    {
        if (generation!=Value.Generation || !Value.Allowed(action)) throw new InvalidOperationException("Playback changed or the action is unavailable.");
        string? uri=Item.Parse(link);
        if (link!=null && uri==null) throw new ArgumentException("Use a Spotify track, album, or playlist link.");
        if (action==Control.Queue && (uri==null || !uri.StartsWith("spotify:track:",StringComparison.Ordinal)))
            throw new ArgumentException("Queue accepts a single Spotify track.");
        if (action==Control.Seek && (!position.HasValue || position<0 || Value.Current==null || position>=Value.Current.DurationMs))
            throw new ArgumentOutOfRangeException(nameof(position));
        var name=action switch {
            Control.Play=>"play", Control.Pause=>"pause", Control.Seek=>"seek", Control.SkipNext=>"skip_next",
            Control.SkipPrev=>"skip_prev", Control.Activate=>"activate", Control.Queue=>"add_to_queue",
            _=>throw new InvalidOperationException("Unknown control.")
        };
        return action switch {
            Control.Play or Control.Queue when uri!=null=>JsonSerializer.SerializeToUtf8Bytes(new { type="command",command=name,uri }),
            Control.Seek => JsonSerializer.SerializeToUtf8Bytes(new { type="command",command=name,position_ms=position }),
            _=>JsonSerializer.SerializeToUtf8Bytes(new {type="command",command=name})
        };
    }
}
