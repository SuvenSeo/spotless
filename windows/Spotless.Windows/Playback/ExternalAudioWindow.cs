#if SPOTLESS_MUSIC_SOURCES
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using global::Windows.System;

namespace Spotless.Windows.Playback;

// Separate controls prevent a remote track from overwriting or auto-advancing the user's local queue.
internal sealed class ExternalAudioWindow : Window
{
    private readonly TextBlock _status;
    private readonly Button _toggle;
    private readonly Slider _position;
    private readonly Microsoft.UI.Dispatching.DispatcherQueueTimer _timer;
    private readonly string _provider;
    private bool _refreshing, _moving, _closed;
    private (string Text, long Until)? _transient;
    internal string Provider => _provider;
#if SPOTLESS_MUSIC_SOURCES_SMOKE
    internal Func<bool,Task<bool>>? VerifyMoveRequest { get; private set; }
#endif
    internal AudioEngine Audio { get; } = new();

    internal ExternalAudioWindow(string title, string artist, string provider, Uri? source, Uri? license,
        string? localLease, double volume, Func<bool,Task<bool>>? move)
    {
#if SPOTLESS_MUSIC_SOURCES_SMOKE
        VerifyMoveRequest=move;
#endif
        Title = provider + " • Now Playing";
        _provider = provider;
        var panel = Ui.VStack(13);
        panel.Margin = new Thickness(24);
        panel.Children.Add(Ui.Caption(provider));
        panel.Children.Add(Ui.Text(Bound(title), 29, title:true, bold:true, wrap:true));
        panel.Children.Add(Ui.Text(Bound(artist), 15, Ui.Muted, wrap:true));
        _status = Ui.Text("Opening audio…", 13, Ui.Muted, wrap:true);
        AutomationProperties.SetLiveSetting(_status, AutomationLiveSetting.Polite);
        panel.Children.Add(_status);
        _position = new Slider { Minimum = 0, Maximum = 1, IsEnabled = false };
        AutomationProperties.SetName(_position, "Playback position");
        _position.ValueChanged += (_,e) =>
        {
            if (!_refreshing && Audio.CanSeek) Audio.Seek(TimeSpan.FromSeconds(e.NewValue));
        };
        panel.Children.Add(_position);
        _toggle = Ui.Pill("Pause", "pause", Audio.Toggle);
        AutomationProperties.SetAutomationId(_toggle, "SpotlessSourceToggle");
        var transport = Ui.HStack(8);
        if (move is not null)
            transport.Children.Add(Ui.Pill("Previous","previous",async ()=>await MoveAsync(true)));
        transport.Children.Add(_toggle);
        if (move is not null)
        {
            transport.Children.Add(Ui.Pill("Next","next",async ()=>await MoveAsync(false)));
            Audio.Ended += async ()=>await MoveAsync(false, automatic:true);
            Audio.NextRequested += async ()=>await MoveAsync(false);
            Audio.PreviousRequested += async ()=>await MoveAsync(true);
        }
        panel.Children.Add(transport);
        var level = new Slider { Minimum = 0, Maximum = 1, Value = volume, SmallChange = .02, StepFrequency=.01, Header="Volume" };
        AutomationProperties.SetName(level, "Source volume");
        level.ValueChanged += (_,e) => Audio.Volume = e.NewValue;
        Audio.Volume = volume;
        panel.Children.Add(level);
        AddLink("Open track on " + provider, source);
        AddLink("Read track license", license);
        Content = Ui.Scroll(panel);
        AppWindow.Resize(new global::Windows.Graphics.SizeInt32(555, 470));
        Audio.Changed += Refresh;
        _timer = DispatcherQueue.CreateTimer();
        _timer.Interval = TimeSpan.FromMilliseconds(200);
        _timer.Tick += (_,_) => Refresh();
        _timer.Start();
        Closed += (_,_) =>
        {
            _closed = true;
            _timer.Stop();
            Audio.Changed -= Refresh;
            Audio.Dispose();
            DeleteLease(localLease);
        };

        async Task MoveAsync(bool previous, bool automatic = false)
        {
            if (_closed || _moving || move is null) return;
            if (previous && Audio.CanSeek && Audio.Position.TotalSeconds>3)
            {
                Audio.Seek(TimeSpan.Zero);
                return;
            }
            _moving=true;
            Refresh();
            try
            {
                if (!await move(previous) && !_closed && !automatic)
                    ShowTransient(previous ? "Previous track unavailable." : "Next track unavailable.");
            }
            catch (Exception e) when (e is not OutOfMemoryException)
            {
                if(!_closed) ShowTransient("Couldn’t change tracks. Try again.");
            }
            finally { _moving=false; if(!_closed) Refresh(); }
        }

        void AddLink(string label, Uri? uri)
        {
            if (uri is { IsAbsoluteUri:true, Scheme:"https", IsDefaultPort:true } && uri.UserInfo.Length==0)
                panel.Children.Add(new HyperlinkButton { Content=label, NavigateUri=uri });
        }
    }

