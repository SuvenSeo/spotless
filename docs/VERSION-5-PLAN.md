# Myspoti 5: the plan

Written 3 December 2026, against `2.10.2` on `main` and `capy/300-3.0.0-release`. Research for the
parts below is in `~/.capy/work/v5-plan/` (quality, lyrics, themes, performance, the field), each
claim cited to a file and line or to a vendor page.

This is a client-layer version, not a pipeline one. That is not a preference — it is what the
research found, and §2 says why in plain terms.

---

## 1. Three answers before the plan

**Is 3.0.0 "2.10.1 with more features"?** Almost, and the "almost" matters. 3.0.0 is built on
2.10.2, so it carries the sign-in fix from 2.10.2 that 2.10.1 does not. And the performance work of
2.9.x and 2.10.0 is not a feature that a later version can drop — it is the floor the screens were
rebuilt on, and it is still in 3.0.0: 61 `contentType` declarations across the lists, `derivedStateOf`
in 23 UI files, the baseline profile still installed. What 3.0.0 adds is a large surface — library
index and tags, import/export, play history with scrobbling, Recap 2.0, karaoke, Show mode, Party
Screen, Android 16 Live Update, credits and Audio Path, extension trust tiers — 259 files and
~23,000 lines against 2.9.9.

**Can the sound quality go up?** Not on the Spotify path, and it is worth saying exactly why.
Spotify's own support table puts the Web Player at a fixed 128 kbit/s AAC on free and 256 kbit/s AAC
on Premium, with no selectable level: *"You can't adjust music quality on the web player."* Lossless
(24-bit/44.1 kHz FLAC, shipped September 2025) is Premium and **explicitly excluded from the Web
Player**. The app cannot go around this, because the page decrypts inside its own Widevine CDM — the
app never has the audio, which is also why the equaliser, loudness normalisation and AutoMix are
scoped to local files and extension streams. Two consequences for v5: our five-step streaming picker
is **mostly inert** and should be made honest rather than expanded, and the only real lossless route
already exists — an `audio-source` extension or a local file.

**What should v5 be, then?** The five things the field does not have and this app can ship: a
performance floor with a gate that keeps it, a real theme system with a marketplace, syllable-accurate
lyrics from sources that actually carry timing, an honest sound story with gain where gain is
possible, and reach — scrobbling, presence, stats, credits, concerts — through the page and the
extension sandbox we already own.

---

## 2. What the field says, and what it means for us

A 24-row matrix of Spotify, Tidal, Apple Music, YouTube Music, Amazon Music and Deezer against
Myspoti today, with every competitor cell traced to that vendor's own help page, found one pattern:
**we are ahead on the client layer and behind only on the audio pipeline.**

Already ahead, and therefore not v5 work: playlist folders (Apple has none), per-line song meanings,
collaborative playlists with attribution, a sandboxed third-party audio source (nobody in the field
has one), an ad-free free tier, Spotify Codes, a sort that reads every page, 69 locales, a TV layout,
word-by-word lyrics with translation.

Behind, and unreachable from here:

| Gap | Why it cannot be closed |
|---|---|
| Lossless / hi-res | Web Player is AAC 256 and lossless is excluded from it; the only other route is Spotify Connect, which is a signed licence for companies, not a GPL fork |
| Spatial audio | Needs the licensed object stream and a renderer; the page hands a client neither |
| Jam hosting | `RESTRICTED` on a free account — the page refuses it |
| AI DJ / daylist / AI Playlist | Server-side Premium products, no page operation |
| Discord Rich Presence on Android | The protocol is a local socket owned by the desktop client; Android has no such client |
| Search by lyrics | Not among the page's 21 search operations |

Those six rows are the whole of "feature parity", and every one of them would consume a version and
ship a fallback. That is the argument for this plan's shape.

---

## 3. Five pillars

### P1 — Keep it fast, and prove it (no new features of its own)

The invariants that make 2.10.x feel the way it does, written down as rules for new code:

- the page is never redrawn for a state change it does not show — list rows follow their own song
  (`contentType`, keys without positions, one composition per pressable);
