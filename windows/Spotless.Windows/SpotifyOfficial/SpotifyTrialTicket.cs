#if SPOTLESS_SPOTIFY_TICKET_BUILD || SPOTIFY_PERSONAL_FIXTURE
using System.Security.Cryptography;
using System.Text.Json;

namespace Spotless.Windows.SpotifyOfficial;

internal sealed record SpotifyTrialTicket(SpotifyLibraryRegistration Registration, bool SdkAllowed, DateTimeOffset Expires)
{
    internal const string Purpose = "spotless-windows-personal-sdk-trial-v1";

    internal static SpotifyTrialTicket? Verify(ReadOnlySpan<byte> envelope, ReadOnlySpan<byte> mark,
        string publicPem, DateTimeOffset now)
    {
        if (envelope.Length is <=0 or >8192 || publicPem.Length is <=0 or >2048 ||
            mark.Length is <8 or >1048576 || !mark[..8].SequenceEqual(new byte[]{137,80,78,71,13,10,26,10}))
            return null;
        try
        {
            using var outer=JsonDocument.Parse(envelope.ToArray(),new JsonDocumentOptions{MaxDepth=4});
            if (!ObjectWithUniqueKeys(outer.RootElement,2) ||
                !Decode(Property(outer.RootElement,"payload"),out var payload) ||
                !Decode(Property(outer.RootElement,"signature"),out var signature) || signature.Length>128) return null;
            using var key=ECDsa.Create();
            key.ImportFromPem(publicPem);
            if(key.KeySize!=256||!key.VerifyData(payload,signature,HashAlgorithmName.SHA256,DSASignatureFormat.Rfc3279DerSequence))
                return null;
            using var inner=JsonDocument.Parse(payload,new JsonDocumentOptions{MaxDepth=4});
            var config=inner.RootElement;
            if (!ObjectWithUniqueKeys(config,7) ||
                String(config,"purpose")!=Purpose || String(config,"tier")!="personal" ||
                Property(config,"playlistAccess").ValueKind!=JsonValueKind.True ||
                Property(config,"sdkTrial").ValueKind is not (JsonValueKind.False or JsonValueKind.True) ||
                Property(config,"expires").ValueKind!=JsonValueKind.String ||
                !Property(config,"expires").TryGetDateTimeOffset(out var expiry) || expiry<=now || expiry>now.AddDays(7) ||
                !SpotifyAuthorization.ValidClientId(String(config,"clientId")) ||
                String(config,"attributionSha256") is not {Length:64} digest ||
                !CryptographicOperations.FixedTimeEquals(Convert.FromHexString(digest),SHA256.HashData(mark))) return null;
            return new(new SpotifyLibraryRegistration(String(config,"clientId")!,true),
                Property(config,"sdkTrial").ValueKind==JsonValueKind.True,expiry);
        }
        catch(Exception e) when(e is JsonException or CryptographicException or FormatException or ArgumentException or InvalidOperationException) { return null; }
    }

    private static bool Decode(JsonElement v,out byte[] data)
    {
        data=[];
        if(v.ValueKind!=JsonValueKind.String||v.GetString() is not {Length:>0 and <=4096} text)return false;
        data=Convert.FromBase64String(text);
        return data.Length>0;
    }
    private static bool ObjectWithUniqueKeys(JsonElement root,int fields)
    {
        if(root.ValueKind!=JsonValueKind.Object)return false;
        var set=new HashSet<string>(StringComparer.Ordinal);
        return root.EnumerateObject().All(property=>set.Add(property.Name))&&set.Count==fields;
    }
    private static JsonElement Property(JsonElement o,string k)=>o.TryGetProperty(k,out var value)?value:default;
    private static string? String(JsonElement o,string k)=>Property(o,k) is {ValueKind:JsonValueKind.String} val?val.GetString():null;
}
#endif
