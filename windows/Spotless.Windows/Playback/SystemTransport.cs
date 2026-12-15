using Microsoft.UI.Dispatching;
using Spotless.Core;
using global::Windows.Media;
using global::Windows.Media.Playback;
using global::Windows.Storage;
using global::Windows.Storage.Streams;

namespace Spotless.Windows.Playback;

/// <summary>
/// Manual integration keeps the driver's next/previous keys on the same queue
/// as the window. Optional OS controls must never be required for decoding.
/// </summary>
internal sealed class SystemTransport(DispatcherQueue dispatcher, Action<Action> post,
    Action play, Action pause, Action stop, Action<TimeSpan> seek, Action previous,
    Action next, Func<TimeSpan> readPosition) : IDisposable
{
    private SystemMediaTransportControls? _controls;
    private DispatcherQueueTimer? _timer;
    private TimeSpan _duration;
    private bool _seekable;
    public bool Attached => _controls is not null;

    public void Attach(MediaPlayer player, string title, string artist, string album,
        string? artPath, CancellationToken token, bool hasQueue = true)
    {
        try
        {
            var controls = player.SystemMediaTransportControls;
            player.CommandManager.IsEnabled = false;
            _controls = controls;
            controls.IsPlayEnabled = controls.IsPauseEnabled = controls.IsStopEnabled = true;
            controls.IsPreviousEnabled = controls.IsNextEnabled = hasQueue;
            controls.ButtonPressed += OnButton;
            controls.PlaybackPositionChangeRequested += OnSeek;
            controls.IsEnabled = true;
            controls.PlaybackStatus = MediaPlaybackStatus.Changing;
            _timer = dispatcher.CreateTimer();
            _timer.Interval = TimeSpan.FromSeconds(5);
            _timer.IsRepeating = true;
            _timer.Tick += Tick;
        }
        catch (Exception)
        {
            // Some headless / locked-down Windows sessions have no SMTC.
            Dispose();
            BestEffort(() => player.CommandManager.IsEnabled = true);
            return;
        }

        BestEffort(() =>
        {
            var updater = _controls.DisplayUpdater;
            updater.ClearAll();
            updater.Type = MediaPlaybackType.Music;
            updater.MusicProperties.Title = title;
            updater.MusicProperties.Artist = artist;
            updater.MusicProperties.AlbumTitle = album;
            updater.Update();
        });
        if (!string.IsNullOrWhiteSpace(artPath)) _ = SetArtAsync(artPath, token);
    }

    private async Task SetArtAsync(string path, CancellationToken token)
    {
        try
        {
            if (!await Task.Run(() => LocalFiles.TryFile(path, out _, 12 * 1024 * 1024), token)) return;
            var file = await StorageFile.GetFileFromPathAsync(path).AsTask(token);
            if (_controls is null || token.IsCancellationRequested) return;
            var updater = _controls.DisplayUpdater;
            updater.Thumbnail = RandomAccessStreamReference.CreateFromFile(file);
            updater.Update();
        }
        catch (Exception) { /* The track can play even when cover art is absent. */ }
    }

    private void OnButton(SystemMediaTransportControls sender,
        SystemMediaTransportControlsButtonPressedEventArgs args)
    {
        switch (args.Button)
        {
            case SystemMediaTransportControlsButton.Play: post(play); break;
            case SystemMediaTransportControlsButton.Pause: post(pause); break;
            case SystemMediaTransportControlsButton.Stop: post(stop); break;
            case SystemMediaTransportControlsButton.Previous: post(previous); break;
            case SystemMediaTransportControlsButton.Next: post(next); break;
        }
    }

    private void OnSeek(SystemMediaTransportControls sender, PlaybackPositionChangeRequestedEventArgs args)
    {
        var requested = args.RequestedPlaybackPosition;
        post(() => seek(requested));
    }

    public void Refresh(bool playing, bool loading, bool ended, TimeSpan duration, bool canSeek)
    {
        if (_controls is null) return;
        _duration = duration;
        _seekable = canSeek;
        BestEffort(() =>
        {
            _controls.PlaybackStatus = ended ? MediaPlaybackStatus.Stopped :
                loading ? MediaPlaybackStatus.Changing :
                playing ? MediaPlaybackStatus.Playing : MediaPlaybackStatus.Paused;
            if (playing) _timer?.Start();
            else _timer?.Stop();
        });
        UpdateTimeline();
    }

    private void Tick(DispatcherQueueTimer sender, object args) => UpdateTimeline();

    private void UpdateTimeline()
    {
        if (_controls is null || _duration <= TimeSpan.Zero) return;
        BestEffort(() => _controls.UpdateTimelineProperties(new SystemMediaTransportControlsTimelineProperties
        {
            StartTime = TimeSpan.Zero,
            EndTime = _duration,
            MinSeekTime = TimeSpan.Zero,
            MaxSeekTime = _seekable ? _duration : TimeSpan.Zero,
            Position = readPosition()
        }));
    }

    public void Dispose()
    {
        if (_timer is { } ticker)
        {
            BestEffort(ticker.Stop);
            BestEffort(() => ticker.Tick -= Tick);
            _timer = null;
        }
        if (_controls is not { } controls) return;
        _controls = null;
        BestEffort(() => controls.ButtonPressed -= OnButton);
        BestEffort(() => controls.PlaybackPositionChangeRequested -= OnSeek);
        BestEffort(() => controls.PlaybackStatus = MediaPlaybackStatus.Closed);
        BestEffort(() => controls.DisplayUpdater.ClearAll());
        BestEffort(() => controls.IsEnabled = false);
    }

    private static void BestEffort(Action action)
    {
        try { action(); } catch (Exception) { }
    }
}
