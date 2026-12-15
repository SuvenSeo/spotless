#if SPOTLESS_SPOTIFY_RUNTIME_PROBE
using System.Text.Json;
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Controls;
using Microsoft.Web.WebView2.Core;
using Windows.Graphics;

namespace Spotless.Windows.SpotifyOfficial;

/// <summary>Opt-in diagnostic window, never entered by ordinary launch. A no-account build tests capabilities only.</summary>
internal sealed class SpotifyRuntimeWindow : Window
{
    private const string Host = "spotless-runtime-check.invalid";
    private const string Attribution = "spotless-attribution.invalid";
    private const string Origin = "https://" + Host;
    private const string EmePage = Origin + "/eme.html";
    private const string SdkPage = Origin + "/sdk.html";
    private readonly WebView2 view = new();
    private readonly TextBlock summary = new() { Text = "Starting Windows WebView2…", TextWrapping = TextWrapping.Wrap };
    private readonly CancellationTokenSource open = new();
    private string expected = EmePage, version = "unknown";
    private bool started;
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
    // Runner-only, account-free exercise of the identical WinUI WebView2 and local page.
    // Never accepted by a build containing any Spotify configuration or SDK.
    private static bool CapabilityRunner =>
        Environment.GetEnvironmentVariable("GITHUB_ACTIONS") == "true" &&
        Environment.GetEnvironmentVariable("GITHUB_REPOSITORY") == "SuvenSeo/spotless" &&
        Environment.GetEnvironmentVariable("GITHUB_REF") == "refs/heads/work/spotless-sdk-capability-probe" &&
        Environment.GetCommandLineArgs().Contains("--probe-qa", StringComparer.Ordinal);
    private const string LoadOnlyPage=Origin + "/qa-sdk-load.html";
    private const string PublishedScript="https://sdk.scdn.co/spotify-player.js";
    private static bool LoadOnly => CapabilityRunner &&
        Environment.GetCommandLineArgs().Contains("--sdk-loader-only",StringComparer.Ordinal);
    private int scriptStatus, blocked;
    private void ReportScript(JsonElement o)
    {
        if (!LoadOnly) return;
        var root=Environment.GetEnvironmentVariable("RUNNER_TEMP");
        if (string.IsNullOrEmpty(root) || !Path.IsPathFullyQualified(root)) return;
        var mode=TemporaryStandardProfile ? "temporary" : "private";
        var status=Text(o,"status") switch {
            "ready" => "ready", "partial" => "partial", "script-error" => "script-error",
            "timeout" => "timeout", "policy-blocked" => "policy-blocked", _ => "invalid"
        };
        var result = new {
            backend="WinUI WebView2", runtime=version, profile=mode, status, scriptStatus, blocked,
            secure=Flag(o,"secure"), loaded=Flag(o,"loaded"), callback=Flag(o,"callback"),
            constructorFound=Flag(o,"constructorFound"), methods=Flag(o,"methods"),
            playerConstructed=false, connectCalled=false, spotifyLogin=false, mediaLicense=false, playbackTest=false
        };
        File.WriteAllText(Path.Combine(root,"spotless-load-"+mode+".json"), JsonSerializer.Serialize(result));
        DispatcherQueue.TryEnqueue(() => Close());
    }

    private static bool TemporaryStandardProfile => CapabilityRunner &&
        Environment.GetCommandLineArgs().Contains("--probe-standard-profile", StringComparer.Ordinal);
    private void ReportCapability(JsonElement o, bool secure)
    {
        if (!CapabilityRunner) return;
        var root=Environment.GetEnvironmentVariable("RUNNER_TEMP");
        if (string.IsNullOrEmpty(root) || !Path.IsPathFullyQualified(root)) return;
        var mode=TemporaryStandardProfile ? "temporary" : "private";
        static string Verdict(string? outcome) => outcome is "accepted" or "unavailable" or
            "timeout" or "insecure" or "not-supported" or "denied" or "error" ? outcome : "invalid";
        var result = new {
            backend="WinUI WebView2", runtime=version, profile=mode, secure,
            eme=Flag(o,"eme"), aac=Flag(o,"aac"), clearKey=Verdict(Text(o,"clearKey")),
            widevine=Verdict(Text(o,"widevineStatus")), playReady=Verdict(Text(o,"playreadyStatus")),
            spotifyLogin=false, mediaLicense=false, playbackTest=false
        };
        File.WriteAllText(Path.Combine(root,"spotless-eme-"+mode+".json"), JsonSerializer.Serialize(result));
        DispatcherQueue.TryEnqueue(() => Close());
    }
#endif
#if SPOTLESS_SPOTIFY_SDK_TRIAL
    private readonly Button trialButton = new() { Content = "Start private Spotify SDK test", IsEnabled = false, Margin = new Thickness(0, 8, 0, 0) };
    private readonly SpotifySdkTrialEvidence evidence = new();
    private SpotifySdkTrialTransport? session;
    private SpotifySdkTrialTransport.TrackDisplay? prepared;
    private CancellationTokenSource? playing;
    private bool requestingToken, preparing;
#endif

