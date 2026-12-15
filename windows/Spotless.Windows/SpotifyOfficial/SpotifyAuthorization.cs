using System.Diagnostics;
using System.Globalization;
using System.Net;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;

namespace Spotless.Windows.SpotifyOfficial;

/// <summary>In-memory, single-use authorization request. No credentials are collected by the app.</summary>
internal sealed class SpotifyAuthorization
{
    internal const string RequestedScopes = "playlist-read-private playlist-read-collaborative";
#if SPOTLESS_SPOTIFY_SDK_TRIAL || SPOTIFY_PERSONAL_FIXTURE
    internal const string TrialScopes = "streaming user-read-playback-state user-modify-playback-state";
#endif
    internal const string CallbackPath = "/callback";
    private const string Accounts = "https://accounts.spotify.com/authorize";
    private readonly string state;
    private readonly Uri callback;
    private int used;
    internal Uri BrowserUri { get; }
    internal string RedirectUri => callback.AbsoluteUri;
    internal string Verifier { get; }
    internal int Port => callback.Port;

    internal SpotifyAuthorization(string clientId, int port, string scopes = RequestedScopes)
    {
        if (port is < 1024 or > 65535 || !ValidClientId(clientId) || !SupportedScopes(scopes))
            throw new ArgumentException("Spotify registration or redirect is not configured.");
        state = UrlToken(RandomNumberGenerator.GetBytes(32));
        Verifier = UrlToken(RandomNumberGenerator.GetBytes(64));
        string challenge = UrlToken(SHA256.HashData(Encoding.ASCII.GetBytes(Verifier)));
        callback = new Uri("http://127.0.0.1:" + port.ToString(CultureInfo.InvariantCulture) + CallbackPath);
        BrowserUri = new Uri(Accounts + "?response_type=code&client_id=" + clientId +
            "&redirect_uri=" + Uri.EscapeDataString(RedirectUri) + "&state=" + state +
            "&scope=" + Uri.EscapeDataString(scopes) + "&code_challenge_method=S256&code_challenge=" + challenge);
    }

    internal static bool ValidClientId(string? value) =>
        value is { Length: > 0 and <= 128 } && value.All(char.IsAsciiLetterOrDigit);
    private static bool SupportedScopes(string value) => value == RequestedScopes
#if SPOTLESS_SPOTIFY_SDK_TRIAL || SPOTIFY_PERSONAL_FIXTURE
        || value == TrialScopes
#endif
        ;

    internal bool TryAccept(string absoluteCallback, out string? code, out bool denied)
    {
        code = null;
        denied = false;
        string prefix = RedirectUri + "?";
        if (Volatile.Read(ref used) != 0 || absoluteCallback.Length > 8192 ||
            !absoluteCallback.StartsWith(prefix, StringComparison.Ordinal) || absoluteCallback.Contains('#') ||
            absoluteCallback.Any(char.IsControl)) return false;
        var fields = new Dictionary<string, string>(StringComparer.Ordinal);
        foreach (string pair in absoluteCallback[prefix.Length..].Split('&'))
        {
            int i = pair.IndexOf('=');
            if (i <= 0 || !fields.TryAdd(WebUtility.UrlDecode(pair[..i]), WebUtility.UrlDecode(pair[(i + 1)..])))
                return false;
        }
        if (!fields.TryGetValue("state", out string? returned) ||
            !CryptographicOperations.FixedTimeEquals(Encoding.UTF8.GetBytes(returned), Encoding.ASCII.GetBytes(state)))
            return false;
        bool hasCode = fields.TryGetValue("code", out string? reply);
        bool hasError = fields.TryGetValue("error", out string? error);
        if (hasCode == hasError || (hasCode ? !SafeValue(reply) : !SafeValue(error))) return false;
        if (Interlocked.Exchange(ref used, 1) != 0) return false;
        code = reply;
        denied = hasError;
        return true;
    }

    private static bool SafeValue(string? value) => value is { Length: > 0 and <= 4096 } &&
        value.All(c => c is >= '!' and < '\x7f');
    private static string UrlToken(byte[] bytes) =>
        Convert.ToBase64String(bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_');
}

/// <summary>One ephemeral IPv4 loopback listener. Nothing listens on LAN or accepts arbitrary destinations.</summary>
internal static class SpotifyBrowserPrompt
{
    private static readonly byte[] Terminator = "\r\n\r\n"u8.ToArray();
    private const int HeaderLimit = 8192;