- the player reads the page only while somebody is watching it (`ScreenWatch`, the 2 s read sleeping
  when the page is not on screen);
- the sweep lives in the draw phase, one clock per panel (`LyricClock`), never an `Animatable` per
  word;
- theme and font scales are cached and read once (`CachedScale` in `theme/Type.kt`).

**What is missing is a gate.** There is no `:benchmark` module, no JankStats, no `androidx.tracing`
call, and `baseline-prof.txt` marks whole classes rather than measured methods. v5 adds a harness —
macrobenchmark startup and frame metrics, JankStats into `Logbook`, Perfetto slices around the page
read and the sweep — plus one Robolectric test that keeps the 2.10.0 "a track change no longer
redraws the page" measurement honest. Without it, every feature below is unprovable.

Three optimisations still worth doing, all small: the Classic queue sheet builds a `Column` of every
upcoming track instead of lazy rows (`PlayerSheets.kt:830`); the downloads list re-sorts on every
download tick (`ImmersiveDownloadsScreen.kt:78`); the palette cache is filled after the first draw,
so a song flashes purple for a frame (`MeshGradient.kt:244`). Everything else left on the list is
micro-tinkering.

### P2 — Themes, and a marketplace that cannot run code

The carrier already exists and should be reused rather than invented: `UiStyle`
(`extensions/UiStyle.kt:24`) is a declared, app-rendered look with a consent surface
(`Action.UI_STYLE`, labelled "Change the look", `takeover = true`), a validation split (refuse on
illegal, warn on unknown), and a distribution model — zip, sha256, snapshot of what the user
accepted.

**A theme is a token document, never code.** That is the difference from Spicetify, and it is why
Spicetify needs a CSS map with 4,704 hashed selectors that breaks on every Spotify release: we do not
patch somebody else's client, we draw our own, so a theme names values the app already reads.

Three gaps to close, in order of value:

1. **Radii, glass and density as tokens.** A look can set `#0E1630` but not a corner radius or glass
   intensity. `GlassIntensity` already exists as a three-step dial, so exposing
   `styles.glass.intensity = clear | balanced | strong` and `cornerRadius` is nearly free.
2. **`onAccent` per theme.** The scheme hardcodes `onPrimary = Color.Black` (`theme/Theme.kt:23`), so a
   dark accent yields black-on-dark text. Default it from the accent's luminance.
3. **Preview before install**, in a preview scope on the store screen only — safe because a look is
   data.

**AMOLED by default is a one-line decision, and it has a catch.** It is not currently the default
(`EnergySettings.oledBlack` starts `false`; Classic is `#121212`). Making it default for the Immersive
look is fine; making it a *global* default silently overrides a look's own `background`, which
`docs/extensions/UI-LOOKS.md` promises only the AMOLED *setting* does.

**Light mode is the expensive half, and the numbers say so.** Every accent preset is a light colour
chosen for black: Spotify green `#1ED760` is **1.92:1 on white**, orange 2.06, pink 2.68, blue 2.86,
red 3.20 — all below 4.5:1, four below even 3:1. `AppMuted #B3B3B3` is **2.10:1 on white**, and
`TextSecondary = White @ 0.60` composites to near-white, i.e. ~1:1. The glass inverts (a dark slab with
white top-lighting), `headerTint` lerps toward black at nine call sites, and the system bars are
hardcoded dark. That is a per-call audit across 301 `Color.White` references, not a find-and-replace.

*Recommendation:* ship light mode in v5 only if P3 and P4 land first; if not, ship the theme tokens,
a second darkened accent ramp, and keep the chrome dark on purpose — and say so in the settings.

### P3 — Lyrics: timing and coverage, not more effects

The karaoke stack already shipped in 3.0.0 — word sweep, per-word lift, letter growth with bloom,
duet lanes, translation and romanisation, reduce-motion. The gap is **where the timing comes from**.

Cheapest real wins, in order:

1. **Parse Enhanced LRC (A2).** `parseLrc` takes everything after the last `[...]` tag verbatim
   (`LyricsApi.kt:1056`), so `<mm:ss.xx>` word tags render as literal text. ~30 lines and a test.
