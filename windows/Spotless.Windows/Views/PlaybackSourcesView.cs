#if SPOTLESS_MUSIC_SOURCES
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Controls;
using Spotless.Windows.Playback;
using global::Windows.Storage.Streams;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private ExternalAudioWindow? _sourcePlayer;
    private long _externalAudioIntent, _sourcePlayerIntent;
    private sealed record MovePermission(ExternalAudioWindow Window,long Revision);
    private MovePermission? _sourceMove;

    private bool IsExternalAudioMoveCurrent(string provider) =>
        _sourceMove is { } permission && ReferenceEquals(_sourcePlayer,permission.Window)
        && permission.Window.Audio.IntentRevision==permission.Revision && IsExternalAudioActive(provider);

    private long ClaimExternalAudioIntent() => ++_externalAudioIntent;
    private bool IsExternalAudioIntentCurrent(long intent) =>
        !_closed && !_closing && intent == _externalAudioIntent;

    private void RestorePriorSourceControls(long intent,ExternalAudioWindow? prior)
    {
        // A failed manual lookup must not leave the still-playing track's controls stale.
        // Never decrement the global generation or restore a replaced player.
        if (prior is not null && ReferenceEquals(_sourcePlayer,prior) && IsExternalAudioIntentCurrent(intent))
            _sourcePlayerIntent=intent;
    }

    private FrameworkElement PlaybackSourcesPage()
    {
        var panel = Ui.VStack(14);
        panel.MaxWidth = 760;
        panel.HorizontalAlignment = HorizontalAlignment.Left;
        panel.Children.Add(Heading("Music sources"));
        panel.Children.Add(Ui.Text("Choose where to listen. Each source keeps its own catalogue and controls.",
            15, Ui.Muted, wrap:true));
        Add("Local library", "Music you already own. Plays without an account or connection.", "folder", () => Navigate("library"));
        Add("Navidrome", "Connect to your own music server and play original files.", "disc", ShowNavidrome);
        Add("Jamendo", "Find independent music and play full tracks with their original credits.", "wave", ShowJamendo);
        Add("YouTube", "Open a video in the visible YouTube player. Not lossless audio.", "play", ShowYouTube);
        return Ui.Scroll(panel);

        void Add(string title, string description, string icon, Action open)
        {
            var card = Ui.VStack(5);
            var button = Ui.Pill(title, icon, open);
            AutomationProperties.SetAutomationId(button, "SpotlessSource" + title.Replace(" ", ""));
            card.Children.Add(button);
            card.Children.Add(Ui.Text(description, 13, Ui.Muted, wrap:true));
            panel.Children.Add(Ui.Card(Ui.Brush("#F4EFEB"), 16, card, pad:new Thickness(15,12,15,12)));
        }
    }

    private void StopExternalAudio()
    {
        var old = _sourcePlayer;
        _sourcePlayer = null;
        old?.Close();
    }

    private bool IsExternalAudioActive(string provider) =>
        !_closed && !_closing && _sourcePlayer?.Provider == provider;

    private void StopExternalAudio(string provider)
    {
        if (IsExternalAudioActive(provider)) { ClaimExternalAudioIntent(); StopExternalAudio(); }
    }

    private void DetachAudioOutputs()
    {
        ++_loadSerial;
        _audio.Stop();
        StopExternalAudio();
    }

    private Task StopOtherAudioForExternalVideo()
    {
        if (!_closed && !_closing)
        {
            ClaimExternalAudioIntent();
            DetachAudioOutputs();
        }
        return Task.CompletedTask;
    }

    private Task<bool> PlayExternalAudioAsync(string temporaryFilePath, string title, string subtitle, string provider,
        Func<bool,Task<bool>>? move = null)
    {
        if (!ExternalAudioWindow.IsNavidromeLease(temporaryFilePath))
            throw new ArgumentException("The playback file is not a private music-source lease.", nameof(temporaryFilePath));
        return StartExternalAudioAsync(title, subtitle, provider, null, null,
            audio => audio.LoadAsync(temporaryFilePath, true, title, subtitle, provider, hasQueue: move is not null),
            temporaryFilePath, move: move);
    }

    private Task<bool> PlayExternalAudioAsync(IRandomAccessStream input, string mime, string title, string subtitle,
        string provider, Uri? providerPage = null, Uri? licensePage = null, Func<bool,Task<bool>>? move = null)
    {
        return StartExternalAudioAsync(title, subtitle, provider, providerPage, licensePage,
            audio => audio.LoadExternalAsync(input, mime, title, subtitle, move is not null), unattachedInput: input, move: move);
    }

    private async Task<bool> StartExternalAudioAsync(string title, string subtitle, string provider,
        Uri? providerPage, Uri? licensePage, Func<AudioEngine,Task> start, string? localLease = null,
        IRandomAccessStream? unattachedInput = null, Func<bool,Task<bool>>? move = null)
    {
        ExternalAudioWindow? player = null;
        try
        {
            if (_closed || _closing) return false;
            StopYouTube();
            DetachAudioOutputs();
            if (_closed || _closing) return false;
            async Task<bool> MoveIfStillCurrent(bool previous)
            {
                if (player is null || !ReferenceEquals(_sourcePlayer,player) || !IsExternalAudioIntentCurrent(_sourcePlayerIntent))
                    return false;
                var permission = _sourceMove = new MovePermission(player,player.Audio.IntentRevision);
                try { return await move!(previous); }
                finally { if (ReferenceEquals(_sourceMove,permission)) _sourceMove=null; }
            }
            player = new ExternalAudioWindow(title, subtitle, provider, providerPage, licensePage, localLease, _audio.Volume,
                move is null ? null : MoveIfStillCurrent);
            localLease = null;
            _sourcePlayer = player;
            _sourcePlayerIntent = _externalAudioIntent;
            player.Closed += (_,_) =>
            {
                if (ReferenceEquals(_sourcePlayer,player)) { _sourcePlayer = null; ClaimExternalAudioIntent(); }
            };
            player.Activate();
            var opening = start(player.Audio);
            unattachedInput = null; // The engine owns the backing stream from here.
            await opening;
            return ReferenceEquals(_sourcePlayer, player) && player.Audio.IsOpen;
        }
        catch
        {
            if (player is not null && ReferenceEquals(_sourcePlayer, player)) StopExternalAudio();
            Notice("Couldn’t start playback","Open the track from its source and try again.",InfoBarSeverity.Warning);
            return false;
        }
        finally
        {
            unattachedInput?.Dispose();
            ExternalAudioWindow.DeleteLease(localLease);
        }
    }
}
#endif