    internal static async Task<(SpotifyAuthorization Request, string? Code, bool Denied)> RunAsync(
        string clientId, CancellationToken caller, string scopes = SpotifyAuthorization.RequestedScopes)
    {
        var listener = new TcpListener(IPAddress.Loopback, 0);
        using var lifetime = CancellationTokenSource.CreateLinkedTokenSource(caller);
        lifetime.CancelAfter(TimeSpan.FromMinutes(3));
        try
        {
            caller.ThrowIfCancellationRequested();
            listener.Server.ExclusiveAddressUse = true;
            listener.Start(backlog: 3);
            var request = new SpotifyAuthorization(clientId, ((IPEndPoint)listener.LocalEndpoint).Port, scopes);
            // The only external navigation is the published OAuth domain, never an incoming redirect/link.
            using var process = Process.Start(new ProcessStartInfo(request.BrowserUri.AbsoluteUri) { UseShellExecute = true });
            while (true)
            {
                using var peer = await listener.AcceptTcpClientAsync(lifetime.Token);
                if (peer.Client.RemoteEndPoint is not IPEndPoint ep || !ep.Address.Equals(IPAddress.Loopback)) continue;
                using var perRequest = CancellationTokenSource.CreateLinkedTokenSource(lifetime.Token);
                perRequest.CancelAfter(TimeSpan.FromSeconds(2));
                using var stream = peer.GetStream();
                byte[]? headers;
                try { headers = await ReadHeadersAsync(stream, perRequest.Token); }
                catch (IOException) { continue; }
                catch (OperationCanceledException) when (!lifetime.IsCancellationRequested) { continue; }
                string? code = null;
                bool denied = false;
                bool accepted = TryRouteHeaders(headers, request.Port, out string? absolute) &&
                    request.TryAccept(absolute!, out code, out denied);
                try { await RespondAsync(stream, accepted, denied, perRequest.Token); }
                catch (IOException) { }
                catch (OperationCanceledException) when (!lifetime.IsCancellationRequested) { }
                if (accepted) return (request, code, denied);
            }
        }
        finally { listener.Stop(); }
    }

    private static async Task<byte[]?> ReadHeadersAsync(Stream stream, CancellationToken stop)
    {
        byte[] buffer = new byte[HeaderLimit];
        int total = 0;
        while (total < buffer.Length)
        {
            int added = await stream.ReadAsync(buffer.AsMemory(total), stop);
            if (added == 0) return null;
            total += added;
            int marker = buffer.AsSpan(0, total).IndexOf(Terminator);
            if (marker >= 0) return marker + Terminator.Length == total ? buffer[..marker] : null;
        }
        return null;
    }

    internal static bool TryRouteHeaders(byte[]? headers, int port, out string? absolute)
    {
        absolute = null;
        if (headers is not { Length: > 0 and <= HeaderLimit } ||
            headers.Any(b => b is < 32 and not 9 and not 10 and not 13 || b >= 127)) return false;
        var lines = Encoding.ASCII.GetString(headers).Split("\r\n", StringSplitOptions.None);
        var fields = lines[0].Split(' ');
        if (fields.Length != 3 || fields[0] != "GET" || fields[2] != "HTTP/1.1" ||
            !fields[1].StartsWith(SpotifyAuthorization.CallbackPath + "?", StringComparison.Ordinal) ||
            fields[1].Any(char.IsControl)) return false;
        string? host = null;
        foreach (string line in lines.Skip(1))
        {
            int colon = line.IndexOf(':');
            if (colon < 1 || line[0] is ' ' or '\t' || line.Any(c => c is '\r' or '\n')) return false;
            var name = line[..colon];
            var value = line[(colon + 1)..].Trim();
            if (name.Equals("Host", StringComparison.OrdinalIgnoreCase))
            {
                if (host != null) return false;
                host = value;
            }
            if (name.Equals("Transfer-Encoding", StringComparison.OrdinalIgnoreCase) ||
                (name.Equals("Content-Length", StringComparison.OrdinalIgnoreCase) && value != "0")) return false;
        }
        string expected = "127.0.0.1:" + port.ToString(CultureInfo.InvariantCulture);
        if (host != expected) return false;
        absolute = "http://" + expected + fields[1];
        return true;
    }

    private static async Task RespondAsync(Stream stream, bool accepted, bool denied, CancellationToken stop)
    {
        string text = !accepted ? "This sign-in link is not valid." : denied ? "No access granted. You can close this tab." :
            "Spotify replied. Return to the Windows app to finish connecting.";
        byte[] body = Encoding.UTF8.GetBytes("<!doctype html><meta charset=utf-8><title>Spotify connection</title><p>" + text + "</p>");
        string headers = (accepted ? "HTTP/1.1 200 OK" : "HTTP/1.1 400 Bad Request") +
            "\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer" +
            "\r\nContent-Security-Policy: default-src 'none'; frame-ancestors 'none'\r\nX-Content-Type-Options: nosniff" +
            "\r\nConnection: close\r\nContent-Length: " + body.Length.ToString(CultureInfo.InvariantCulture) + "\r\n\r\n";
        await stream.WriteAsync(Encoding.ASCII.GetBytes(headers), stop);
        await stream.WriteAsync(body, stop);
        await stream.FlushAsync(stop);
    }
}
