using System.Numerics;
using Microsoft.UI.Xaml;
using Spotless.Core;

namespace Spotless.Windows;

public sealed partial class MainWindow
{
    // Runs only inside the normal isolated Windows smoke profile. The setting
    // override is in-process; it never changes Windows accessibility preferences.
    private async Task<object> CheckMotionUiAsync(Track first)
    {
        var frozenQueue=_queue.Items.ToArray();
        var media=_audio.Path;
        var intent=_audio.WantsPlay;
        var reuses=0;
        Navigate("home",remember:false);
        Rebuild();
        var dock=_dock;
        var play=_playButton;
        var scrub=_scrub;
        var wave=_waveBars;
        RequireUi(dock is not null && play is not null && scrub is not null,"Local transport missing for motion checks.");
        RequireUi(dock!.Parent==Shell,"Local transport must be independent of the scene.");
        _motion.SetSmokeEffects(true);
        try
        {
            Navigate("library",remember:false);
            var previous=_motionFrame!;
            RequireUi(_motion.HasOwner && previous.IsHitTestVisible,"Navigation did not start an interactive compositor transition.");
            await Task.Delay(45);
            var visits=new[] { ("album",(string?)first.Id),("home",(string?)null),("settings",(string?)null),("library",(string?)null) };
            for(int pass=0;pass<16;pass++)
            {
                foreach(var (screen,key) in visits)
                {
                    Navigate(screen,key,remember:false,backwards:pass%2==0);
                    RequireUi(_screen==screen && ReferenceEquals(_dock,dock) && ReferenceEquals(_playButton,play) &&
                        ReferenceEquals(_scrub,scrub) && ReferenceEquals(_waveBars,wave),"Browse navigation recreated the local transport.");
                    RequireUi(!ReferenceEquals(previous,_motionFrame) && previous.Translation==Vector3.Zero && previous.Opacity==1,
                        "An interrupted transition left a detached frame displaced or faded.");
                    RequireUi(Shell.Children.Count==3 && _motion.HasOwner,"More than one route is mounted or the latest route was lost.");
                    previous=_motionFrame!;
                    reuses++;
                }
                await Task.Yield();
            }

            _motion.SetSmokeEffects(false);
            RequireUi(!Ui.Motion && !_motion.HasOwner && previous.Translation==Vector3.Zero && previous.Opacity==1,
                "Disabling effects during a transition did not reach its normal pose.");
            Navigate("home",remember:false);
            RequireUi(!_motion.HasOwner && ReferenceEquals(_dock,dock),"Reduced-motion navigation was not immediate or lost the dock.");

            _motion.SetSmokeEffects(true);
            Navigate("player",remember:false);
            var stageDock=_dock;
            RequireUi(stageDock is not null && !ReferenceEquals(stageDock,dock) && dock.Parent is null,
                "Stage did not switch to the single independent immersive transport.");
            var stagePlay=_playButton;
            var stageScrub=_scrub;
            Navigate("queue",remember:false);
            RequireUi(ReferenceEquals(stageDock,_dock) && ReferenceEquals(stagePlay,_playButton) &&
                ReferenceEquals(stageScrub,_scrub),"Queue replaced the stage transport.");
            Navigate("lyrics",remember:false);
            RequireUi(ReferenceEquals(stageDock,_dock) && ReferenceEquals(stagePlay,_playButton) &&
                ReferenceEquals(stageScrub,_scrub),"Lyrics replaced the stage transport.");
            Navigate("player",remember:false,backwards:true);
            RequireUi(_motion.HasOwner,"Back from Lyrics did not animate.");
            Rebuild();
            RequireUi(!_motion.HasOwner && ReferenceEquals(stageDock,_dock),"Data/layout rebuild did not settle motion cleanly.");

            Navigate("spotify",remember:false);
            RequireUi(_dock is null && _playButton is null && _scrub is null && stageDock!.Parent is null,
                "A local transport was left in Spotify metadata.");
            Navigate("mini",remember:false);
            RequireUi(!_motion.HasOwner && _dock is null && _playButton is not null,
                "Compact mode must own its sole play control without a route translation.");
            Navigate("home",remember:false);
            RequireUi(!_motion.HasOwner && ReferenceEquals(_dock?.Parent,Shell),"Leaving compact mode did not restore the browse surface.");
            RequireUi(Current?.Id==first.Id && _queue.Items.SequenceEqual(frozenQueue) &&
                _audio.Path==media && _audio.WantsPlay==intent,"Navigation changed playback intent or queue.");
        }
        finally
        {
            _motion.SetSmokeEffects(null);
            Navigate("home",remember:false);
        }
        return new { browseTransportReuses=reuses, reducedMotion="passed", surfaces="passed", queuedAudio="unchanged" };
    }
}
