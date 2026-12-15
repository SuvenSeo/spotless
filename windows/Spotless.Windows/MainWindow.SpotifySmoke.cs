using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Automation.Provider;
using Microsoft.UI.Xaml.Controls;
using Microsoft.UI.Xaml.Media;
using Spotless.Core;
using Spotless.Windows.SpotifyOfficial;
using System.Net;
using System.Text.Json;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    private const string QaSpotifyOwner = "fixture-no-real-account";
    private const string QaSpotifyName = "Synthetic Midnight Archive";
    private const string QaSpotifySecondName = "Synthetic Quiet Signals";
    private const string QaSpotifyList = "FixtureQaPlaylist00001";
    private const string QaSpotifySecond = "FixtureQaPlaylist00002";

    private async Task CheckSpotifyDisabledAfterRestartAsync()
    {
        var fake = new UiSpotifyOfflineFixture();
        RequireUi(!await LoadSpotifySmokeFixtureAsync(fake, QaSpotifyOwner) && fake.IndexReads == 0,
            "The app accepted synthetic data without the explicit fixture flag.");
        OpenSpotifyLibrary();
        await WaitSpotifyUiAsync(() => FindUi(Shell, "SpotlessSpotifyConnect") is Button { IsLoaded: true, IsEnabled: false },
            "The default disabled connection was not rendered after restart.");
        RequireUi(!CanConnectSpotify && !SpotifyOfficialClient.IsConnected && _spotifySession.View.Snapshot == null,
            "The fixture connection survived restart.");
        GoBack();
    }

    private async Task<object> CheckSpotifyNativeAsync(string evidence)
    {
        var files = _state.Files.ToArray();
        var folders = _state.Folders.ToArray();
        var favorites = _state.Favorites.ToArray();
        var playlistIds = _state.Playlists.Select(x => x.Id).ToArray();
        var queue = _queue.Items.ToArray();
        var track = Current?.Id;
        var captures = new Dictionary<string, string>();
        var fake = new UiSpotifyOfflineFixture();
        var welcome = await CheckWelcomeSpotifyConnectAsync(evidence);
        Navigate("library");
        await WaitSpotifyUiAsync(() => FindSpotifyButton(Shell, "Open Spotify library") is { IsLoaded: true, IsEnabled: true },
            "Library no longer exposes a Spotify entry.");
        InvokeSpotifyButton(FindSpotifyButton(Shell, "Open Spotify library")!);
        await WaitSpotifyUiAsync(() => _screen == "spotify" &&
            FindUi(Shell, "SpotlessSpotifyConnect") is Button { IsLoaded: true, IsEnabled: false },
            "Unregistered product has no honest disabled state.");
        RequireUi(!CanConnectSpotify && !SpotifyOfficialClient.IsConnected && _spotifySession.View.Snapshot == null,
            "Spotify auto-connected in an unregistered build.");
        captures["spotify-unconfigured"] = await CaptureAsync("spotify-unconfigured", evidence);
        if (!Environment.GetCommandLineArgs().Contains("--verify-spotify-fixture", StringComparer.Ordinal))
        {
            RequireUi(!await LoadSpotifySmokeFixtureAsync(fake, QaSpotifyOwner) && fake.IndexReads == 0,
                "Unflagged synthetic data unexpectedly loaded.");
            return new { offline = "not requested", captures, welcome };
        }

        RequireUi(await LoadSpotifySmokeFixtureAsync(fake, QaSpotifyOwner) && fake.IndexReads == 1 && fake.DetailReads == 0 &&
            !_spotifyClient!.IsConnected && _spotifyFixture, "Fixture index must not sign in or eagerly read track details.");
        captures["spotify-index"] = await CaptureAsync("spotify-index", evidence);
        var indexArt = CheckSpotifyArtworkLayoutSmoke();
        RequireUi(FindUi(Shell, "SpotlessSpotifyAccount") is { IsLoaded: true } &&
            FindSpotifyText(Shell, "Illustrative tracks. No Spotify account is signed in."),
            "The fixture does not visibly identify synthetic content.");
        RequireUi(FindSpotifyControls(Shell, "SpotlessSpotifyPlaylistRow").Select(AutomationProperties.GetName)
            .SequenceEqual(new[] { QaSpotifyName, QaSpotifySecondName }), "Spotify playlist UI changed the provider sort order.");
        RequireUi(_spotifySearchBox is { IsLoaded: true }, "Playlist filter unavailable.");
        _spotifySearchBox!.Text = "quiet";
        await WaitSpotifyUiAsync(() => FindSpotifyControls(Shell, "SpotlessSpotifyPlaylistRow")
                .Select(AutomationProperties.GetName).SequenceEqual(new[] { QaSpotifySecondName }),
            "Typing into the real playlist search did not filter its rows.");
        _spotifySearchBox.Text = "";
        await WaitSpotifyUiAsync(() => FindSpotifyControls(Shell, "SpotlessSpotifyPlaylistRow").Count() == 2,
            "Clearing the playlist search did not restore its rows.");

        var item = FindSpotifyButton(Shell, QaSpotifyName);
        RequireUi(item is { IsLoaded: true }, "First Spotify playlist row is not an interactive button.");
        InvokeSpotifyButton(item!);
        await WaitSpotifyUiAsync(() => _screen == "spotify" && _key == QaSpotifyList && _spotifyOperation == null &&
            FindSpotifyControls(Shell, "SpotlessSpotifyTrackRow").Count() == 4,
            "Selecting a playlist failed to load and render all four occurrences.");
        RequireUi(fake.DetailReads == 1 && FindSpotifyTextCount(Shell, "Fictional Signal") == 2 &&
            FindSpotifyText(Shell, "Track details unavailable") && FindSpotifyText(Shell, "தமிழ்") &&
            FindSpotifyButton(Shell, "Open in Spotify") == null,
            "Duplicate, removed, native-script, or no-external-link rule regressed.");
        captures["spotify-playlist"] = await CaptureAsync("spotify-playlist", evidence);
        var playlistArt = CheckSpotifyArtworkLayoutSmoke();

        fake.FailDetail = true;
        await ClickSpotifyByIdAsync("SpotlessSpotifySync");
        await WaitSpotifyUiAsync(() => _spotifyOperation == null &&
            FindUi(Shell, "SpotlessSpotifyStatus") is { IsLoaded: true },
            "A partial native Spotify sync did not render a diagnosis.");
        RequireUi(_spotifySession.View.IsStale && FindSpotifyControls(Shell, "SpotlessSpotifyTrackRow").Count() == 4 &&
            FindSpotifyTextCount(Shell, "Fictional Signal") == 2 &&
            !FindSpotifyText(Shell, "Unverified replacement"),
            "A partial response replaced the last verified occurrences.");
        captures["spotify-stale"] = await CaptureAsync("spotify-stale", evidence);

        // Exercise the real confirmation dialog's Cancel and Clear branches.
        await ClickSpotifyByIdAsync("SpotlessSpotifyDisconnect");
        await ClickSpotifyPopupButtonAsync("Cancel");
        RequireUi(_spotifyFixture && _spotifySession.View.Snapshot != null, "Canceled disconnect cleared the current session.");
        fake.FailDetail = false;
        fake.HoldDetail = true;
        await ClickSpotifyByIdAsync("SpotlessSpotifySync");
        var request = await fake.DetailEntered.Task.WaitAsync(TimeSpan.FromSeconds(6));
        try
        {
            await ClickSpotifyByIdAsync("SpotlessSpotifyDisconnect");
            await ClickSpotifyPopupButtonAsync("Clear preview");
            await WaitSpotifyUiAsync(() => !_spotifyFixture && _spotifySession.View.Snapshot == null &&
                FindUi(Shell, "SpotlessSpotifyConnect") is Button { IsLoaded: true, IsEnabled: false },
                "Confirming disconnect did not clear the fixture or restore the disabled state.");
            RequireUi(request.IsCancellationRequested && _spotifySession.View.PinnedPlaylistIds.Count == 0,
                "Disconnect left an in-flight read or account-only state.");
        }
        finally { fake.CompleteDetail.TrySetResult(true); }
        await fake.DetailReturned.Task.WaitAsync(TimeSpan.FromSeconds(6));
        captures["spotify-disconnected"] = await CaptureAsync("spotify-disconnected", evidence);
        RequireUi(_spotifySession.View.Snapshot == null && !FindSpotifyText(Shell, QaSpotifyName) &&
            !FindSpotifyText(Shell, "Returned after disconnect"), "Late provider completion resurrected signed-out tracks.");
        RequireUi(_state.Files.SequenceEqual(files) && _state.Folders.SequenceEqual(folders) && _state.Favorites.SetEquals(favorites) &&
            _state.Playlists.Select(x => x.Id).SequenceEqual(playlistIds) && _queue.Items.SequenceEqual(queue) &&
            Current?.Id == track && !_audio.WantsPlay && !SpotifyOfficialClient.IsConnected,
            "Spotify UI changed files, favorites, the local queue, the player, or connection status.");
        Navigate("home");
        return new { offline = "passed", captures, welcome, indexArt, playlistArt, fake.IndexReads, fake.DetailReads, appData = "unchanged",
            disconnect = "cancel and confirm; late result discarded", network = "none; fixtures only" };
    }

    private async Task<string> CheckWelcomeSpotifyConnectAsync(string evidence)
    {
        Navigate("settings");
        await ClickSpotifyByIdAsync("SpotlessSettingsOpenWelcome");
        await WaitSpotifyUiAsync(() => _screen=="welcome" &&
            FindUi(Shell,"SpotlessWelcomeConnect") is Button { IsLoaded:true,IsEnabled:false } &&
            FindSpotifyText(Shell,"Spotify sign-in isn’t configured in this installation."),
            "Unconfigured Welcome didn't show its disabled connection safely.");
        RequireUi(WelcomeCovers.All(cover => File.Exists(Path.Combine(AppContext.BaseDirectory,
                    "Assets", "Welcome", cover.File + ".jpg"))) &&
                 File.Exists(Path.Combine(AppContext.BaseDirectory, "Assets", "Welcome", "CREDITS.md")),
            "The installed welcome gallery omitted artwork or credits.");
        await WaitSpotifyUiAsync(() => FindUi(Shell, "SpotlessWelcomeCoverCredit") is HyperlinkButton { IsLoaded: true } &&
            FindSpotifyText(Shell, "Cutting Loose · Jaimin"), "Initial release art is not visible.");
        await ClickSpotifyByIdAsync("SpotlessWelcomeNextCover");
        await WaitSpotifyUiAsync(() => FindSpotifyText(Shell, "Sandstone") &&
            FindUi(Shell, "SpotlessWelcomeCoverCredit") is HyperlinkButton { NavigateUri.Host: "commons.wikimedia.org" },
            "The actual Next control did not select the adjacent licensed album and credits.");
        await ClickSpotifyByIdAsync("SpotlessWelcomePreviousCover");
        await WaitSpotifyUiAsync(() => FindSpotifyText(Shell, "Cutting Loose · Jaimin"), "Previous did not restore the cover.");
        if (!Ui.HighContrast)
        {
            await ClickSpotifyByIdAsync("SpotlessWelcomeCover0");
            await WaitSpotifyUiAsync(() => FindSpotifyText(Shell, "Amor Sem Igual · New Feel") &&
                FindUi(Shell, "SpotlessWelcomeCover0") is Button card &&
                AutomationProperties.GetItemStatus(card) == "Selected" && card.IsTabStop &&
                FindUi(Shell, "SpotlessWelcomeCover2") is Button { IsTabStop: false },
                "Selecting a real cover did not bring it forward or moved the wrong keyboard tab stop.");
            await ClickSpotifyByIdAsync("SpotlessWelcomePreviousCover");
            await WaitSpotifyUiAsync(() => FindSpotifyText(Shell, "Heavy Metal · Peter Weatherall & Aki Streeter"),
                "The gallery did not wrap at the first cover.");
            await ClickSpotifyByIdAsync("SpotlessWelcomeCover2");
            await WaitSpotifyUiAsync(() => FindSpotifyText(Shell, "Cutting Loose · Jaimin"), "Direct cover selection did not restore center.");
        }
        if (!_smoke || !Environment.GetCommandLineArgs().Contains("--verify-spotify-fixture", StringComparer.Ordinal))
            return "disabled without enrollment";

        await CaptureAsync("welcome-gallery", evidence);
        var originalClient = _spotifyClient;
        var firstAttempt = new TaskCompletionSource<CancellationToken>(TaskCreationOptions.RunContinuationsAsynchronously);
        var wire = new WelcomeSpotifyWire();
        int attempts = 0;
        using var client = SpotifyPlaylistClient.CreateForTests("SyntheticWelcomeClient", wire, async (authorize, ct) =>
        {
            var query=authorize.Query[1..].Split('&').Select(pair=>pair.Split('=',2))
                .ToDictionary(pair=>pair[0],pair=>WebUtility.UrlDecode(pair[1]),StringComparer.Ordinal);
            RequireUi(authorize.GetLeftPart(UriPartial.Path)=="https://accounts.spotify.com/authorize" &&
                query["scope"]=="playlist-read-private playlist-read-collaborative" &&
                query["code_challenge_method"]=="S256", "Welcome requested unexpected authorization scopes.");
            int attempt=Interlocked.Increment(ref attempts);
            if(attempt==1)
            {
                firstAttempt.TrySetResult(ct);
                await Task.Delay(Timeout.Infinite,ct);
            }
            string reply=attempt==2?"error=access_denied":"code=welcome-fixture";
            return query["redirect_uri"]+"?"+reply+"&state="+query["state"];
        });
        _spotifyClient=client;
        _spotifyWelcomeFixture=true;
        try
        {
            Rebuild();
            await ClickSpotifyByIdAsync("SpotlessWelcomeConnect");
            var token=await firstAttempt.Task.WaitAsync(TimeSpan.FromSeconds(6));
            await WaitSpotifyUiAsync(() => FindSpotifyText(Shell,"Continue in your browser. Spotless never sees your password.") &&
                FindUi(Shell,"SpotlessWelcomeConnect") is Button {IsEnabled:false},
                "Welcome didn't visibly enter its pending browser-consent state.");
            await ClickSpotifyByIdAsync("SpotlessWelcomeCancel");
            await WaitSpotifyUiAsync(() => _spotifyOperation==null && token.IsCancellationRequested &&
                FindSpotifyText(Shell,"Sign-in canceled. You can close the browser tab and try again."),
                "Welcome cancel didn't dismiss authorization and restore its retry.");
            RequireUi(wire.Calls==0&&!client.IsConnected&&_screen=="welcome","Canceled Welcome called a provider or moved away.");

            await ClickSpotifyByIdAsync("SpotlessWelcomeConnect");
            await WaitSpotifyUiAsync(() => _spotifyOperation==null &&
                FindSpotifyText(Shell,"Spotify access was not approved. You can try again from your browser."),
                "Spotify consent refusal didn't remain on Welcome with a retry.");
            RequireUi(wire.Calls==0&&!client.IsConnected,"Denied consent submitted a token exchange.");

            await ClickSpotifyByIdAsync("SpotlessWelcomeConnect");
            await WaitSpotifyUiAsync(() => _screen=="spotify" && _spotifyOperation==null &&
                _spotifySession.View.Snapshot is {AccountId:QaSpotifyOwner} &&
                FindSpotifyButton(Shell,QaSpotifyName) is {IsLoaded:true},
                "Successful Welcome sign-in didn't open the signed-in Spotify library.");
            RequireUi(attempts==3&&wire.Calls==3&&client.IsConnected&&
                _state.Settings.GetValueOrDefault(WelcomeCompletedKey)=="yes",
                "Welcome did not finish exactly one authorized metadata sync.");
            return "real Welcome click: cancel, denied/retry, OAuth-shaped fixture, playlist navigation";
        }
        finally
        {
            ClearSpotifyConnectionState();
            _spotifyWelcomeFixture=false;
            _spotifyClient=originalClient;
        }
    }

    private sealed class WelcomeSpotifyWire : HttpMessageHandler
    {
        internal int Calls;
        protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request,CancellationToken ct)
        {
            ct.ThrowIfCancellationRequested();
            int call=Interlocked.Increment(ref Calls);
            string? endpoint=request.RequestUri?.GetLeftPart(UriPartial.Path);
            object body=call switch
            {
                1 when request.Method==HttpMethod.Post && endpoint=="https://accounts.spotify.com/api/token" &&
                    request.Headers.Authorization==null => new
                    {
                        access_token="welcome-fixture-token",refresh_token="welcome-fixture-renew",token_type="Bearer",
                        scope="playlist-read-private playlist-read-collaborative",expires_in=3600
                    },
                2 when request.Method==HttpMethod.Get && endpoint=="https://api.spotify.com/v1/me" &&
                    request.Headers.Authorization?.Parameter=="welcome-fixture-token" => new {account_id=QaSpotifyOwner},
                3 when request.Method==HttpMethod.Get && endpoint=="https://api.spotify.com/v1/me/playlists" &&
                    request.Headers.Authorization?.Parameter=="welcome-fixture-token" => new
                    {
                        offset=0,total=1,next=(string?)null,
                        items=new[]{new{id=QaSpotifyList,name=QaSpotifyName,owner=new{display_name="Fixture owner"}}}
                    },
                _ => throw new InvalidOperationException("The Welcome fixture received an unexpected request.")
            };
            return Task.FromResult(new HttpResponseMessage(HttpStatusCode.OK)
                {Content=new StringContent(JsonSerializer.Serialize(body))});
        }
    }

    private static async Task WaitSpotifyUiAsync(Func<bool> predicate, string error)
    {
        var timer = System.Diagnostics.Stopwatch.StartNew();
        while (!predicate() && timer.Elapsed < TimeSpan.FromSeconds(6)) await Task.Delay(25);
        RequireUi(predicate(), error);
    }

    private async Task ClickSpotifyByIdAsync(string automationId)
    {
        await WaitSpotifyUiAsync(() => FindUi(Shell, automationId) is Button { IsLoaded: true, IsEnabled: true },
            $"Expected an enabled UI control: {automationId}");
        InvokeSpotifyButton((Button)FindUi(Shell, automationId)!);
    }

    private async Task ClickSpotifyPopupButtonAsync(string buttonLabel)
    {
        Button? Find() => Shell.XamlRoot is { } root
            ? VisualTreeHelper.GetOpenPopupsForXamlRoot(root)
                .Select(popup => FindSpotifyButton(popup.Child, buttonLabel)).FirstOrDefault(button => button is { IsEnabled: true })
            : null;
        await WaitSpotifyUiAsync(() => Find() is { IsLoaded: true, ActualWidth: > 0 },
            $"Expected disconnect dialog control: {buttonLabel}");
        InvokeSpotifyButton(Find()!);
        await WaitSpotifyUiAsync(() => Find() is not { IsLoaded: true, ActualWidth: > 0 },
            "The confirmation dialog did not dismiss.");
    }

    private static void InvokeSpotifyButton(Button button)
    {
        var peer = FrameworkElementAutomationPeer.CreatePeerForElement(button);
        if (peer?.GetPattern(PatternInterface.Invoke) is not IInvokeProvider invoke)
            throw new InvalidOperationException("Could not invoke native Spotify button.");
        invoke.Invoke();
    }

    private static FrameworkElement[] FindSpotifyControls(DependencyObject? root, string id) =>
        SpotifyElements(root).Where(x => AutomationProperties.GetAutomationId(x) == id).ToArray();

    private static Button? FindSpotifyButton(DependencyObject? root, string label) =>
        SpotifyElements(root).OfType<Button>().FirstOrDefault(button =>
            AutomationProperties.GetName(button) == label || button.Content as string == label);

    private static bool FindSpotifyText(DependencyObject? root, string text) => FindSpotifyTextCount(root, text) != 0;
    private static int FindSpotifyTextCount(DependencyObject? root, string text) =>
        SpotifyElements(root).OfType<TextBlock>().Count(x => x.IsLoaded && x.Text == text);

    private static IEnumerable<FrameworkElement> SpotifyElements(DependencyObject? root)
    {
        if (root == null) yield break;
        if (root is FrameworkElement element) yield return element;
        for (int i = 0; i < VisualTreeHelper.GetChildrenCount(root); i++)
            foreach (var child in SpotifyElements(VisualTreeHelper.GetChild(root, i)))
                yield return child;
    }

    private sealed class UiSpotifyOfflineFixture : ISpotifyLibrarySource
    {
        private const string FixtureTrack = "FixtureQaSong000000001";
        internal int IndexReads;
        internal int DetailReads;
        internal bool FailDetail;
        internal bool HoldDetail;
        internal TaskCompletionSource<CancellationToken> DetailEntered { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
        internal TaskCompletionSource<bool> CompleteDetail { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);
        internal TaskCompletionSource<bool> DetailReturned { get; } = new(TaskCreationOptions.RunContinuationsAsynchronously);

        private static SpotifyPlaylist Header(string id) =>
            new(id, id == QaSpotifyList ? QaSpotifyName : QaSpotifySecondName, "Fictional owner", null, null,
                SpotifyCollection<SpotifyTrackSlot>.NotRequested, "one", QaSpotifyOwner);

        public Task<SpotifyLibrarySnapshot> ReadAsync(CancellationToken ct)
        {
            ct.ThrowIfCancellationRequested();
            Interlocked.Increment(ref IndexReads);
            return Task.FromResult(new SpotifyLibrarySnapshot(QaSpotifyOwner,
                new(SpotifyReadStatus.Complete, [Header(QaSpotifyList), Header(QaSpotifySecond)], 2),
                SpotifyCollection<SpotifyTrackSlot>.NotRequested));
        }

        public async Task<SpotifyPlaylist> ReadPlaylistAsync(string id, CancellationToken ct)
        {
            ct.ThrowIfCancellationRequested();
            Interlocked.Increment(ref DetailReads);
            var list = Header(id);
            if (HoldDetail)
            {
                DetailEntered.TrySetResult(ct);
                // Model a transport that returns despite an issued cancellation.
                await CompleteDetail.Task.WaitAsync(TimeSpan.FromSeconds(12)).ConfigureAwait(false);
                DetailReturned.TrySetResult(true);
                return list with { Tracks = new(SpotifyReadStatus.Complete,
                    [new(0, FixtureTrack, "Returned after disconnect", "Fictional artist", null, null, SpotifyItemStatus.Listed)], 1) };
            }
            if (FailDetail)
                return list with { Tracks = new(SpotifyReadStatus.Partial,
                    [new(0, FixtureTrack, "Unverified replacement", null, null, null, SpotifyItemStatus.Listed)], 4,
                    SpotifyReadProblem.Network) };
            return list with { Tracks = new(SpotifyReadStatus.Complete, [
                new(0, FixtureTrack, "Fictional Signal", "Fictional artist", "Midnight", null, SpotifyItemStatus.Listed),
                new(1, null, null, null, null, null, SpotifyItemStatus.Unavailable),
                new(2, "FixtureQaSong000000002", "தமிழ்", "Fictional artist", "Midnight", null, SpotifyItemStatus.Listed),
                new(3, FixtureTrack, "Fictional Signal", "Fictional artist", "Midnight", null, SpotifyItemStatus.Listed)
            ], 4) };
        }
    }
}
