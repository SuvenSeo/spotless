namespace Spotless.Windows;

internal enum RouteSurface { Browse, Spotify, Welcome, Stage, Compact }
internal readonly record struct DockStyle(bool Immersed, int Layout)
{
    public double Height => Immersed ? 88 : Layout >= 2 ? 75 : 62;
    public double Bottom => Immersed ? 30 : 16;
    public double Inset => Immersed ? Layout >= 3 ? 86 : Layout == 2 ? 37 : 12 :
        Layout >= 3 ? 95 : Layout == 2 ? 42 : 10;
}
internal readonly record struct Arrival(float X, float Y, float Opacity, int Milliseconds);

internal static class MotionPolicy
{
    public static RouteSurface Surface(string view) => view switch
    {
        "spotify" => RouteSurface.Spotify,
        "welcome" => RouteSurface.Welcome,
        "mini" => RouteSurface.Compact,
        "player" or "lyrics" or "queue" => RouteSurface.Stage,
        _ => RouteSurface.Browse
    };

    // Explicitly switch surfaces at real window resize or a different transport
    // treatment. Account-only metadata and welcome never show local controls.
    public static DockStyle? Dock(string view, int layout) => Surface(view) switch
    {
        RouteSurface.Browse => new(false, layout),
        RouteSurface.Stage => new(true, layout),
        _ => null
    };

    public static bool Allow(bool? effects, bool highContrast, bool smoke) =>
        effects == true && !highContrast && !smoke;

    public static Arrival? Navigation(string from, string to, bool back = false)
    {
        var source = Surface(from);
        var dest = Surface(to);
        if (source == RouteSurface.Compact || dest is RouteSurface.Compact or RouteSurface.Welcome) return null;
        if (to == "search" || source == RouteSurface.Welcome) return new(0, 0, .97f, 128);
        if (source != dest && dest == RouteSurface.Stage) return new(0, 10, .91f, 192);
        if (source == RouteSurface.Stage && dest != RouteSurface.Stage) return new(0, -6, .94f, 160);
        return back ? new(-7, 0, .94f, 152) : new(8, 0, .93f, 168);
    }

    public static int WaveFill(double progress, int bars) =>
        bars <= 0 || !double.IsFinite(progress) ? 0 : (int)Math.Floor(Math.Clamp(progress, 0, 1) * bars + 1e-9);
}

// UI-thread confined. New navigation/reflow/reduced-motion detaches the previous
// handle before settling it. There are no completion callbacks which can mutate
// a subsequently mounted route. Never own more than one compositor operation.
internal sealed class OneShotMotion
{
    private Action? _settle;
    public bool Allowed { get; private set; }
    public bool HasOwner => _settle is not null;

    public bool SetAllowed(bool allowed)
    {
        if (Allowed == allowed) return false;
        Allowed = allowed;
        if (!allowed) Stop();
        return true;
    }

    public void Play(Func<Action?> start)
    {
        Stop();
        if (Allowed) _settle = start();
    }

    public void Stop()
    {
        var settle = _settle;
        _settle = null;
        settle?.Invoke();
    }
}
