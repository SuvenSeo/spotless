using System;
using System.Threading;

namespace Spotless.Windows.Playback;

/// <summary>
/// One intent per load. Written only on the UI thread; the native end notification
/// captures a revision before it is posted there. A late end must not skip the
/// next item after a pause, replay or scrub. Requested != confirmed playback.
/// </summary>
internal sealed class TransportIntent(bool play)
{
    private long _revision;

    public long Revision => Interlocked.Read(ref _revision);
    public bool WantsPlay { get; private set; } = play;
    public bool AtEnd { get; private set; }
    public TimeSpan? PendingSeek { get; private set; }

    public void Play()
    {
        if (WantsPlay) return;
        Interlocked.Increment(ref _revision);
        if (AtEnd) PendingSeek = TimeSpan.Zero;
        WantsPlay = true;
        AtEnd = false;
    }

    public void Pause()
    {
        Interlocked.Increment(ref _revision);
        WantsPlay = false;
    }

    public void Seek(TimeSpan position)
    {
        Interlocked.Increment(ref _revision);
        AtEnd = false;
        PendingSeek = position < TimeSpan.Zero ? TimeSpan.Zero : position;
    }

    public TimeSpan? TakeSeek(TimeSpan duration)
    {
        var value = PendingSeek;
        PendingSeek = null;
        return duration > TimeSpan.Zero && value > duration ? duration : value;
    }

    public bool AcceptEnd(long revision)
    {
        if (!WantsPlay || AtEnd || PendingSeek.HasValue || Revision != revision) return false;
        WantsPlay = false;
        AtEnd = true;
        PendingSeek = null;
        return true;
    }
}
