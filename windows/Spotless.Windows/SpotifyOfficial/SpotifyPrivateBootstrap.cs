namespace Spotless.Windows.SpotifyOfficial;

internal static class SpotifyPrivateBootstrap
{
    private sealed record Configuration(SpotifyLibraryRegistration Library, bool SdkTrial, string MarkFile, DateTimeOffset? Expiry);
    private static readonly Lazy<Configuration?> Approved = new(Load);

    internal static SpotifyPlaylistClient CreateLibraryClient()
    {
        // Ordinary builds have no real configuration. Private ticket builds accept
        // only vendor-signed, expiring capabilities, not arbitrary local/env IDs.
        var registration = ReadPrivateRegistration();
        return registration == null ? SpotifyPlaylistClient.CreateUnconfigured() :
            SpotifyPlaylistClient.CreateAuthorized(registration);
    }

    private static Configuration? Current => Approved.Value is { } approved &&
        (approved.Expiry == null || approved.Expiry > DateTimeOffset.UtcNow) ? approved : null;
    internal static SpotifyLibraryRegistration? ReadPrivateRegistration() => Current?.Library;
#if SPOTLESS_SPOTIFY_SDK_TRIAL
    internal static bool SdkTrialEnabled => Current?.SdkTrial == true;
#else
    internal static bool SdkTrialEnabled => false;
#endif
    internal static string ApprovedAttributionFile => Current?.MarkFile ?? "";
    internal static string AttributionDirectory => Path.GetDirectoryName(ApprovedAttributionFile) ?? "";

    private static Configuration? Load()
    {
#if SPOTLESS_SPOTIFY_TICKET_BUILD
        try
        {
            // A minor override cannot authorize a deployment: all app ID, policy capabilities,
            // expiry and mark integrity are pinned to the signing key baked into the trial.
            using var pem = typeof(SpotifyPrivateBootstrap).Assembly
                .GetManifestResourceStream("spotless.public.spotify.verifier.v1");
            if (pem == null || pem.Length is <=0 or >2048) return null;
            using var pemReader=new StreamReader(pem);
            var publicKey=pemReader.ReadToEnd();
            string folder=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"Spotless","PersonalSpotify");
            string mark=Path.Combine(folder,"ApprovedAttribution.png");
            var envelope=ReadBounded(Path.Combine(folder,"registration.signed"),8192);
            var attribution=ReadBounded(mark,1048576);
            if(envelope==null||attribution==null||
                SpotifyTrialTicket.Verify(envelope,attribution,publicKey,DateTimeOffset.UtcNow) is not { } ticket)return null;
            return new(ticket.Registration,ticket.SdkAllowed,mark,ticket.Expires);
        }
        catch (IOException) { return null; }
        catch (UnauthorizedAccessException) { return null; }
#elif SPOTLESS_PERSONAL_SPOTIFY
        try
        {
            using var resource = typeof(SpotifyPrivateBootstrap).Assembly
                .GetManifestResourceStream("spotless.private.spotify.personal.v1");
            if (resource == null || resource.Length is <= 0 or > 130) return null;
            byte[] value = new byte[(int)resource.Length];
            resource.ReadExactly(value);
            string mark=Path.Combine(AppContext.BaseDirectory,"Assets","Spotify","ApprovedAttribution.png");
            return ParseRegistration(value) is { } registration && File.Exists(mark) ?
                new(registration,EmbeddedSdkAllowed,mark,null):null;
        }
        catch (IOException) { return null; }
#else
        return null;
#endif
    }

#if SPOTLESS_SPOTIFY_SDK_TRIAL
    private const bool EmbeddedSdkAllowed=true;
#else
    private const bool EmbeddedSdkAllowed=false;
#endif

#if SPOTLESS_SPOTIFY_TICKET_BUILD
    private static byte[]? ReadBounded(string path,int limit)
    {
        using var stream=new FileStream(path,FileMode.Open,FileAccess.Read,FileShare.Read);
        if(stream.Length is <=0||stream.Length>limit)return null;
        byte[] data=new byte[(int)stream.Length];
        stream.ReadExactly(data);
        return stream.ReadByte()==-1?data:null;
    }
#endif

    internal static SpotifyLibraryRegistration? ParseRegistration(ReadOnlySpan<byte> value)
    {
        // Build operator supplies a single identifier, not a secret, a URL, a token,
        // a client config document, or separate Spotify runtime/application credentials.
        if (value.Length is <= 0 or > 130) return null;
        if (value[^1] == (byte)'\n') value = value[..^1];
        if (value.Length > 0 && value[^1] == (byte)'\r') value = value[..^1];
        foreach (byte b in value)
            if (b is not (>= (byte)'a' and <= (byte)'z') and
                not (>= (byte)'A' and <= (byte)'Z') and not (>= (byte)'0' and <= (byte)'9')) return null;
        var id = System.Text.Encoding.ASCII.GetString(value);
        return SpotifyAuthorization.ValidClientId(id) ? new SpotifyLibraryRegistration(id, ReadOnlyLibraryAuthorized: true) : null;
    }
}