    internal SpotifyRuntimeWindow()
    {
        Title = "Spotless Windows · protected media diagnostics";
        AppWindow.Resize(new SizeInt32(820, 680));
        var parent = new Grid();
        parent.RowDefinitions.Add(new RowDefinition { Height = GridLength.Auto });
        parent.RowDefinitions.Add(new RowDefinition { Height = new GridLength(1, GridUnitType.Star) });
        var top = new StackPanel { Margin = new Thickness(20, 12, 20, 12) };
        top.Children.Add(summary);
#if SPOTLESS_SPOTIFY_SDK_TRIAL
        trialButton.Click += OnTrial;
        top.Children.Add(trialButton);
#endif
        parent.Children.Add(top);
        Grid.SetRow(view, 1);
        parent.Children.Add(view);
        Content = parent;
        parent.Loaded += (_, _) => Start();
        Closed += (_, _) =>
        {
            open.Cancel();
#if SPOTLESS_SPOTIFY_SDK_TRIAL
            playing?.Cancel();
            session?.Dispose();
#endif
            view.Close();
        };
    }

    private async void Start()
    {
        try
        {
            if (started || open.IsCancellationRequested) return;
            started = true;
            string dataFolder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                "Spotless", "ProtectedMediaDiagnostics");
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
            if (CapabilityRunner)
                dataFolder=Path.Combine(Path.GetTempPath(),"spotless-eme-"+Guid.NewGuid().ToString("N"));
#endif
            var env = await CoreWebView2Environment.CreateWithOptionsAsync("", dataFolder, new CoreWebView2EnvironmentOptions());
            if (open.IsCancellationRequested) return;
            var controller = env.CreateCoreWebView2ControllerOptions();
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
            controller.IsInPrivateModeEnabled = !TemporaryStandardProfile;
#else
            controller.IsInPrivateModeEnabled = true;
#endif
            await view.EnsureCoreWebView2Async(env, controller);
            if (open.IsCancellationRequested || view.CoreWebView2 is not { } core) return;
            version = env.BrowserVersionString;
            core.Settings.AreDefaultContextMenusEnabled = false;
            core.Settings.AreDevToolsEnabled = false;
            core.Settings.AreHostObjectsAllowed = false;
            core.Settings.IsWebMessageEnabled = true;
            core.SetVirtualHostNameToFolderMapping(Host,
                Path.Combine(AppContext.BaseDirectory, "Assets", "SpotifyProbe"), CoreWebView2HostResourceAccessKind.DenyCors);
#if SPOTLESS_SPOTIFY_SDK_TRIAL
            if (SpotifyPrivateBootstrap.SdkTrialEnabled && File.Exists(SpotifyPrivateBootstrap.ApprovedAttributionFile))
                core.SetVirtualHostNameToFolderMapping(Attribution,
                    SpotifyPrivateBootstrap.AttributionDirectory, CoreWebView2HostResourceAccessKind.DenyCors);
#endif
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
            if (LoadOnly)
            {
                expected=LoadOnlyPage;
                core.PermissionRequested += (_, args) => args.State=CoreWebView2PermissionState.Deny;
                core.FrameNavigationStarting += (_, args) => args.Cancel=true;
                core.WebResourceResponseReceived += (_, args) =>
                {
                    if (args.Request.Uri==PublishedScript) scriptStatus=args.Response.StatusCode;
                };
            }
#endif
            core.NavigationStarting += (_, args) => args.Cancel = args.Uri != expected;
            core.NewWindowRequested += async (_, args) =>
            {
                args.Handled = true;
#if SPOTLESS_SPOTIFY_SDK_TRIAL
                if (args.IsUserInitiated && expected==SdkPage && prepared is { } song && args.Uri==song.Link)
                {
                    try { await global::Windows.System.Launcher.LaunchUriAsync(new Uri(song.Link)); }
                    catch (System.Runtime.InteropServices.COMException) { Set("Couldn't open this track outside the test."); }
                }
#else
                await Task.CompletedTask;
#endif
            };
            core.DownloadStarting += (_, args) => args.Cancel = true;
            core.AddWebResourceRequestedFilter("*",CoreWebView2WebResourceContext.All,CoreWebView2WebResourceRequestSourceKinds.All);
            core.WebResourceRequested += (_, args) =>
            {
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
                if (LoadOnly)
                {
                    if (args.Request.Uri==LoadOnlyPage ||
                        (args.ResourceContext==CoreWebView2WebResourceContext.Script &&
                            (args.Request.Uri==PublishedScript || args.Request.Uri==Origin+"/qa-sdk-load.js"))) return;
                    blocked++;
                }
                else
#endif
                if (PermittedResource(args.Request.Uri)) return;
                // Cancel navigation/fetches to non-Spotify origins. Do not intercept, alter or
                // respond to any genuine Spotify license, auth, playback, or content request.
                args.Response = env.CreateWebResourceResponse(null, 403, "Blocked unrelated origin", "");
            };
            core.NavigationCompleted += (_, args) =>
            {
                if (!args.IsSuccess) Set("The diagnostics page couldn't load in this WebView2 runtime.");
            };
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
            if(CapabilityRunner && !LoadOnly) core.NavigationCompleted += async (_, args) =>
            {
                if (!args.IsSuccess || core.Source!=EmePage || open.IsCancellationRequested) return;
                await core.ExecuteScriptAsync("document.getElementById('run').click()");
            };
#endif
            core.WebMessageReceived += OnMessage;
            core.Navigate(expected);
            Set("Protected media capability only. No Spotify login or audio is performed.");
#if SPOTLESS_SPOTIFY_SDK_TRIAL
            trialButton.IsEnabled = SpotifyPrivateBootstrap.SdkTrialEnabled &&
                File.Exists(SpotifyPrivateBootstrap.ApprovedAttributionFile);
#endif
        }
        catch(Exception e) when (e is System.Runtime.InteropServices.COMException or InvalidOperationException
                                   or ArgumentException or IOException or UnauthorizedAccessException)
        { Set("WebView2 could not start on this computer. Normal app playback is unchanged."); }
    }

    private bool PermittedResource(string url)
    {
        if (!Uri.TryCreate(url, UriKind.Absolute, out Uri? uri) || uri.UserInfo.Length != 0 ||
            uri.Scheme != Uri.UriSchemeHttps || !uri.IsDefaultPort) return false;
        if (uri.Host == Host) return uri.AbsolutePath switch
        {
            "/probe.css" => true,
            "/eme.html" or "/eme.js" => expected == EmePage,
            "/sdk.html" or "/sdk.js" => expected == SdkPage,
            _ => false
        };
#if SPOTLESS_SPOTIFY_SDK_TRIAL
        if (expected == SdkPage && session != null)
        {
            var domain = uri.IdnHost;
            if (domain==Attribution) return uri.AbsolutePath=="/ApprovedAttribution.png";
            return domain.EndsWith(".spotify.com", StringComparison.Ordinal) ||
                domain.EndsWith(".scdn.co", StringComparison.Ordinal) ||
                domain.EndsWith(".spotifycdn.com", StringComparison.Ordinal);
        }
#endif
        return false;
    }

    private async void OnMessage(CoreWebView2 sender, CoreWebView2WebMessageReceivedEventArgs args)
    {
        if (open.IsCancellationRequested || args.Source != expected) return;
        // Renderer supplies only bounded, validated state. Never log network errors, user data,
        // OAuth tokens, playback URLs, or WebMessage input originating from elsewhere.
        try
        {
            string json = args.WebMessageAsJson;
            if (json.Length > 2048) return;
            using var parsed = JsonDocument.Parse(json, new JsonDocumentOptions { MaxDepth = 6 });
            var o = parsed.RootElement;
            if (o.ValueKind != JsonValueKind.Object) return;
            string? kind = Text(o, "kind");
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
            if (LoadOnly && expected==LoadOnlyPage && kind=="sdk-load")
            {
                ReportScript(o);
                return;
            }
#endif
            if (expected == EmePage && kind == "eme-result" &&
                Flag(o, "secure") is { } secure && Flag(o, "widevine") is { } widevine && Flag(o, "playready") is { } playready)
            {
                Set("Secure origin: " + Yes(secure) + " · Widevine AAC: " + Yes(widevine) +
                    " · PlayReady AAC: " + Yes(playready) + ". See the capability details below. No playback tested.");
#if !SPOTLESS_SPOTIFY_SDK_TRIAL && !SPOTLESS_SPOTIFY_TICKET_BUILD && !SPOTLESS_PERSONAL_SPOTIFY
                ReportCapability(o, secure);
#endif
                return;
            }
#if SPOTLESS_SPOTIFY_SDK_TRIAL
            if (expected == SdkPage && session is { } engine)
                await OnTrialMessage(engine, kind, o);
#else
            await Task.CompletedTask;
#endif
        }
        catch (JsonException) { }
        catch (OperationCanceledException) { }
#if SPOTLESS_SPOTIFY_SDK_TRIAL
        catch (SpotifyTrialException e) { Set(Describe(e.Problem)); Post("trial-incomplete"); }
        catch (System.Runtime.InteropServices.COMException) { Set("Embedded player connection was interrupted."); }
#endif
    }

    private static string Yes(bool flag) => flag ? "yes" : "no";
    private void Set(string line) { if (!open.IsCancellationRequested) summary.Text = "WebView2 " + version + "  |  " + line; }
    private static string? Text(JsonElement node, string name) =>
        node.TryGetProperty(name,out var v)&&v.ValueKind==JsonValueKind.String ? v.GetString() : null;
    private static bool? Flag(JsonElement node,string name) =>
        node.TryGetProperty(name,out var v)&&v.ValueKind is JsonValueKind.True or JsonValueKind.False ? v.GetBoolean() : null;

