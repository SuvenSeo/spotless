# Windows audio boundaries

The desktop app sends locally available files to Windows MediaPlayer. File picker filters are import hints, not codec validation. Windows must actually open the source before Spotless displays track format details, and report `Playing` before the app reports playback. Audio output follows the Windows default endpoint and mixer. A source's FLAC tag, bit depth or sample rate says nothing about the quality of the original recording, conversion by the Windows mixer, Bluetooth compression or bit-perfect output.

Each load owns a separate player, source, cancellation token, opening deadline and system transport session. The UI dispatcher serializes changes. A paused or superseded request cannot restart when file I/O finishes. The last scrub within a 40 ms window wins; replacing a track drops its pending scrub. An actual end-of-track event advances the queue only once, while failure returns an error. Media keys use the same queue and seek methods as the window. Missing system controls or artwork do not disable playback.

## How to read audio QA results

The portable checks exercise transport intent and the reference waveform parser, not the Windows decoder. The isolated Windows smoke path uses the four-second, 440 Hz generated FLAC/WAV pair from `tests/make_tones.py`:

- `decode: passed` means both local sources opened and Windows transcoded the generated FLAC to stereo PCM. The test checks duration, frequency, amplitude and channel agreement; `exactDecodedPcm` separately reports whether the decoded bytes equal the reference. Only this fixture uses transcoding; normal playback does not.
- `transport: passed` also requires a Windows render endpoint, muted progress through FLAC and WAV, pause, seeks, replay, replacement and single completion. `no-audio-device` explicitly skips these endpoint-dependent steps. Both paths exercise cancellation, invalid/missing file rejection and disposal, even without a speaker.
- `systemControls` reports whether the test player attached controls on that session. It does not verify key delivery from a physical keyboard. No automated check is a listening test, an exhaustive codec compatibility test, or a guarantee of uninterrupted output through a device change.
