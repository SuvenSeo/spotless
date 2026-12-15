using Microsoft.UI.Dispatching;
using Spotless.Core;
using global::Windows.Media.Core;
using global::Windows.Media.Playback;
using global::Windows.Storage;
using global::Windows.Storage.Streams;
using FilePath = System.IO.Path;

namespace Spotless.Windows.Playback;

/// <summary>
/// One UI-thread owner and one Windows decoder per active file. Events are always
/// delivered on the owning dispatcher. The queue, including repeat and shuffle,
/// lives above this class; an error is never treated as end-of-track.
/// </summary>
public sealed class AudioEngine : IDisposable
{
    private readonly DispatcherQueue _ui = DispatcherQueue.GetForCurrentThread()
        ?? throw new InvalidOperationException("Construct the audio engine on the window thread.");
    private Load? _current;
    private bool _disposed;
    private double _volume = 0.8;

    public event Action? Changed;
    public event Action? Ended;
    public event Action? PreviousRequested;
    public event Action? NextRequested;

    public string Path { get; private set; } = "";
    public string Format { get; private set; } = "";
    public string SourceDetails { get; private set; } = "";
    public string Error { get; private set; } = "";
    public TimeSpan Duration { get; private set; }
    public bool IsPlaying { get; private set; }
    public bool IsLoading { get; private set; }
    public bool CanSeek { get; private set; }
    public bool WantsPlay => _current?.Intent.WantsPlay == true;
    internal long IntentRevision => _current?.Intent.Revision ?? -1;
    internal bool IsOpen => _current?.Opened == true;
    public bool HasPendingSeek => _current?.Intent.PendingSeek.HasValue == true;
    public bool HasSystemControls => _current?.Controls?.Attached == true;

    public TimeSpan Position
    {
        get
        {
            if (_current is not { Opened: true } active) return TimeSpan.Zero;
            if (active.Intent.AtEnd) return Duration;
            try
            {
                var position = active.Player!.PlaybackSession.Position;
                if (position < TimeSpan.Zero) return TimeSpan.Zero;
                return Duration > TimeSpan.Zero && position > Duration ? Duration : position;
            }
            catch (Exception) { return TimeSpan.Zero; } // Closed endpoint during device change.
        }
    }

    public double Volume
    {
        get => _volume;
        set
        {
            if (_disposed || !double.IsFinite(value)) return;
            RequireUI();
            var volume = Math.Clamp(value, 0, 1);
            if (volume == _volume) return;
            _volume = volume;
            if (_current is { Player: not null } active)
                Run(active, () => active.Player.Volume = volume);
            Changed?.Invoke();
        }
    }

    /// <summary>
    /// Completes at MediaOpened, failure or supersession. Check Path and Error after
    /// awaiting; loading never implies playback. Stop/dispose cancel the active intent.
    /// </summary>
    public Task LoadAsync(string path, bool play = true, string? title = null, string? artist = null,
        string? album = null, string? artPath = null, bool hasQueue = true)
    {
        if (_disposed) return Task.CompletedTask;
        RequireUI();
        ClearCurrent();
        Path = path ?? "";
        IsLoading = true;
        var load = new Load(this, play) { HasQueue = hasQueue };
        _current = load;
        load.StartDeadline(_ui);
        Changed?.Invoke();
        if (_current == load)
            _ = OpenAsync(load, Path, title, artist, album, artPath);
        return load.Ready.Task;
    }

    // App-owned provider bodies share the same
    // decoder, timeout, cancellation, and intent checks as local tracks.
    internal Task LoadExternalAsync(IRandomAccessStream input, string mime, string title, string artist, bool hasQueue = false)
    {
        ArgumentNullException.ThrowIfNull(input);
        if (_disposed) { input.Dispose(); return Task.CompletedTask; }
        RequireUI();
        return OpenExternal(load =>
        {
            load.Input = input;
            load.Source = MediaSource.CreateFromStream(input, mime);
        }, title, artist, hasQueue);
    }

    private Task OpenExternal(Action<Load> prepare, string title, string artist, bool hasQueue)
    {
        ClearCurrent();
        IsLoading = true;
        var load = new Load(this, true) { External = true, HasQueue = hasQueue };
        _current = load;
        load.StartDeadline(_ui);
        try
        {
            prepare(load);
            if (_current == load) PreparePlayer(load, title, artist, "", null);
            Changed?.Invoke();
        }
        catch (Exception e)
        {
            if (_current == load) Fail(load, Explain(e));
        }
        return load.Ready.Task;
    }