#if SPOTLESS_SPOTIFY_SDK_TRIAL
    private async void OnTrial(object sender, RoutedEventArgs args)
    {
        if (session != null || view.CoreWebView2 == null || !SpotifyPrivateBootstrap.SdkTrialEnabled ||
            SpotifyPrivateBootstrap.ReadPrivateRegistration() is not { } approved) return;
        trialButton.IsEnabled=false;
        var engine=new SpotifySdkTrialTransport(approved);
        session=engine;
        Set("Finish Spotify sign-in and approve the playback test in your system browser.");
        try
        {
            await engine.ConnectAsync(open.Token);
            if (open.IsCancellationRequested || session != engine) return;
            expected=SdkPage;
            view.CoreWebView2.Navigate(SdkPage);
            Set("You approved the SDK test. Click Enable embedded audio in the test panel.");
        }
        catch (OperationCanceledException) { RetrySetup(engine,"Sign-in canceled or expired. Start the test again when ready."); }
        catch (SpotifyTrialException e) { RetrySetup(engine,Describe(e.Problem)); }
        catch (System.ComponentModel.Win32Exception) { RetrySetup(engine,"Could not open the Spotify sign-in page."); }
    }

    private void RetrySetup(SpotifySdkTrialTransport engine,string message)
    {
        if (session!=engine) return;
        session=null;
        engine.Dispose();
        if (open.IsCancellationRequested) return;
        trialButton.IsEnabled=true;
        Set(message);
    }

    private async Task OnTrialMessage(SpotifySdkTrialTransport engine,string? kind,JsonElement o)
    {
        switch(kind)
        {
            case "token-request":
                if (requestingToken) return;
                requestingToken=true;
                try
                {
                    string access=await engine.AccessForSdkAsync(open.Token);
                    if (session==engine) Post("token",access);
                }
                finally { requestingToken=false; }
                break;
            case "ready":
                string? previous=evidence.Device;
                if(evidence.Ready(Text(o,"device")))
                {
                    if(previous!=evidence.Device)prepared=null;
                    Set("The embedded SDK device is ready. It has not played audio yet.");
                }
                break;
            case "prepare-track":
                if(preparing||playing!=null||evidence.Device is not { } selected||Text(o,"device")!=selected||
                    Text(o,"uri") is not { } requested||!SpotifySdkTrialEvidence.ValidTrack(requested))return;
                preparing=true;
                try
                {
                    var song=await engine.ReadTrackForDisplayAsync(requested,open.Token);
                    if(session==engine&&evidence.Device==selected&&expected==SdkPage)
                    {
                        prepared=song;
                        if(view.CoreWebView2 is {Source:SdkPage} web)
                            web.PostWebMessageAsJson(JsonSerializer.Serialize(new {kind="track-display",song}));
                    }
                }
                finally { preparing=false; }
                break;
            case "sdk-state":
                if (Flag(o,"paused") is { } paused && Int(o,"position",out int pos)&&Int(o,"duration",out int duration))
                    evidence.ObserveSdk(Text(o,"device"),Text(o,"uri"),paused,pos,duration);
                break;
            case "play-explicit":
                if(playing!=null || Text(o,"device")!=evidence.Device || Text(o,"uri") is not { } uri ||
                    prepared?.Uri!=uri || !evidence.Begin(uri))
                    return;
                using (var work=CancellationTokenSource.CreateLinkedTokenSource(open.Token))
                {
                    work.CancelAfter(TimeSpan.FromSeconds(22));
                    playing=work;
                    bool readyToListen=false;
                    try
                    {
                        await engine.PlayOnlyHereAsync(evidence.Device!,uri,work.Token);
                        work.Token.ThrowIfCancellationRequested();
                        Post("command-accepted");
                        for (int n=0;n<5;n++)
                        {
                            await Task.Delay(1700,work.Token);
                            if (session!=engine||evidence.Track!=uri) return;
                            var sample=await engine.ObserveAsync(work.Token);
                            evidence.ObserveWebApi(sample.Device,sample.Track,sample.IsPlaying);
                            if(evidence.DeviceAndTrackConfirmed&&evidence.ProgressObserved)
                            {
                                readyToListen=true;
                                Set("Device, exact track and advancing position match. Confirm only if you hear it.");
                                Post("confirm-audio");
                                break;
                            }
                        }
                    }
                    catch (OperationCanceledException) when (!open.IsCancellationRequested) { }
                    finally
                    {
                        if(playing==work)playing=null;
                        if(!readyToListen)Post("trial-incomplete");
                    }
                }
                break;
            case "heard-it":
                if(!evidence.ProgressObserved||evidence.Track is not { } claimed) return;
                var current=await engine.ObserveAsync(open.Token);
                if(session!=engine||evidence.Track!=claimed)return;
                evidence.ObserveWebApi(current.Device,current.Track,current.IsPlaying);
                if(evidence.HeardIt())
                {
                    Set("Integrated Spotify output verified for this track on this PC. Format and other tracks still unverified.");
                    Post("heard-confirmed");
                }
                else Post("trial-incomplete");
                break;
            case "not_ready": case "initialization_error": case "authentication_error":
            case "account_error": case "playback_error": case "autoplay_failed": case "sdk_not_loaded":
                playing?.Cancel();
                evidence.Clear();
                prepared=null;
                Set(kind switch
                {
                    "initialization_error" => "Spotify couldn't initialize protected playback in this WebView2 runtime.",
                    "authentication_error" => "Spotify couldn't use this playback authorization.",
                    "account_error" => "This account couldn't use Premium Web Playback SDK access.",
                    "autoplay_failed" => "Browser playback needs a fresh in-panel click.",
                    "sdk_not_loaded" => "The official SDK wasn't loaded; in-app playback is unverified.",
                    _ => "The embedded Spotify playback device stopped or could not play."
                });
                break;
        }
    }

    private void Post(string kind,string? access=null)
    {
        if (open.IsCancellationRequested||expected!=SdkPage||view.CoreWebView2 is not { Source:SdkPage } core) return;
        core.PostWebMessageAsJson(access==null ? JsonSerializer.Serialize(new {kind}) : JsonSerializer.Serialize(new {kind,access}));
    }
    private static bool Int(JsonElement node,string field,out int value)
    {
        value=0;
        return node.TryGetProperty(field,out var v)&&v.ValueKind==JsonValueKind.Number&&v.TryGetInt32(out value);
    }
    private static string Describe(SpotifyTrialProblem problem) => problem switch
    {
        SpotifyTrialProblem.Denied => "Spotify access wasn't approved.",
        SpotifyTrialProblem.ApiAccessDenied => "This registration or account doesn't grant the SDK playback test.",
        SpotifyTrialProblem.IdentityChanged => "The Spotify account changed. Sign in again.",
        SpotifyTrialProblem.InvalidGrant => "Spotify rejected or expired this playback grant.",
        SpotifyTrialProblem.RateLimited => "Spotify asked the test to pause. Try later.",
        SpotifyTrialProblem.DeviceMissing or SpotifyTrialProblem.DeviceRestricted => "The test's embedded Connect device is unavailable.",
        SpotifyTrialProblem.Network => "The test couldn't reach Spotify through the official API.",
        _ => "The playback test did not complete."
    };
#endif
}
#endif
