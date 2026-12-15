using System.Numerics;
using System.Runtime.InteropServices;
using System.Threading;
using Microsoft.UI.Composition;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Media;
using Windows.UI.ViewManagement;

namespace Spotless.Windows;

// One window, one policy source, one in-flight scene animation. UISettings can
// signal off the UI thread; re-read the latest value on the window's dispatcher.
internal sealed class WindowMotion : IDisposable
{
    private readonly DispatcherQueue _dispatcher;
    private readonly bool _smoke;
    private readonly Action<bool> _changed;
    private readonly OneShotMotion _owner = new();
    private UISettings? _settings;
    private bool _observing, _disposed;
    private bool? _smokeOverride;
    private int _refreshPending;
    private bool _compositionAvailable = true;

    internal WindowMotion(DispatcherQueue dispatcher, bool smoke, Action<bool> changed)
    {
        _dispatcher = dispatcher;
        _smoke = smoke;
        _changed = changed;
        if (!smoke)
        {
            StartupTrace.Optional("motion:observe", () =>
            {
                _settings = new UISettings();
                _settings.AnimationsEnabledChanged += AnimationSettingChanged;
                _observing = true;
            });
        }
        Refresh();
    }

    internal bool HasOwner => _owner.HasOwner;

    private void AnimationSettingChanged(UISettings sender, UISettingsAnimationsEnabledChangedEventArgs args)
    {
        if (Interlocked.Exchange(ref _refreshPending, 1) != 0) return;
        if (!_dispatcher.TryEnqueue(DispatcherQueuePriority.High, () =>
        {
            Interlocked.Exchange(ref _refreshPending, 0);
            Refresh();
        })) Interlocked.Exchange(ref _refreshPending, 0);
    }

    internal void Refresh()
    {
        if (_disposed) return;
        bool? effects = null;
        if (!_smoke && _settings is not null)
            StartupTrace.Optional("motion:read", () => effects = _settings.AnimationsEnabled);
        // Accessibility fallback is unanimated if system policy cannot be read.
        bool allow = _smokeOverride ?? MotionPolicy.Allow(effects, Ui.HighContrast, _smoke);
        Ui.Motion = allow;
        if (_owner.SetAllowed(allow)) _changed(allow);
    }

    // Never changes OS settings. Only the existing isolated CI test harness may
    // temporarily override its own default (off), to exercise actual composition.
    internal void SetSmokeEffects(bool? enabled)
    {
        if (!_smoke) throw new InvalidOperationException("Restricted to the isolated UI smoke test.");
        _smokeOverride = enabled;
        Refresh();
    }

    internal void Play(FrameworkElement target, Arrival arrival)
    {
        if (_disposed || !_compositionAvailable) return;
        _owner.Play(() => Start(target, arrival));
    }

    internal void Stop() => _owner.Stop();

    private Action? Start(FrameworkElement target, Arrival pose)
    {
        Vector3KeyFrameAnimation? travel = null;
        ScalarKeyFrameAnimation? fade = null;
        void Settle()
        {
            StartupTrace.Optional("motion:stop-travel", () => { if (travel is not null) target.StopAnimation(travel); });
            StartupTrace.Optional("motion:stop-opacity", () => { if (fade is not null) target.StopAnimation(fade); });
            StartupTrace.Optional("motion:rest", () => { target.Translation = Vector3.Zero; target.Opacity = 1; });
            travel?.Dispose();
            fade?.Dispose();
        }

        try
        {
            var compositor = CompositionTarget.GetCompositorForCurrentThread();
            if (compositor is null) return null;
            using var fastOut = compositor.CreateCubicBezierEasingFunction(new Vector2(.16f, 1f), new Vector2(.30f, 1f));
            var duration = TimeSpan.FromMilliseconds(pose.Milliseconds);
            if (pose.X != 0 || pose.Y != 0)
            {
                travel = compositor.CreateVector3KeyFrameAnimation();
                travel.Target = "Translation";
                travel.Duration = duration;
                travel.StopBehavior = AnimationStopBehavior.SetToFinalValue;
                travel.InsertKeyFrame(0, new Vector3(pose.X, pose.Y, 0));
                travel.InsertKeyFrame(1, Vector3.Zero, fastOut);
                target.StartAnimation(travel);
            }
            fade = compositor.CreateScalarKeyFrameAnimation();
            fade.Target = "Opacity";
            fade.Duration = duration;
            fade.StopBehavior = AnimationStopBehavior.SetToFinalValue;
            fade.InsertKeyFrame(0, pose.Opacity);
            fade.InsertKeyFrame(1, 1, fastOut);
            target.StartAnimation(fade);
            return Settle;
        }
        catch (Exception error) when (error is NotSupportedException or InvalidOperationException or ArgumentException or COMException)
        {
            Settle();
            _compositionAvailable = false;
            StartupTrace.Mark("motion:composition-fallback", error);
            return null;
        }
    }

    public void Dispose()
    {
        if (_disposed) return;
        _disposed = true;
        _owner.SetAllowed(false);
        Ui.Motion = false;
        if (_settings is { } settings && _observing)
            StartupTrace.Optional("motion:unobserve", () => settings.AnimationsEnabledChanged -= AnimationSettingChanged);
        _settings = null;
    }
}