    private void PreparePlayer(Load load, string title, string artist, string album, string? artPath)
    {
        var player = load.Player = new MediaPlayer();
        player.AutoPlay = false;
        player.AudioCategory = MediaPlayerAudioCategory.Media;
        player.Volume = _volume;
        load.Item = new MediaPlaybackItem(load.Source!);
        load.Bind();
        load.Controls = new SystemTransport(_ui, action => Post(load, action), Play, Pause, Stop, Seek,
            () => PreviousRequested?.Invoke(), () => NextRequested?.Invoke(), () => Position);
        load.Controls.Attach(player, title, artist, album, artPath, load.Cancellation.Token, hasQueue: load.HasQueue);
        player.Source = load.Item;
    }

    private async Task OpenAsync(Load load, string path, string? title, string? artist,
        string? album, string? artPath)
    {
        try
        {
            var token = load.Cancellation.Token;
            var local = await Task.Run(() =>
            {
                var input = LocalMediaPicker.LocalPath(path);
                if (input is null || !LibraryScanner.Extensions.Contains(FilePath.GetExtension(input),
                        StringComparer.OrdinalIgnoreCase))
                    throw new NotSupportedException();
                // Validate again at use time (the saved path may have changed
                // since import). Avoid blocking UI on a slow removable drive.
                if (!LocalFiles.TryFile(input, out _)) throw new FileNotFoundException();
                return input;
            }, token);
            if (_current != load) return;
            var file = await StorageFile.GetFileFromPathAsync(local).AsTask(token);
            if (_current != load) return;

            // AutoPlay remains disabled. Play is sent only after MediaOpened, using
            // the last intent (including Pause or Seek during file access).
            load.Source = MediaSource.CreateFromStorageFile(file);
            PreparePlayer(load,
                string.IsNullOrWhiteSpace(title) ? FilePath.GetFileNameWithoutExtension(local) : title,
                artist ?? "", album ?? "", artPath);
        }
        catch (Exception e)
        {
            if (_current == load) Fail(load, Explain(e));
        }
    }

    public void Play()
    {
        RequireUI();
        if (_current is not { } load) return;
        load.Intent.Play();
        if (!load.Opened) { Changed?.Invoke(); return; }
        Run(load, () =>
        {
            ApplyPendingSeek(load);
            load.PlaySent = true;
            load.Player!.Play();
        });
    }

    public void Pause()
    {
        RequireUI();
        if (_current is not { } load) return;
        load.Intent.Pause();
        load.PlaySent = false;
        if (!load.Opened) { Changed?.Invoke(); return; }
        Run(load, () => load.Player!.Pause());
    }

    public void Toggle()
    {
        // An externally paused endpoint can differ from our last request.
        if (WantsPlay && (IsPlaying || IsLoading || _current?.PlaySent == true)) Pause();
        else Play();
    }

    public void Seek(TimeSpan position)
    {
        RequireUI();
        if (_current is not { } load) return;
        if (load.Opened && !CanSeek) return;
        load.Intent.Seek(position);
        if (load.Opened) load.ScheduleSeek(_ui);
    }

    private void ApplyPendingSeek(Load load)
    {
        load.CancelScheduledSeek();
        var target = load.Intent.TakeSeek(Duration);
        if (CanSeek && target.HasValue)
            load.Player!.PlaybackSession.Position = target.Value;
    }

    public void Stop()
    {
        if (_disposed) return;
        RequireUI();
        ClearCurrent();
        Changed?.Invoke();
    }

    private void OnOpened(Load load)
    {
        if (load.Opened) return;
        load.Opened = true;
        load.StopDeadline();
        ReadSourceDetails(load.Item!);
        UpdateSession(load);
        ApplyPendingSeek(load);
        if (load.Intent.WantsPlay)
        {
            load.PlaySent = true;
            load.Player!.Play();
        }
        load.Ready.TrySetResult(true);
        Changed?.Invoke();
    }

    private void UpdateSession(Load load)
    {
        if (!load.Opened) return;
        var session = load.Player!.PlaybackSession;
        var state = session.PlaybackState;
        Duration = session.NaturalDuration > TimeSpan.Zero ? session.NaturalDuration : TimeSpan.Zero;
        CanSeek = session.CanSeek;
        IsPlaying = state == MediaPlaybackState.Playing && !load.Intent.AtEnd;
        if (IsPlaying)
        {
            load.PlaySent = false;
            // A Play command already in the OS queue can arrive after Pause.
            if (!load.Intent.WantsPlay) load.Player.Pause();
        }
        IsLoading = state is MediaPlaybackState.Opening or MediaPlaybackState.Buffering;
        load.Controls?.Refresh(IsPlaying, IsLoading, load.Intent.AtEnd, Duration, CanSeek);
    }

    private void StateChanged(Load load)
    {
        if (!load.Opened) return;
        UpdateSession(load);
        Changed?.Invoke();
    }

