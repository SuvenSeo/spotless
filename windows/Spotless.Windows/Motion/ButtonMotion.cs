#if !SPOTLESS_BUTTON_POLICY_ONLY
using System.Numerics;
using System.Runtime.InteropServices;
using Microsoft.UI.Composition;
using Microsoft.UI.Dispatching;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Automation.Provider;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Controls.Primitives;
using Microsoft.UI.Xaml.Media;
using Windows.Foundation;
using Windows.UI.ViewManagement;
#endif

namespace Spotless.Windows;

internal enum ButtonFeel { Action, Icon, Pill }
internal enum FeedbackPhase { Rest, Hover, Press }
internal readonly record struct FeedbackPose(float Scale, int Milliseconds);

internal static class ButtonMotionPolicy
{
    public static FeedbackPhase Phase(bool allowed, bool enabled, bool hover, bool pressed) =>
        !allowed || !enabled ? FeedbackPhase.Rest : pressed ? FeedbackPhase.Press : hover ? FeedbackPhase.Hover : FeedbackPhase.Rest;

    public static FeedbackPose Pose(ButtonFeel feel, FeedbackPhase phase, double longestSide)
    {
        if(phase==FeedbackPhase.Rest || !double.IsFinite(longestSide) || longestSide<1)return new(1,128);
        // Text-heavy rows barely move. Icon and pill feedback can be stronger,
        // but at any DPI no edge travels more than this cap in logical pixels.
        var (delta, cap, time)= (feel,phase) switch
        {
            (ButtonFeel.Icon,FeedbackPhase.Press)=>(-.105,1.7,70),
            (ButtonFeel.Icon,FeedbackPhase.Hover)=>( .054,1.1,115),
            (ButtonFeel.Pill,FeedbackPhase.Press)=>(-.043,2.3,80),
            (ButtonFeel.Pill,FeedbackPhase.Hover)=>( .015,.9,130),
            (_,FeedbackPhase.Press)=>(-.027,2.1,76),
            _=>(-.008,.75,119)
        };
        return new((float)(1+Math.CopySign(Math.Min(Math.Abs(delta),cap*2/longestSide),delta)),time);
    }
}

// The current identity is independent of a delayed compositor notification.
internal sealed class FeedbackOwnership<T> where T:class
{
    public T? Current { get; private set; }
    public T? Swap(T? next) { var old=Current; Current=next; return old; }
    public bool Is(T expected) => ReferenceEquals(Current,expected);
}

#if !SPOTLESS_BUTTON_POLICY_ONLY
internal static class ButtonMotion
{
    // Only controls which currently own a short transition or an active
    // hover/press pose are held here. No per-frame updates and no idle timer.
    private static readonly HashSet<Binding> Active = new();
    private static AccessibilitySettings? _contrast;
    private static DispatcherQueue? _queue;
    private static bool _monitorStarted;
    internal static bool? SystemContrast { get; private set; }
    private static bool Allowed => Ui.Motion && !Ui.HighContrast;

    internal static void Attach(Button button, ButtonFeel feel)
    {
        if(!_monitorStarted)StartAccessibilityMonitor();
        _=new Binding(button,feel);
    }

    internal static void PolicyChanged()
    {
        if(Allowed || Active.Count==0)return;
        foreach(var binding in Active.ToArray())binding.Reset();
    }

    private static void StartAccessibilityMonitor()
    {
        _monitorStarted=true;
        StartupTrace.Optional("motion:button-contrast",()=>
        {
            _queue=DispatcherQueue.GetForCurrentThread();
            if(_queue is null)return;
            _contrast=new AccessibilitySettings();
            _contrast.HighContrastChanged+=OnContrastChanged;
            _queue.ShutdownStarting+=OnShutdown;
            UpdateContrast();
        });
    }

    private static void OnContrastChanged(AccessibilitySettings sender,object args)
    {
        _queue?.TryEnqueue(DispatcherQueuePriority.High,UpdateContrast);
    }

