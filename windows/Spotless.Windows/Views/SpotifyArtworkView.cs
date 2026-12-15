using System.Runtime.InteropServices;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Microsoft.UI.Xaml.Media.Imaging;
using Spotless.Core;
using Spotless.Windows.SpotifyOfficial;
using Windows.Storage.Streams;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private SpotifyArtworkCache? _spotifyArtwork;
    private string? _spotifyArtworkAccount;

    private void BindSpotifyArtwork(SpotifyLibrarySnapshot? view)
    {
        string? account = view != null && !_spotifyFixture && !_spotifyWelcomeFixture &&
            CanConnectSpotify && view.AccountId == SpotifyOfficialClient.AccountId ? view.AccountId : null;
        if (account == _spotifyArtworkAccount) return;
        ClearSpotifyArtwork();
        if (!string.IsNullOrEmpty(account))
        {
            _spotifyArtworkAccount = account;
            _spotifyArtwork = new SpotifyArtworkCache();
        }
    }

    private void ClearSpotifyArtwork()
    {
        var prior = _spotifyArtwork;
        (_spotifyArtwork, _spotifyArtworkAccount) = (null, null);
        prior?.Dispose();
    }

    // Spotify supplies the image exactly as returned. Only fit/resize it; never crop,
    // extract a palette, blur it, or put text, branding, or playback controls on it.
    private FrameworkElement SpotifyCover(Uri? uri, double size, string label, bool thumbnail = false, bool hero = false)
    {
        Brush backdrop = thumbnail
            ? Ui.Brush("#ECEFEB")
            : Ui.Gradient(("#ECE4DF",0),("#EEECE8",.65),("#E2EAE2",1));
        var content = new Grid { Background = backdrop };
        var icon = Ui.Icon(thumbnail ? "file" : "queue", "#6C776D", thumbnail ? 15 : 29);
        icon.HorizontalAlignment = HorizontalAlignment.Center;
        icon.VerticalAlignment = VerticalAlignment.Center;
        content.Children.Add(icon);
        var art = new Image
        {
            Stretch = Stretch.Uniform, HorizontalAlignment = HorizontalAlignment.Stretch,
            VerticalAlignment = VerticalAlignment.Stretch, Visibility = Visibility.Collapsed
        };
        AutomationProperties.SetAccessibilityView(art, AccessibilityView.Raw);
        content.Children.Add(art);
        var frame = Ui.Card(backdrop, thumbnail ? 4 : 8, content);
        frame.Height = size;
        frame.MaxWidth = size;
        frame.HorizontalAlignment = HorizontalAlignment.Stretch;
        AutomationProperties.SetName(frame, label);
        AutomationProperties.SetAutomationId(frame, thumbnail ? "SpotlessSpotifyTrackArtwork" :
            hero ? "SpotlessSpotifyHeroArtwork" : "SpotlessSpotifyPlaylistArtwork");
        if (_spotifyArtwork is not { } coverSource || !SpotifyArtworkUri.IsAllowed(uri)) return frame;

        CancellationTokenSource? pending = null;
        bool visible = hero;
        bool attempted = false;
        async void DrawIfVisible()
        {
            if (!visible || attempted || pending != null || !frame.IsLoaded || _screen != "spotify" ||
                !ReferenceEquals(coverSource, _spotifyArtwork)) return;
            attempted = true;
            var load = CancellationTokenSource.CreateLinkedTokenSource(_lifetime.Token);
            pending = load;
            try
            {
                var bytes = await coverSource.GetAsync(uri, load.Token);
                if (bytes == null || load.IsCancellationRequested || !ReferenceEquals(coverSource, _spotifyArtwork)) return;
                using var stream = new InMemoryRandomAccessStream();
                using (var writer = new DataWriter(stream))
                {
                    writer.WriteBytes(bytes);
                    await writer.StoreAsync();
                    await writer.FlushAsync();
                    writer.DetachStream();
                }
                if (load.IsCancellationRequested) return;
                stream.Seek(0);
                var bitmap = new BitmapImage { DecodePixelWidth = thumbnail ? 112 : hero ? 544 : 384 };
                await bitmap.SetSourceAsync(stream);
                if (load.IsCancellationRequested || !visible || _screen != "spotify" || !frame.IsLoaded ||
                    !ReferenceEquals(coverSource, _spotifyArtwork)) return;
                art.Source = bitmap;
                art.Visibility = Visibility.Visible;
                icon.Visibility = Visibility.Collapsed;
            }
            catch (Exception e) when (e is OperationCanceledException or COMException or IOException or InvalidOperationException
                or ArgumentException or UnauthorizedAccessException) { /* Keep the intentional placeholder. */ }
            finally
            {
                if (ReferenceEquals(pending, load)) pending = null;
                bool interrupted = load.IsCancellationRequested;
                load.Dispose();
                if (interrupted && art.Source == null)
                {
                    attempted = false;
                    if (visible && frame.IsLoaded) DrawIfVisible();
                }
            }
        }
        frame.Loaded += (_, _) => DrawIfVisible();
        frame.EffectiveViewportChanged += (_, change) =>
        {
            var view = change.EffectiveViewport;
            bool isVisible = view.Width > 0 && view.Height > 0 && view.Right > 0 && view.Bottom > 0 &&
                view.Left < frame.ActualWidth && view.Top < frame.ActualHeight;
            if (visible != isVisible && !isVisible && art.Source == null)
            {
                pending?.Cancel();
                attempted = false;
            }
            visible = isVisible;
            DrawIfVisible();
        };
        frame.Unloaded += (_, _) =>
        {
            visible = false;
            pending?.Cancel();
            attempted = false;
            art.Source = null;
            art.Visibility = Visibility.Collapsed;
            icon.Visibility = Visibility.Visible;
        };
        return frame;
    }
}