2. **Ask NetEase for `yrc`.** Its word-level format is never requested — the call asks
   `lv/kv/tv/rv` only (`LyricsApi.kt:644`).
3. **Persist word timing separately from line text**, keyed by (track, source, recording duration), so
   the alignment that already passed the median-shift test survives Spotify re-authoring the text.
4. **Give Spotify's own syllables end times** (next start, or the line's end), so the only source
   timed for the actual recording can drive a sub-word sweep. Cheap; the payoff depends on whether
   `SYLLABLE_SYNCED` is ever observed, which the repo has never captured.

**Not worth doing:** a licensed provider. Musixmatch closed its free tier in August 2025 and sells
word-level sync only from **$119.50/month with no caching allowed**, non-commercial only, and a GPL
fork cannot carry a client-side key. Apple exposes no lyric text through MusicKit at all. The one open
corpus worth building on is **AMLL TTML DB** (CC0 on the files, keyed by Spotify/NetEase/Apple/QQ ids).

### P4 — Sound: honest, not louder claims

1. **Make the quality ladder honest.** The picker's five steps are the *mobile app's* ladder pushed at
   a page that has one level. Either label it truthfully (free 128 / Premium 256, no choice) or
   remove it and show what Stats for nerds already shows: "requested" vs "what the page reports".
2. **Loudness gain on the Spotify path, through the page's own volume.** `player.setVolume` is on the
   bridge, so a per-track gain curve can ride the page's volume instead of processing PCM it does not
   have. Coarse and gain-only — it cannot rescue a compressed master — but it is the only normalisation
   Spotify songs can have, and today the default path has none while Apple, Amazon and Deezer
   normalise everything.
3. **Crossfade: a length setting and an honest explanation.** The Spotify path is a fixed 3 s ramp
   (`SongPlayer.kt`); Apple replaced crossfade with beat-matched AutoMix and Tidal clamps 0–15 s in its
   SDK. We already do the hard version on local files. The gap is UX, not DSP — and any promise about
   transitions must exclude Spotify Connect, where the page refuses both crossfade and gapless.
4. **Lossless where it is real:** the `audio-source` extension path and local files already declare and
   verify formats (`downloadFit`, STREAMINFO read-back, duration checks). v5 should say that in one
   sentence in Settings instead of implying the Spotify path can follow.

### P5 — Reach: the gaps that cost an extension, not a version

1. **Scrobbling — Last.fm and ListenBrainz.** The sandbox already gets `player.read`, playback events
   and `myspoti.http`. Deezer ships Last.fm natively; Tidal dropped it on Android; nobody ships
   ListenBrainz. This is a few hundred lines of Rhino, no new permission model, no licence.
2. **Discord presence — desktop only.** The Windows port can talk to the desktop client's socket
   app-side; an Android extension cannot. This lands in the desktop plan, not the phone one.
3. **Stats and Recap with real counts.** The play history exists; per-track play counts are thrown
   away. Spotify shows no play counts, and a local-first count is a thing the incumbents cannot match.
4. **Credits, concerts, similar albums** — operations the page already answers
   (`queryTrackCreditsGroupedModal`, `concertFeed`, `venue`), listed in the capability map and not yet
   wired.

---

## 4. Milestones

| # | Milestone | Work | Effort | Exit criterion |
|---|---|---|---:|---|
| **M1** | The gate | `:benchmark` module, JankStats into `Logbook`, Perfetto slices, one Robolectric recomposition test, the three small fixes in P1 | 1–2 weeks | A pull request that makes a page redraw on every tick fails the build |
| **M2** | Theme tokens and the marketplace | `styles.glass`, `cornerRadius`, `onAccent`, `readableUnderBlack`, theme preview, store listing as a look kind | 3–4 weeks | A theme installs from the store, previews before install, and switches AMOLED and glass without a restart |
| **M3** | Lyrics timing | A2 parsing, NetEase `yrc`, persisted alignment, Spotify syllable ends, source picker per track | 2–3 weeks | A word-synced song from any of the seven sources sweeps correctly, and the same song after a text refresh keeps its alignment |
| **M4** | Honest sound | Quality ladder truthful, volume-riding loudness, crossfade length, Settings copy that separates the two paths | 2 weeks | Stats for nerds and the picker agree; a Spotify song gets level matching |
| **M5** | Reach | Scrobbling extensions, per-track counts, credits/concerts/similar wired | 3–4 weeks | A scrobbler runs from the store; a track's credits open from the now-playing screen |
| **M6** | Light mode (only if time) | Second accent ramp, per-call audit, light glass, system bars | 3–4 weeks | Every pair meets 4.5:1 in light mode, and the sweep stays |