    private static void UpdateContrast()
    {
        if(_contrast is not { } current)return;
        StartupTrace.Optional("motion:button-contrast-read",()=>SystemContrast=current.HighContrast);
        PolicyChanged();
    }

    private static void OnShutdown(DispatcherQueue queue,DispatcherQueueShutdownStartingEventArgs args)
    {
        foreach(var binding in Active.ToArray())binding.Reset();
        if(_contrast is { } settings)
            StartupTrace.Optional("motion:button-contrast-detach",()=>settings.HighContrastChanged-=OnContrastChanged);
        queue.ShutdownStarting-=OnShutdown;
        _contrast=null; _queue=null; SystemContrast=null; _monitorStarted=false;
    }

    // Optional extension for the existing installed WinUI smoke, called after
    // shell initialization. The synthetic phases exercise the real compositor;
    // no OS input, accessibility preference, library or account is modified.
    internal static async Task<object> VerifyInstalledAsync(Panel isolatedHost)
    {
        if(Environment.GetEnvironmentVariable("GITHUB_ACTIONS")!="true" ||
            Environment.GetEnvironmentVariable("SPOTLESS_CI_SMOKE")!="1" ||
            !Environment.GetCommandLineArgs().Contains("--smoke-test",StringComparer.Ordinal))
            throw new InvalidOperationException("Button feedback smoke is restricted to the isolated runner.");
        static void Check(bool okay,string detail)
        {if(!okay)throw new InvalidOperationException(detail);}
        var content=new Border{Width=28,Height=22,Background=Ui.Brush(Ui.White)};
        var button=new Button{Content=content,Width=84,Height=44,HorizontalAlignment=HorizontalAlignment.Left,
            VerticalAlignment=VerticalAlignment.Top};
        var feel=new Binding(button,ButtonFeel.Icon);
        int clicks=0;
        button.Click+=(_,_)=>clicks++;
        bool previous=Ui.Motion;
        isolatedHost.Children.Add(button);
        try
        {
            Ui.Motion=true;
            for(int i=0;i<100&&(!content.IsLoaded||content.ActualWidth<=0);i++)await Task.Delay(20);
            Check(content.IsLoaded&&content.ActualWidth>0,"Motion test button was not loaded.");
            var width=button.ActualWidth;
            var height=button.ActualHeight;
            feel.Refresh(FeedbackPhase.Hover);
            feel.Refresh(FeedbackPhase.Press);
            for(int i=0;i<100&&content.Scale.X>.96f;i++)await Task.Delay(20);
            Check(feel.HasPose&&content.Scale.X<.96f&&button.ActualWidth==width&&button.ActualHeight==height,
                "Shared button's real press did not settle, or altered the hit target.");
            feel.Refresh(FeedbackPhase.Hover);
            Ui.Motion=false;
            Check(!feel.HasPose&&content.Scale==Vector3.One,"Reduced motion did not settle an interrupted button.");
            Ui.Motion=true;
            button.RenderTransform=new RotateTransform{Angle=6};
            feel.Refresh(FeedbackPhase.Press);
            Check(!feel.HasPose&&content.Scale==Vector3.One,"Authored transform took a second animation.");
            button.ClearValue(UIElement.RenderTransformProperty);
            button.CanDrag=true;
            feel.Refresh(FeedbackPhase.Press);
            Check(!feel.HasPose&&content.Scale==Vector3.One,"Drag grip took a push transform.");
            button.CanDrag=false;
            button.Focus(FocusState.Keyboard);
            Check(button.IsTabStop&&button.FocusState==FocusState.Keyboard,"Keyboard focus is not native and usable.");
            var peer=new ButtonAutomationPeer(button);
            Check(peer.GetPattern(PatternInterface.Invoke) is IInvokeProvider,"Invoke provider disappeared.");
            ((IInvokeProvider)peer.GetPattern(PatternInterface.Invoke)).Invoke();
            for(int i=0;i<100&&clicks==0;i++)await Task.Delay(20);
            Check(clicks==1,"Native Invoke did not click exactly once.");
            return new{press="compositor settled",policy="reduced motion neutralized",authoredAndDrag="untouched",keyboardFocus="passed",uiaInvokes=clicks};
        }
        finally
        {
            feel.Reset(); Ui.Motion=previous; isolatedHost.Children.Remove(button);
        }
    }

