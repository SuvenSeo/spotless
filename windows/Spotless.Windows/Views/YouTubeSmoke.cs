#if SPOTLESS_MUSIC_SOURCES && SPOTLESS_MUSIC_SOURCES_SMOKE
using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Automation.Provider;
using Microsoft.UI.Xaml.Controls;
using Spotless.Windows.YouTube;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Opens a public IFrame API sample through the same source, consent and
    // load controls as the user. Never starts a video, signs in, or fakes views.
    private async Task<object> ProbeYouTubeAsync()
    {
        var fields = new Dictionary<string,object?>
        {
            ["playerWindowOpened"] = false, ["consentGate"] = false,
            ["rejectedInvalidLink"] = false, ["webViewCreated"] = false,
            ["apiLoaded"] = false, ["ready"] = false, ["timeout"] = false,
            ["providerError"] = null, ["playbackVerified"] = false
        };
        string stage = "open";
        static void Click(Button? button)
        {
            if (button is not { IsEnabled:true } ||
                FrameworkElementAutomationPeer.CreatePeerForElement(button)?.GetPattern(PatternInterface.Invoke)
                    is not IInvokeProvider invoke) throw new InvalidOperationException("Control unavailable.");
            invoke.Invoke();
        }
        try
        {
            if (!_smoke) throw new InvalidOperationException("Not a smoke run.");
            Navigate("sources");
            await Task.Delay(150);
            Click(FindUi(Shell, "SpotlessSourceYouTube") as Button);
            await Task.Delay(350);
            if (_youTubeWindow?.Content is not FrameworkElement root) throw new InvalidOperationException("Window missing.");
            fields["playerWindowOpened"] = true;
            stage = "consent";
            var link = (TextBox)FindUi(root,"SpotlessYouTubeLink")!;
            var consent = (CheckBox)FindUi(root,"SpotlessYouTubeConsent")!;
            var load = (Button)FindUi(root,"SpotlessYouTubeLoad")!;
            var status = (TextBlock)FindUi(root, "SpotlessYouTubeStatus")!;
            fields["consentGate"] = !load.IsEnabled && consent.IsChecked != true &&
                FindUi(root,"SpotlessYouTubeVideo") == null;
            consent.IsChecked = true;
            link.Text = "https://example.invalid/watch?v=M7lc1UVf-VE";
            Click(load);
            await Task.Delay(120);
            fields["rejectedInvalidLink"] = status.Text.StartsWith("Paste an HTTPS",StringComparison.Ordinal) &&
                FindUi(root,"SpotlessYouTubeVideo") == null;
            stage = "load";
            link.Text = "https://www.youtube.com/watch?v=M7lc1UVf-VE";
            Click(load);
            string? last = null;
            var until = DateTime.UtcNow.AddSeconds(26);
            var clock = System.Diagnostics.Stopwatch.StartNew();
            while (DateTime.UtcNow < until)
            {
                await Task.Delay(200);
                if (FindUi(root, "SpotlessYouTubeVideo") is WebView2 { CoreWebView2: { } core } web)
                {
                    fields["webViewCreated"] = true;
                    fields["viewportWidth"] = web.ActualWidth;
                    fields["viewportHeight"] = web.ActualHeight;
                    if (core.Source.StartsWith(YouTubeLink.LocalPage + "#", StringComparison.Ordinal) &&
                        fields["apiLoaded"] is false)
                    {
                        // Only query our document, never the third-party frame.
                        try
                        {
                            fields["apiLoaded"] = await web.ExecuteScriptAsync(
                                "!!(window.YT && window.YT.Player && document.querySelector('iframe'))") == "true";
                        }
                        catch (System.Runtime.InteropServices.COMException) { }
                    }
                }
                last = status.Text;
                if (last == YouTubeLink.Status("ready"))
                {
                    fields["ready"] = true;
                    break;
                }
                string? reason = new[] { "error:2","error:5","error:100","error:101","error:150","error:153",
                    "error","hidden","small","timeout" }.FirstOrDefault(code => YouTubeLink.Status(code) == last);
                if (reason != null)
                {
                    fields["providerError"] = reason;
                    fields["timeout"] = reason == "timeout";
                    break;
                }
                if (last.StartsWith("Couldn’t",StringComparison.Ordinal) || last.StartsWith("The ",StringComparison.Ordinal))
                {
                    fields["runtimeError"] = last;
                    break;
                }
            }
            fields["loadMs"] = clock.ElapsedMilliseconds;
            if (DateTime.UtcNow >= until) fields["timeout"] = true;
            stage = "teardown";
            if (FindUi(root, "SpotlessYouTubeStop") is Button { IsEnabled:true } stop)
            {
                Click(stop);
                await Task.Delay(130);
            }
            fields["tornDown"] = FindUi(root, "SpotlessYouTubeVideo") is null;
        }
        catch (Exception ex)
        {
            fields["failureStage"] = stage;
            fields["failureType"] = ex.GetType().Name;
        }
        finally { StopYouTube(); }
        return fields;
    }
}
#endif
