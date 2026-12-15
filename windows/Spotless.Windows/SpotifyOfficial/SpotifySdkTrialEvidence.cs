#if SPOTLESS_SPOTIFY_SDK_TRIAL || SPOTIFY_PERSONAL_FIXTURE
namespace Spotless.Windows.SpotifyOfficial;

/// <summary>
/// SDK reports, API target state, and a human hearing audio are separate observations.
/// Never label a successful connection, playback command or codec capability as audible music.
/// </summary>
internal sealed class SpotifySdkTrialEvidence
{
    internal string? Device { get; private set; }
    internal string? Track { get; private set; }
    internal bool DeviceAndTrackConfirmed { get; private set; }
    internal bool ProgressObserved { get; private set; }
    internal bool AudibleConfirmed { get; private set; }
    internal bool Complete => DeviceAndTrackConfirmed && ProgressObserved && AudibleConfirmed;
    private int? baseline;

    internal static bool ValidDevice(string? id) => id is { Length: > 0 and <= 192 } &&
        id.All(c => char.IsAsciiLetterOrDigit(c) || c is '-' or '_');
    internal static bool ValidTrack(string? uri) => uri is { Length: 36 } &&
        uri.StartsWith("spotify:track:", StringComparison.Ordinal) && uri.AsSpan(14).ToArray().All(char.IsAsciiLetterOrDigit);

    internal bool Ready(string? device)
    {
        if (!ValidDevice(device)) return false;
        if (Device != device) { Clear(); Device = device; }
        return true;
    }

    internal bool Begin(string? track)
    {
        if (Device == null || !ValidTrack(track)) return false;
        var device = Device;
        Clear();
        (Device, Track) = (device, track);
        return true;
    }

    internal void ObserveSdk(string? device, string? uri, bool paused, int position, int duration)
    {
        if (Device == null || Track == null) return;
        if (device != Device || uri != Track || paused || position < 0 || duration <= 0 || position > duration)
        {
            baseline = null;
            DeviceAndTrackConfirmed = ProgressObserved = AudibleConfirmed = false;
            return;
        }
        if (baseline is { } initial && position >= initial + 400L) ProgressObserved = true;
        else if (baseline is not { } old || position < old) baseline = position;
    }

    internal void ObserveWebApi(string? device, string? uri, bool playing)
    {
        DeviceAndTrackConfirmed = Device != null && Track != null && device == Device && uri == Track && playing;
    }

    internal bool HeardIt()
    {
        if (!ProgressObserved || !DeviceAndTrackConfirmed) return false;
        AudibleConfirmed = true;
        return true;
    }

    internal void Clear()
    {
        (Device, Track, baseline) = (null, null, null);
        DeviceAndTrackConfirmed = ProgressObserved = AudibleConfirmed = false;
    }
}
#endif