    private sealed class Binding
    {
        private readonly Button _button;
        private readonly ButtonFeel _feel;
        private readonly FeedbackOwnership<Flight> _owner=new();
        private FrameworkElement? _content, _awaitingContent;
        private Vector3 _originalCenter;
        private FeedbackPhase _phase;
        private bool _unsupported;
        private long? _contentToken;
        private sealed record Flight(
            CompositionScopedBatch Batch, Vector3KeyFrameAnimation Animation,
            FrameworkElement Content, Vector3 Final, TypedEventHandler<object,CompositionBatchCompletedEventArgs> Handler);

        internal bool HasPose => _content is not null;
        internal Binding(Button button,ButtonFeel feel)
        {
            _button=button;
            _feel=feel;
            // Observe real template state. Native button semantics, keyboard
            // focus, Space/Enter, UIA, context and touch stay in charge.
            DependencyPropertyChangedCallback changed=(_,_)=>Refresh();
            button.RegisterPropertyChangedCallback(ButtonBase.IsPressedProperty,changed);
            button.RegisterPropertyChangedCallback(ButtonBase.IsPointerOverProperty,changed);
        }

        private void ObserveActiveButton()
        {
            if(!Active.Add(this))return;
            _button.Unloaded+=OnUnloaded;
            _button.IsEnabledChanged+=OnEnabledChanged;
            _contentToken=_button.RegisterPropertyChangedCallback(ContentControl.ContentProperty,(_,_)=>Refresh());
        }

        private void StopObserving()
        {
            if(!Active.Remove(this))return;
            _button.Unloaded-=OnUnloaded;
            _button.IsEnabledChanged-=OnEnabledChanged;
            if(_contentToken is { } token)_button.UnregisterPropertyChangedCallback(ContentControl.ContentProperty,token);
            _contentToken=null;
        }

        private void OnEnabledChanged(object sender,DependencyPropertyChangedEventArgs args)
        {
            if(!_button.IsEnabled)Reset();
        }

        private void OnUnloaded(object sender,RoutedEventArgs args) => Reset();
        private void OnIncomingLoaded(object sender,RoutedEventArgs args)
        {
            if(!ReferenceEquals(sender,_awaitingContent))return;
            UnawaitContent();
            Refresh();
        }

        private void UnawaitContent()
        {
            if(_awaitingContent is not null)_awaitingContent.Loaded-=OnIncomingLoaded;
            _awaitingContent=null;
        }

        private static bool AuthoredTransform(UIElement element) =>
            element.ReadLocalValue(UIElement.RenderTransformProperty) is Transform ||
            element.TransformMatrix!=Matrix4x4.Identity || element.Rotation!=0 || element.Translation!=Vector3.Zero;

        internal void Refresh(FeedbackPhase? smokePhase=null)
        {
            if(_unsupported || !Allowed || !_button.IsLoaded || !_button.IsEnabled || _button.CanDrag ||
                _button.Content is not FrameworkElement body)
            { Reset(); return; }

            var next=smokePhase??ButtonMotionPolicy.Phase(Allowed,true,_button.IsPointerOver,_button.IsPressed);
            if(!ReferenceEquals(body,_content))
            {
                Reset();
                if(next==FeedbackPhase.Rest || AuthoredTransform(_button) || AuthoredTransform(body) ||
                    _button.Scale!=Vector3.One || body.Scale!=Vector3.One)return;
                ObserveActiveButton();
                if(!body.IsLoaded)
                {
                    _awaitingContent=body;
                    body.Loaded+=OnIncomingLoaded;
                    return;
                }
                _content=body;
                _originalCenter=body.CenterPoint;
            }
            if(next==_phase)return;
            var w=body.ActualWidth; var h=body.ActualHeight;
            if(w<=0 || h<=0){Reset();return;}
            _phase=next;
            body.CenterPoint=new Vector3((float)(w*.5),(float)(h*.5),0);
            Animate(body,ButtonMotionPolicy.Pose(_feel,next,Math.Max(w,h)));
        }