    private void MediaEnded(Load load, long revision)
    {
        if (!load.Opened || !load.Intent.AcceptEnd(revision)) return;
        IsPlaying = IsLoading = false;
        load.Controls?.Refresh(false, false, true, Duration, CanSeek);
        Changed?.Invoke();
        // A Changed subscriber may have replaced the track or paused it.
        if (_current == load && load.Intent.Revision == revision) Ended?.Invoke();
    }

    private void ReadSourceDetails(MediaPlaybackItem item)
    {
        // These are the selected track's source properties, not a promise about
        // WASAPI, the output device, mastering, or bit-perfect playback.
        Format = "Local";
        SourceDetails = "Local audio";
        try
        {
            var tracks = item.AudioTracks;
            var index = tracks.SelectedIndex;
            if (index < 0 && tracks.Count == 1) index = 0;
            if (index < 0 || index >= tracks.Count) return;
            var properties = tracks[index].GetEncodingProperties();
            Format = properties.Subtype?.ToUpperInvariant() switch
            {
                "FLAC" => "FLAC", "ALAC" => "ALAC",
                "AAC" or "AAC_ADTS" or "AAC-ADTS" or "ADTS" => "AAC",
                "MP3" => "MP3", "PCM" => "PCM", "FLOAT" => "Float PCM",
                _ => "Local"
            };
            var parts = new List<string> { Format == "Local" ? "Local audio" : Format };
            if (Format is "FLAC" or "ALAC" or "PCM" or "Float PCM")
            {
                if (properties.BitsPerSample is > 0 and <= 64)
                    parts.Add($"{properties.BitsPerSample}-bit");
            }
            else if (properties.Bitrate > 0)
                parts.Add($"{properties.Bitrate / 1000.0:0} kbps");
            if (properties.SampleRate > 0) parts.Add($"{properties.SampleRate / 1000.0:0.###} kHz");
            if (properties.ChannelCount > 0)
                parts.Add(properties.ChannelCount switch
                {
                    1 => "Mono", 2 => "Stereo", _ => $"{properties.ChannelCount} channels"
                });
            SourceDetails = string.Join(" · ", parts);
        }
        catch (Exception) { /* Optional metadata must never prevent playback. */ }
    }

    private void Post(Load load, Action action) =>
        _ui.TryEnqueue(() =>
        {
            // Only object identity is authoritative. Equal paths may be distinct
            // queue occurrences and an earlier player may already be disposed.
            if (_current == load) Run(load, action);
        });

    private void RequireUI()
    {
        if (!_ui.HasThreadAccess)
            throw new InvalidOperationException("Audio transport must be called on the window thread.");
    }

    private void Run(Load load, Action action)
    {
        try { action(); }
        catch (Exception e) when (e is System.Runtime.InteropServices.COMException or InvalidOperationException
                                       or IOException or UnauthorizedAccessException or ArgumentException)
        {
            if (_current == load) Fail(load, Explain(e));
        }
    }

    private static string Explain(Exception e) => e switch
    {
        FileNotFoundException or DirectoryNotFoundException =>
            "This file isn’t available locally. Check the drive or add the original file again.",
        UnauthorizedAccessException => "Spotless can’t open this file. Check its permissions.",
        NotSupportedException => "Choose a local FLAC, WAV, MP3, M4A or AAC file.",
        _ => $"Windows couldn’t open this audio file or output device (0x{e.HResult:X8})."
    };

    private void Fail(Load load, string message)
    {
        if (_current != load) return;
        var attemptedPath = Path;
        ClearCurrent();
        Path = attemptedPath;
        Error = message;
        Changed?.Invoke();
    }

    private void ClearCurrent()
    {
        var old = _current;
        _current = null;
        old?.Dispose();
        Path = Error = Format = SourceDetails = "";
        IsLoading = IsPlaying = CanSeek = false;
        Duration = TimeSpan.Zero;
    }

    public void Dispose()
    {
        if (_disposed) return;
        RequireUI();
        _disposed = true;
        Changed = Ended = PreviousRequested = NextRequested = null;
        ClearCurrent();
    }

    private sealed class Load(AudioEngine owner, bool play) : IDisposable
    {
        internal readonly TransportIntent Intent = new(play);
        internal readonly CancellationTokenSource Cancellation = new();
        internal readonly TaskCompletionSource<bool> Ready = new(TaskCreationOptions.RunContinuationsAsynchronously);
        internal MediaPlayer? Player;
        internal MediaSource? Source;
        internal MediaPlaybackItem? Item;
        internal bool External, HasQueue;
        internal IRandomAccessStream? Input;
        internal SystemTransport? Controls;
        internal bool Opened;
        internal bool PlaySent;
        private DispatcherQueueTimer? _deadline, _seekTimer;