    private void ShowTransient(string text) => _transient=(text,Environment.TickCount64+3000);

    private static string Bound(string value) => value.Length>220?value[..220]:value;

    private void Refresh()
    {
        _refreshing = true;
        try
        {
            _position.IsEnabled = Audio.CanSeek && !Audio.IsLoading && Audio.Duration > TimeSpan.Zero;
            _position.Maximum = Math.Max(1,Audio.Duration.TotalSeconds);
            if (!Audio.HasPendingSeek) _position.Value = Math.Min(_position.Maximum,Audio.Position.TotalSeconds);
            var command = Audio.WantsPlay ? "Pause" : "Play";
            if (AutomationProperties.GetName(_toggle) != command)
            {
                _toggle.Content = Ui.Text(command, 13, bold:true);
                AutomationProperties.SetName(_toggle,command);
            }
            _toggle.IsEnabled = Audio.Error.Length==0 && (Audio.IsLoading || Audio.Duration>TimeSpan.Zero);
            string format = Audio.Format is "" or "Local" ? _provider : _provider + " · " + Audio.Format;
            var status = Audio.Error.Length>0 ? Audio.Error : _moving ? "Opening another track…" :
                _transient is { } toast && Environment.TickCount64 < toast.Until ? toast.Text :
                Audio.IsLoading ? "Opening audio…" :
                $"{format} · {Audio.Position:m\\:ss} / {Audio.Duration:m\\:ss}";
            if (_status.Text != status) _status.Text = status;
        }
        finally { _refreshing = false; }
    }

    internal static bool IsNavidromeLease(string path) => Path.IsPathFullyQualified(path) &&
        string.Equals(Path.GetDirectoryName(Path.GetFullPath(path)), Path.Combine(Path.GetTempPath(),"Spotless-Navidrome"), StringComparison.OrdinalIgnoreCase) &&
        Guid.TryParseExact(Path.GetFileNameWithoutExtension(path), "N", out _);

    internal static void SweepAbandonedLeases()
    {
        // A crash can strand a local server buffer. Avoid touching foreign entries,
        // recent leases, or a directory replaced by a junction.
        try
        {
            var directory = new DirectoryInfo(Path.Combine(Path.GetTempPath(),"Spotless-Navidrome"));
            if (!directory.Exists || !Spotless.Core.LocalFiles.SafeParents(directory)) return;
            var before = DateTime.UtcNow.AddDays(-1);
            foreach (var file in directory.EnumerateFiles("*",SearchOption.TopDirectoryOnly).Take(256))
            {
                try
                {
                    if (file.LastWriteTimeUtc<before && (file.Attributes & FileAttributes.ReparsePoint)==0)
                        DeleteLease(file.FullName);
                }
                catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
            }
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException) { }
    }

    internal static void DeleteLease(string? path)
    {
        if (path is null || !IsNavidromeLease(path)) return;
        if (!TryDelete(path)) _ = RetryAsync(path);
        static bool TryDelete(string lease)
        {
            try { File.Delete(lease); return true; }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException) { return false; }
        }
        static async Task RetryAsync(string lease)
        {
            foreach (var delay in new[] { 120, 350, 950 })
            {
                await Task.Delay(delay).ConfigureAwait(false);
                if (TryDelete(lease)) return;
            }
        }
    }
}
#endif
