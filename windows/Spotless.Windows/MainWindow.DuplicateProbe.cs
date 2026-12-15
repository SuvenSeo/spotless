using Microsoft.UI.Xaml;
using Microsoft.UI.Xaml.Automation;
using Microsoft.UI.Xaml.Automation.Peers;
using Microsoft.UI.Xaml.Automation.Provider;
using Microsoft.UI.Xaml.Controls;
using Spotless.Core;
using System.Text.Json;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Deliberately opt-in, non-release diagnostic. Record the occurrence outcome
    // without truncating the unrelated installer or decoder checks after it.
    private async Task ProbeDuplicateRemovalAsync(string evidence)
    {
        RequireUi(_smoke && Environment.GetEnvironmentVariable("RUNNER_ENVIRONMENT") == "github-hosted",
            "Synthetic playlist only on disposable runner.");
        var originalQueue = _queue.Items.ToArray();
        var originalPlaylists = _state.Playlists.ToArray();
        var demo = _tracks.DistinctBy(x => x.Id).Take(3).ToArray();
        RequireUi(demo.Length == 3, "Need at least three unique demo tracks.");
        var fixture = new Playlist {
            Id = Guid.NewGuid(), Name = "Same track twice · Test only",
            TrackIds = new[] { 0, 1, 0, 2 }.Select(i => demo[i].Id).ToList()
        };
        var expected = demo.Select(x => x.Id).ToArray();
        var labels = new Dictionary<string,string> {
            [demo[0].Id] = "A", [demo[1].Id] = "B", [demo[2].Id] = "C"
        };
        string Order() => string.Join(",", fixture.TrackIds.Select(id=>labels.GetValueOrDefault(id,"?")));
        Button[] Options() => SpotifyElements(_motionFrame).OfType<Button>()
            .Where(b=>AutomationProperties.GetName(b)=="Track options" && b.IsLoaded && b.IsEnabled).ToArray();
        string[] Rows() => SpotifyElements(_motionFrame).OfType<Button>()
            .Select(AutomationProperties.GetName).Where(n=>n?.StartsWith("Play ", StringComparison.Ordinal)==true).ToArray();
        var before = Order();
        var openedBy = "none";
        string? failure = null;
        bool invoked = false, confirmed = false;
        bool renderedMatchesModel = false;
        var outcome = "inconclusive";
        var actual = "";
        var shots = new Dictionary<string,string>();
        var audit = Path.Combine(evidence,"qa-phases.log");
        try
        {
            _state.Playlists.Add(fixture);
            Navigate("playlist",fixture.Id.ToString("D"),remember:false);
            await WaitSpotifyUiAsync(()=>Options().Length==4 &&
                Rows().SequenceEqual(fixture.TrackIds.Select(id=>"Play "+_trackIndex[id].Title)),
                "Expected visible A,B,A,C playlist including repeated occurrence.");
            var target = Options()[2];
            var flyout = target.Flyout as MenuFlyout ?? throw new InvalidOperationException("No row menu.");
            target.StartBringIntoView();
            await Task.Delay(250);
            target.Focus(FocusState.Keyboard);
            shots["before"] = await CaptureAsync("duplicate-before",evidence);
            var peer = FrameworkElementAutomationPeer.CreatePeerForElement(target);
            if(peer?.GetPattern(PatternInterface.ExpandCollapse) is IExpandCollapseProvider expand)
            {
                openedBy="ExpandCollapse"; expand.Expand();
            }
            else if(peer?.GetPattern(PatternInterface.Invoke) is IInvokeProvider open)
            {
                openedBy="Invoke"; open.Invoke();
            }
            else
            {
                openedBy="MenuFlyout.ShowAt"; flyout.ShowAt(target);
            }
            MenuFlyoutItem? FindRemove() => flyout.Items.OfType<MenuFlyoutItem>()
                .SingleOrDefault(item=>item.Text=="Remove from this playlist");
            await WaitSpotifyUiAsync(()=>FindRemove() is {IsLoaded:true,IsEnabled:true,ActualWidth:>0},
                "Remove command not loaded from third track menu.");
            var commandPeer = FrameworkElementAutomationPeer.CreatePeerForElement(FindRemove()!);
            if(commandPeer?.GetPattern(PatternInterface.Invoke) is not IInvokeProvider remove)
                throw new InvalidOperationException("Remove command does not expose Invoke.");
            remove.Invoke();
            invoked = true;
            await WaitSpotifyUiAsync(()=>fixture.TrackIds.Count==3 && Options().Length==3 && Rows().Length==3,
                "Remove did not settle to three visible rows.");
            actual = Order();
            renderedMatchesModel = Rows().SequenceEqual(fixture.TrackIds.Select(id=>"Play "+_trackIndex[id].Title));
            confirmed = renderedMatchesModel && _queue.Items.SequenceEqual(originalQueue);
            outcome = !confirmed ? "model/UI mismatch or queue changed"
                : fixture.TrackIds.SequenceEqual(expected) ? "pass"
                : actual == "B,A,C" ? "wrong occurrence removed" : "unexpected playlist order";
            shots["after"] = await CaptureAsync("duplicate-after",evidence);
        }
        catch(Exception ex)
        {
            failure = ex.GetType().Name+": "+ex.Message;
        }
        finally
        {
            _state.Playlists.Remove(fixture);
            Navigate("home",remember:false);
            SaveSoon();
            var preserved = _state.Playlists.SequenceEqual(originalPlaylists) && _queue.Items.SequenceEqual(originalQueue);
            var json = JsonSerializer.Serialize(new {
                scope="Synthetic local playlist (not Spotify); UI Automation, no OS keyboard/mouse.",
                before, occurrenceIndex=2, expected="A,B,C", actual, openedBy, invoked,
                renderedMatchesModel, confirmed, outcome, preserved, failure, shots
            });
            await File.WriteAllTextAsync(Path.Combine(evidence,"duplicate-ui.json"),json);
            File.AppendAllText(audit, "Duplicate UI: "+json+Environment.NewLine);
            RequireUi(preserved, "Local playlist probe changed unrelated playlist membership or queue.");
        }
    }
}