        internal void ScheduleSeek(DispatcherQueue ui)
        {
            // During drag, submit only the latest requested time at most every
            // 40 ms. The timer is per load so a delayed scrub cannot seek Next.
            if (_seekTimer is null)
            {
                _seekTimer = ui.CreateTimer();
                _seekTimer.Interval = TimeSpan.FromMilliseconds(40);
                _seekTimer.IsRepeating = false;
                _seekTimer.Tick += FlushSeek;
            }
            if (!_seekTimer.IsRunning) _seekTimer.Start();
        }

        private void FlushSeek(DispatcherQueueTimer sender, object args)
        {
            if (owner._current == this && Intent.PendingSeek.HasValue)
                owner.Run(this, () => owner.ApplyPendingSeek(this));
        }

        internal void CancelScheduledSeek() => _seekTimer?.Stop();

        internal void StartDeadline(DispatcherQueue ui)
        {
            _deadline = ui.CreateTimer();
            _deadline.Interval = TimeSpan.FromSeconds(20);
            _deadline.IsRepeating = false;
            _deadline.Tick += TimedOut;
            _deadline.Start();
        }

        private void TimedOut(DispatcherQueueTimer sender, object args)
        {
            if (!Opened) owner.Fail(this, External ? "Opening the source timed out." :
                "Opening this file timed out. Check that it’s available locally.");
        }

        internal void StopDeadline()
        {
            if (_deadline is null) return;
            _deadline.Stop();
            _deadline.Tick -= TimedOut;
            _deadline = null;
        }

        internal void Bind()
        {
            Player!.MediaOpened += OnOpen;
            Player.MediaFailed += OnFail;
            Player.MediaEnded += OnEnd;
            Player.PlaybackSession.PlaybackStateChanged += OnState;
            Player.PlaybackSession.NaturalDurationChanged += OnState;
            Player.PlaybackSession.SeekCompleted += OnState;
        }

        private void OnOpen(MediaPlayer sender, object args) => owner.Post(this, () => owner.OnOpened(this));
        private void OnState(MediaPlaybackSession sender, object args) => owner.Post(this, () => owner.StateChanged(this));
        private void OnEnd(MediaPlayer sender, object args)
        {
            var revision = Intent.Revision;
            owner.Post(this, () => owner.MediaEnded(this, revision));
        }

        private void OnFail(MediaPlayer sender, MediaPlayerFailedEventArgs args)
        {
            var message = args.Error switch
            {
                MediaPlayerError.SourceNotSupported => "Windows couldn’t read the audio format. Check the file or codec.",
                MediaPlayerError.DecodingError => "Windows couldn’t decode this audio file.",
                MediaPlayerError.NetworkError => External ? "The audio source could not be reached." :
                    "This file is not available locally. Download the original first.",
                MediaPlayerError.Aborted => "Windows interrupted playback.",
                _ => "Windows couldn’t play this file. Check the audio output device."
            };
            if (args.ExtendedErrorCode is { } error)
            {
                if (error.HResult == unchecked((int)0xC00D36FA))
                    message = "Windows couldn’t open an audio output. Check your speakers or headphones, then try again.";
                message += $" (0x{error.HResult:X8})";
            }
            owner.Post(this, () => owner.Fail(this, message));
        }

        public void Dispose()
        {
            Ready.TrySetResult(false);
            StopDeadline();
            if (_seekTimer is not null)
            {
                _seekTimer.Stop();
                _seekTimer.Tick -= FlushSeek;
                _seekTimer = null;
            }
            Cleanup(Cancellation.Cancel);
            Cancellation.Dispose();
            Controls?.Dispose();
            if (Player is { } player)
            {
                Cleanup(() => player.MediaOpened -= OnOpen);
                Cleanup(() => player.MediaFailed -= OnFail);
                Cleanup(() => player.MediaEnded -= OnEnd);
                Cleanup(() => player.PlaybackSession.PlaybackStateChanged -= OnState);
                Cleanup(() => player.PlaybackSession.NaturalDurationChanged -= OnState);
                Cleanup(() => player.PlaybackSession.SeekCompleted -= OnState);
                Cleanup(player.Pause);
                Cleanup(() => player.Source = null);
                Cleanup(player.Dispose);
            }
            if (Source is { } source) Cleanup(source.Dispose);
            if (Input is { } input) Cleanup(input.Dispose);
        }

        // A closed endpoint may throw on unsubscription. Still release all COM owners.
        private static void Cleanup(Action action)
        {
            try { action(); } catch (Exception) { }
        }
    }
}