        private void Animate(FrameworkElement content,FeedbackPose pose)
        {
            CompositionScopedBatch? batch=null;
            Vector3KeyFrameAnimation? tween=null;
            Flight? next=null;
            try
            {
                var compositor=CompositionTarget.GetCompositorForCurrentThread();
                if(compositor is null){Reset();return;}
                var final=new Vector3(pose.Scale,pose.Scale,1);
                batch=compositor.CreateScopedBatch(CompositionBatchTypes.Animation);
                using var ease=compositor.CreateCubicBezierEasingFunction(new Vector2(.18f,.8f),new Vector2(.26f,1));
                tween=compositor.CreateVector3KeyFrameAnimation();
                tween.Target="Scale";
                tween.Duration=TimeSpan.FromMilliseconds(pose.Milliseconds);
                tween.StopBehavior=AnimationStopBehavior.SetToFinalValue;
                tween.InsertExpressionKeyFrame(0,"this.StartingValue");
                tween.InsertKeyFrame(1,final,ease);
                var window=_button.DispatcherQueue;
                TypedEventHandler<object,CompositionBatchCompletedEventArgs> ended=(_,_)=>
                {
                    if(next is not { } flight)return;
                    if(window.HasThreadAccess)Complete(flight);
                    else window.TryEnqueue(()=>Complete(flight));
                };
                next=new(batch,tween,content,final,ended);
                batch.Completed+=ended;
                var old=_owner.Swap(next);
                // Retarget from live compositor scale. Never snap the old phase
                // to its endpoint before replacing the property animation.
                try{content.StartAnimation(tween);}
                finally{if(old is not null)Release(old);}
                batch.End();
            }
            catch(Exception ex) when(ex is NotSupportedException or InvalidOperationException or ArgumentException or COMException)
            {
                _unsupported=true;
                StartupTrace.Mark("motion:button-fallback",ex);
                if(batch is not null)StartupTrace.Optional("motion:button-batch-end",batch.End);
                if(next is null){batch?.Dispose();tween?.Dispose();}
                Reset();
            }
        }

        private void Complete(Flight flight)
        {
            if(!_owner.Is(flight))return;
            _owner.Swap(null);
            StartupTrace.Optional("motion:button-finish",()=>
            {
                flight.Content.StopAnimation(flight.Animation);
                flight.Content.Scale=flight.Final;
            });
            Release(flight);
            if(_phase==FeedbackPhase.Rest)Reset();
        }

        private static void Release(Flight flight)
        {
            StartupTrace.Optional("motion:button-release",()=>
            {
                flight.Batch.Completed-=flight.Handler;
                flight.Batch.Dispose();
                flight.Animation.Dispose();
            });
        }

        internal void Reset()
        {
            UnawaitContent();
            if(_owner.Swap(null) is { } flight)
            {
                StartupTrace.Optional("motion:button-settle",()=>flight.Content.StopAnimation(flight.Animation));
                Release(flight);
            }
            if(_content is { } content)
            {
                StartupTrace.Optional("motion:button-rest",()=>
                {
                    content.Scale=Vector3.One;
                    content.CenterPoint=_originalCenter;
                });
            }
            _content=null;
            _phase=FeedbackPhase.Rest;
            StopObserving();
        }
    }
}
#endif
