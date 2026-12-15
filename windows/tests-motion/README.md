# Spotless Windows route motion proof

Isolated against the Spotify companion source at `4253e91aa22f793004a86ae4414179c08b64bcb0`. This patch does not modify sign-in, welcome composition, artwork, app/installer assets, format claims, Spotify connection or audio pipeline. Do not use it as a sign-in release dependency.

- Route movement is a 128–192 ms, at most 10-DIP compositor translation/fade of current scene content. Forward and Back have distinct arrival directions; search uses a shallow opacity-only cue. No full-window, same-route media-change, resize, welcome or compact transition is added.
- The instance of the dock, play button, seek slider and waveform stays mounted across compatible browse routes (Home, Library, Album, Playlist, Artist, Search, Settings) and separately across Player, Lyrics and Queue. It is rebuilt when the layout class or appearance family changes. Compact has its own control, and the Spotify metadata surface has no local dock. Existing chrome and live glass remain enabled.
- A single route owns compositor animations. Losing that route, rebuilding, disabling effects or closing stops only its owned properties and restores the neutral pose. Reduced-motion follows Windows Animation effects live; reactivation also re-reads the policy. Missing/unreadable system configuration disables motion, and a compositor failure degrades to the static state. This does not redesign or interrupt the separate Welcome artwork animation.
- The playhead updates only the waveform bars whose state changed; the visible geometry and palette are otherwise preserved. No frame-rate, smoothness, native playback or physical-device measurement is inferred from this.

From `windows/` with .NET 8:
```sh
dotnet run --project tests-motion/Spotless.MotionChecks.csproj -c Release
```

The host checks exercise the exact production routing/ownership/waveform rules: system-policy combinations, responsive geometry, route pairings, pre/post threshold boundaries, rapid reversals, failed composition setup and repeated teardown. They do not simulate installed WinUI.

The existing installed Windows smoke harness additionally drives 64 real browse route interruptions, Player/Queue/Lyrics reuse, immediate neutralization when its own test policy changes, compact/Spotify transport isolation and queue invariance. Its override only affects the isolated CI process; ordinary screenshot captures retain their nonanimated policy. A re-run on a Windows runner is still required. The override validates behavior on the UI thread, not Windows actually delivering the OS preference event.

Before a motion release, run native x64 install smoke, then on real Windows with live glass compare 100%, 150% and 200% DPI, resize across all four breakpoints, retain transport during quick Back/Forward and Player→Queue→Lyrics, switch Windows Accessibility → Visual effects → Animation effects while Spotless stays open, and test rapid track change, seeking, reduced-motion and Narrator. Use Windows Performance Recorder/Analyzer over a full UI+GPU trace for dropped frames and frame pacing; a reference compile or PNG is not performance evidence. Open/close of the resized compact window and artwork-linked library→stage transition are intentionally not advertised as shared-element motion.

Technical APIs: [Windows Animation effects event](https://learn.microsoft.com/en-us/uwp/api/windows.ui.viewmanagement.uisettings.animationsenabledchanged), [WinUI composition properties](https://learn.microsoft.com/en-us/windows/apps/design/motion/xaml-property-animations), [WinUI independent animations guidance](https://learn.microsoft.com/en-us/windows/apps/develop/performance/optimize-animations-and-media).


## Installed proof variant

`.github/workflows/spotless-windows-motion-proof.yml` triggers only for `work/spotless-windows-motion-proof`. It rejects any source outside the exact motion allowlist based on the Welcome/direct-connect and typography commit above. The runner installs and reinstalls into its ephemeral test folder using original generated demo media and synthetic account fixtures, keeps only a JSON receipt and seven app-scene renders with SHA-256s, and cannot create a tag or release. It never publishes a binary or retains registration, real Spotify account data, raw logs or commercial covers. Call the Windows run complete only after its exact commit passes; this source alone is not evidence of a run.