**~11–15 engineer-weeks to M5**, 3–4 months part-time. M6 is a version of its own if it starts.

---

## 5. What v5 will not do

- **Lossless on the Spotify path.** AAC 256 is the ceiling of the Web Player, and it is EME, not
  policy. Say it in the settings; do not ship a toggle that changes nothing.
- **Spatial audio, Jam hosting, AI DJ, daylist.** Unreachable from a page; fallbacks that pretend
  otherwise are worse than their absence.
- **Larger lyric animations.** 3.0.0 shipped them; the research says the remaining cost is a
  per-`Animatable`-per-word design that the existing clock architecture deliberately avoids.
- **A licensed lyrics provider** (Musixmatch, at $119.50/mo with no caching and non-commercial terms).
- **A code-carrying theme.** A look that needs a script stays an extension and pays that price.

---

## 6. Risks

1. **Theme reads inside composition.** A theme value read directly in a composable recomposes the whole
   tree on every change. The existing `CachedScale` pattern is the rule; a marketplace makes it easy to
   break, and the M1 gate is the answer.
2. **The picker's deceit outlives the fix.** Users who chose "Very high" expect 320. Tell them.
3. **Light mode eats a version.** It is a 301-call-site audit with real contrast failures. Scope it
   separately.
4. **Alignment regressions are silent.** A wrong shift looks like a slow lyric line, not a bug. The
   median-shift thresholds (`LyricsApi.kt:584-587`) need a test with a known-bad capture ("God's Plan,
   moved 74 s on three lines").
5. **Scrobbling has its own ToS.** Last.fm's API terms and ListenBrainz's are the extension author's to
   respect; the sandbox's `myspoti.http` and consent prompt are what keep that honest.

---

## 7. Sources

Repo evidence is cited inline. External:

- Spotify quality ladder and the Web Player's exclusion: <https://support.spotify.com/us/article/audio-quality/> ·
  Lossless announcement: <https://newsroom.spotify.com/2025-09-10/lossless-listening-arrives-on-spotify-premium-with-a-richer-more-detailed-listening-experience/> ·
  "Lossless will not be available on Web Player": <https://community.spotify.com/forum/en/discussion/7124509> ·
  Widevine requirement: <https://support.spotify.com/us/article/web-player-help/>
- Competitor terms: TIDAL SDK guidelines <https://developer.tidal.com/documentation/guidelines/guidelines-developer-terms> ·
  Apple MusicKit <https://developer.apple.com/documentation/musickit> ·
  Amazon Music API <https://developer.amazon.com/docs/music/API_web_overview_v2.html> ·
  Deezer guidelines <https://developers.deezer.com/guidelines>
- Lyrics: Musixmatch pricing and terms <https://about.musixmatch.com/business/pricing-plans>,
  <https://about.musixmatch.com/apiterms> · Apple docs: no lyric text through MusicKit
  <https://developer.apple.com/forums/tags/apple-music-api> · AMLL TTML DB
  <https://github.com/amll-dev/amll-ttml-db> · LRCLIB <https://lrclib.net/docs.txt> ·
  Enhanced LRC <https://en.wikipedia.org/wiki/LRC_(file_format)>
- Spicetify: <https://github.com/spicetify/cli> and its marketplace <https://github.com/spicetify/marketplace>
- Capture policy that makes DRM audio unprocessable: <https://developer.android.com/media/platform/av-capture>
