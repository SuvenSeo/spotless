# Features beyond the nine, December 2026

Twenty ideas for Sonnet that are not already in flight — natural-language library search,
playlist doctor, AI DJ, party voting, phone↔desktop handoff, smart downloads, lock
screen/widgets, karaoke scoring, headphone EQ/normalisation.

Written after reading `docs/PROJECT-STATE.md`, `README.md`, `docs/extensions/API.md`,
`docs/research/2026-12-feature-space.md`, and the modules under `base/` named in each idea.
Competitor claims were checked against the products' own pages (sources at the end).

## 0. What the competitors actually sell

The field is not "Spotify but better UI". Each of these apps is installed for one specific
promise. Those promises are the benchmark.

| App | Signature feature | What it proves |
|---|---|---|
| **Symfonium** | Every library in one player (Plex, Jellyfin, Navidrome, SMB, cloud), **multiple media queues** (one per album/audiobook, each with its own speed and position), a **smart-playlist rules engine**, per-output DSP, AutoEQ, smart fades | People pay a one-time price for library plumbing and for never losing their place |
| **Plexamp** | **Sonic Analysis** (local embeddings → sonically similar tracks/albums), DJ modes (Stretch, Gemini, Freeze, Doppelgänger, Guest DJ), Mixes For You, Track/Album Radio | "Sounds like this" is the most loved computer-music feature of the decade, and it works offline |
| **Poweramp** | The DSP chain: parametric EQ, ReplayGain, crossfeed, per-device settings, gapless, visualiser, folder/library modes | Audiophiles will forgive everything for a signal path they trust |
| **Musicolet** | **20 independent queues**, folder browsing, the best mobile tag editor, no network permission at all | "Offline, local, mine" is a product, not a limitation |
| **Navidrome / Substreamer** | Self-hosted library, transcoding per network, playlists shared as links, scrobbling | Ownership + a URL is enough for a community |
| **Apple Music** | Sing (vocal fader), AutoMix (AI beat-matched transitions), Replay + Replay All Time, lyrics translation, Spatial Audio, Classical's recordings comparison | Polish plus one ritual (Replay) beats catalogue size |
| **YouTube Music** | Hum/Sing-to-search, Ask Music (natural language + samples), a comments/community layer | Input modes are features; "what is this song" is a killer demo |
| **Tidal** | Deep credits (producers, engineers, session players), hi-res FLAC, Atmos, DJ integrations | Credits are a discovery surface, not metadata |

Sonnet's unfair advantages, in order: (a) it **owns the bytes** of downloaded and local
audio and can decode them (`automix/TrackDecoder.kt` returns float PCM), (b) it has a
**real extension platform** with ordered audio sources and per-track attempt logs, (c) it
keeps a **local library index and full listen history** on the phone, (d) it already runs
**ONNX** (`com.microsoft.onnxruntime` and `BeatThis`), (e) its competitor's downloads are
often fake hi-res — a trust problem nobody has solved.

## 1. How to read this

- **Effort**: S = a weekend to ~3 days, M = one to two weeks, L = three weeks or more for
  one engineer familiar with the code.
- **Impact** is "would a person install this app for it", not "is it nice".
- **Spotify** is what the app would need from Spotify that it cannot get today. "None"
  means the feature is built on local bytes, local index or the extension platform, so it
  keeps working if Spotify changes the page.
- Costs are honest for this codebase, not for a greenfield app: the offline store, the
  extension registry and the library index already exist and are the hard parts of most of
  these.

The ranking is a product ranking (impact × cheapness ÷ risk). It is not the build order;
section 4 explains the order.

---

## 2. The twenty

### 1. Proof of Sound — is this FLAC real?

**What.** Every downloaded and local file gets a spectral verdict: *genuine 16/44.1+*,
*cut at 16 kHz (a 128 kbit/s MP3 in a FLAC wrapper)*, *cut at 20 kHz (transcoded 320)*,
*upsampled* (energy stops, then noise is added above the shelf), *mono in stereo*, or
*clipped*. A badge on the track in Downloads and in Stats for nerds, a library-wide
audit ("17 of 402 files are not what they claim"), and one action: re-fetch from the
next source, compare, keep the better one.

**Why.** This audience downloads lossless through sketchy extensions. Fake FLAC is
endemic, and no player checks. A player that says "this file is a lie, here is a real
one" is the single most trust-building thing this app can do — and it is the honest
counterpart of the ad-blocking stance. It is also a screenshot people post.

**Code.** `automix/TrackDecoder.kt` (`Pcm(mid, side)`, full-rate float decode of any URI
MediaExtractor can open — this is the engine, not a new one), `data/offline/OfflineStore.kt`
(records `sha256`, `extensionQuality`, `provider`, `source`), `data/offline/OfflineIntegrity.kt`
(where the verdict is cached next to the existing length/hash check),
`ui/components/StatsForNerdsSheet.kt` (already shows announced vs detected format and the
output device's max rate — add the verdict row there), `data/offline/OfflineDownloader.kt`
and `extensions/ExtensionAudio.kt` (`resolve(..., again = true)`) for the replacement fetch,
`ui/screens/DownloadsScreen.kt` and `ui/immersive/pages/ImmersiveDownloadsScreen.kt` for
the audit list.

**How.** Decode 30 s from three places in the file (start, middle, quiet section), 8192-point
FFT, average spectrum in dB, find the highest frequency where energy stays within 20 dB of
the local trend and above a noise floor; classify the shelf. Cost per file is a few hundred
milliseconds; run it after a download, in the download's own worker, and cache the verdict
in the index.

**Effort.** S/M. **Impact.** High — it is the reason to install *this* client instead of a
generic player, and the reason to keep using extensions.

**Risk.** False positives on genuinely low-passed masters (some early CD masters, vinyl
rips) and on tracks with little content above 15 kHz (sparse acoustic material). Mitigate:
show the spectrum and the words "probably", never delete anything automatically, calibrate
against a known-good set, and let the user mark "this is the master, not a transcode".

**Spotify.** None. It reads our own files only, never the stream.

---

### 2. Golden Ears — a blind ABX test and a hearing profile

**What.** Pick a track; the app plays the same passage at two qualities (128 kbit/s AAC vs
16/44.1 FLAC from your own copies, or 16/44.1 vs 24/96 if you have both), five rounds,
random order, no labels. Score it. At the end you get a profile: *can hear 16/44.1, cannot
hear above 48 kHz*, with a shareable card, and the profile feeds default download quality
and a "save data" suggestion.

**Why.** Audiophilia runs on unverified claims. The other apps sell bigger numbers; nobody
lets you test yourself. This is the same "trust" story as #1 and it is fun, personal and
postable. It also gives the app a real answer to "is Max quality worth it" that isn't a
marketing page.

**Code.** `automix/TrackDecoder.kt` (sources), `di/SongPlayer.kt` and `di/EqualizerProcessor.kt`
(the local playback path that can be forced to a target format — resample in the processor
chain), `data/preferences/QualityPref.kt` (`StreamingQuality`, `DownloadQuality`),
`ui/components/QualityPickers.kt`, `ui/screens/EqualizerScreen.kt` for the result screen,
`data/preferences/EqProfiles.kt` if the profile should also pick an EQ.

**How.** Use a looped 8-second window with an instant crossfade-free swap; decoding both
copies offset-aligned. Round scoring is binomial; 5 rounds gives 1-in-32. If the user owns
only one copy, offer "128 kbit/s re-encode of your FLAC vs the FLAC" — legitimate, on-device,
and it still measures their hearing, not the file.

**Effort.** S/M. **Impact.** High for the audiophile niche and for press/Discord; medium
overall. **Risk.** People who fail the test may conclude "the app is lying"; label the
result as "on this gear, in this room". Do not let it become a claim about Spotify's own
streams, which we cannot control.

**Spotify.** None.

---

### 3. Smart playlists that live on the phone

**What.** A rules editor over the local index: *tag is "late night", played fewer than 3
times, not downloaded, year < 2005, longer than 4 minutes, added before March*. Rules
compose with AND/OR, preview live, and the playlist **updates itself** — on the phone,
after every listen — and optionally mirrors to a real Spotify playlist (append/remove the
delta) so it shows on other devices.

**Why.** This is Symfonium's and Marvis's most-loved feature and Spotify cannot do it: its
"enhance" is opaque, it knows nothing about your downloads, tags, or the fact you skip the
second half of an album. Everything needed is already indexed. It converts the library from
a list you scroll into a machine that serves you.

**Code.** `data/index/LibraryIndex.kt` and `data/index/IndexedItem.kt` (tags, `playCount`,
`lastPlayed`, `year`, `genres`, `downloaded`, `durationMs` — the exact fields a rule needs),
`data/index/IndexRules.kt` (rule merge semantics), `data/local/ListenHistory.kt`
(`record`, `all`, weekly buckets), `data/api/LibraryEdits.kt` and `base/api/.../PlaylistMerge.kt`
(the existing delta-merge machinery for writing to Spotify), `data/local/LocalPlaylists.kt`
(where an on-phone playlist can be stored), `ui/components/PlaylistOptionsSheet.kt` and
`ui/components/AddSongsScreen.kt` for entry points, `di/CollectionQueue.kt` to play it.

**How.** Persist rules as JSON beside `library_index.json`; evaluate on a background
coroutine after `recordPlay`; cap to 500 tracks; write to Spotify with the same batching the
importer uses so a 3,000-track Liked Songs does not trip rate limits.

**Effort.** M. **Impact.** Very high for library users; it is the "I can't go back" feature.
**Risk.** Sync churn: a rule that matches a huge set will rewrite a playlist every listen.
Throttle to once per session per playlist, and show "updated 4 minutes ago" rather than
writing live.

**Spotify.** Library read and playlist write, both already available. No new endpoint.

---

### 4. Source Truth — the best copy for these headphones, and why it failed

**What.** One screen that answers three questions per song: *which source answered, what
quality it announced, what the player actually got*, and *what does this output device
support*. Then a policy: "prefer the source that is genuinely 16/44.1 for this DAC",
"cap at 16/44.1 on Bluetooth", "prefer FLAC for wired" — applied at resolve time, with a
per-playlist override. Plus a health dashboard: which extension fails which albums, retry
counts, time-to-first-byte, and "this album needs the Tidal source".

**Why.** Part of this exists (the picker and the "why this source" sheet), but it is
diagnostics, not policy. Users cannot express "I want the best real copy for these
headphones" and cannot see which of their extensions is quietly rubbish. Symfonium sells
per-output DSP; Sonnet can sell per-output *provenance*. This is the feature that makes
multiple sources feel like one library.

**Code.** `extensions/SessionSource.kt` (`effective`, `choices`, `spotifyDue` — the order
model), `extensions/ExtensionAudio.kt` (`resolve`, `warm`, `qualityOf`, `deliveryOf`),
`ui/components/SourcePicker.kt` and `ui/components/WhySourceSheet.kt` (this is the surface),
`extensions/Extensions.kt` (`attempts = PlayAttempts(capacity = 20)` — the log already
exists), `ui/components/StatsForNerdsSheet.kt` (`AudioDeviceInfo.sampleRates` is already
read), `data/preferences/QualityPref.kt`, `data/offline/OfflineStore.kt` (known
`extensionQuality` per provider feeds the policy).

**How.** Add a `SourcePolicy` (device class → max real bit depth/rate, prefer-verified,
data cap) consulted inside `ExtensionAudio.resolve` before ordering candidates; log attempts
to a rolling file so the dashboard survives restarts (today it is a 20-entry in-memory ring).

**Effort.** M. **Impact.** High — it turns a confusing strength into an understandable one.
**Risk.** Over-constraining the router (a "prefer FLAC" policy can make a track unplayable
where it used to play at lossy) — always fall through to Spotify, and say so in one line.

**Spotify.** None; this is extension-side.

---

### 5. Local-first mode — the library that works without an account

**What.** Launch with no Spotify session and still get: Downloaded, Local Files, on-phone
playlists, tags, history, recap, lyrics that are stored offline, and the queue. Sign-in
becomes optional and removable ("Use without an account"). When a session does exist, the
Spotify library is merged in as a second source.

**Why.** Sonnet's pitch includes "your library on a plane" but today the app is a Spotify
client first. Musicolet and Symfonium own the "it is mine" feeling; nobody owns "my Spotify
library *and* my files, with an off switch for the account". This is the privacy claim made
operational, and it makes downloads outlive a cancelled subscription (they are already
encrypted with a Keystore key that does not depend on the account —
`OfflineCrypto.loadOrCreate`).

**Code.** `App.kt` and `di/Graph.kt` (startup gating: the engine is constructed before the
UI), `di/LibraryState.kt` (library reads), `data/offline/OfflineStore.kt` and
`data/offline/OfflineCollections.kt` (the real library), `data/local/LocalPlaylists.kt`,
`data/local/LocalMusic.kt`, `data/api/ScreenCache.kt` (cached pages can render offline),
`data/offline/OfflineLyrics.kt`, `ui/screens/WelcomeScreen.kt` and `ui/screens/SetupScreen.kt`
(entry), `data/AppStorage.kt`.

**How.** Make `MyspotiApi`'s absence a supported state rather than a crash: `LibraryState`
already tolerates partial reads; gate every Spotify call behind a nullable api and let the
local stores fill the tabs. Keep the session slot, do not sign out automatically.

**Effort.** M. **Impact.** High as positioning; medium as daily use. **Risk.** Silent
half-broken screens where a Spotify call timed out. Fix with one consistent "not signed in"
empty state per tab and a nightly test that boots with no session.

**Spotify.** None — the point is needing less of it.

---

### 6. Sonic Map — radio from your own files, no server and no internet

**What.** The app computes, on the phone, a per-track fingerprint (tempo, key, loudness,
onset density — already in `TrackAnalysis` — then a compact embedding from a small ONNX
audio model) and builds "sounds like this" neighbours over what you own. Result: a seeded
radio that is genuinely local, a "more like this album" row inside an album page, and an
"offline DJ" that mixes sonically adjacent tracks for a flight. Plexamp's Sonic Analysis,
without a server, and with streaming tracks included through the extension path.

**Why.** It is the best discovery mechanic in music software and it is the only one that
still works in a tunnel. It also makes use of the single biggest asset nobody else in the
Spotify-client world has: we can decode the actual audio.

**Code.** `automix/TrackAnalysis.kt` (bpm, key, `keyStrength`, loudness, grids),
`app/myspoti/automix/BeatThis.kt` + `MelFrontend` (the ONNX + mel pattern to copy),
`automix/TrackDecoder.kt` (decode), `automix/AnalysisIdentity.kt` (stable cache key),
`data/index/LibraryIndex.kt` (which tracks exist and where), `data/offline/OfflineStore.kt`
(which bytes exist), `data/local/LocalMusic.kt`, `radio/ui/LiveRadioScreen.kt` and
`radio/RadioPlayer.kt` (the station UI/behaviour to imitate), `ui/components/AutoMixVisuals.kt`.

**How.** v1 (M, a week): neighbours from `TrackAnalysis` only — normalised
`[bpm, key, loudnessDb, onsetDensity]` with a key-aware distance; a "Sonic Map" row and a
seed radio. v2 (L, the bet): a 3–5 MB model that embeds a 30-second window into 64 floats,
stored in a small file beside the index, kNN over the library, cached per file hash. Analysis
runs while charging and on Wi-Fi, reusing `AutoMix.frugal()` and `EnergySettings`.

**Effort.** M for v1, L for v2. **Impact.** Very high — it is the "tell a friend" feature
for people with a real library, and it is a genuine engineering moat.

**Risk.** Model size/licence and battery; make it opt-in, chunked, resumable, and never
block playback. Quality of the embedding model decides whether it feels magic or random —
pin the model, evaluate on 200 known tracks before shipping. Spotify audio cannot be
analysed, so coverage is downloaded/local tracks; say so ("Sonic Map covers 212 of your
tracks").

**Spotify.** None. Note the coverage limit: only bytes we own can be analysed.

---

### 7. Kitchen Display — the desktop app as a companion screen

**What.** Historical idea for the old desktop prototype, not a working Windows release:
a full-screen "now playing" display — sleeve, word-timed lyrics, credits, a slow visualiser —
that mirrors the **phone's** session over the LAN (the party server is the transport), with
the phone as remote. QR pair, no account, no cloud.

**Why.** A second screen that shows what is playing is the thing people build with old
tablets. Spotify's own answer needs a browser and a login; Plexamp needs a server. Here it is
two of the app's own processes on the same Wi-Fi. It also finally gives the desktop target a
reason to exist beyond "the same app, bigger".

**Code.** `base/desktop/src/main/kotlin/app/myspoti/desktop/{App,Player,Components,Pages}.kt`,
`party/PartyHost.kt`, `party/PartyServer.kt`, `party/PartyHttp.kt` (a static page plus a
polling JSON endpoint — extend it), `data/art/Artwork.kt`, `ui/components/SleeveArtwork.kt`,
`ui/immersive/lyrics/ImmersiveLyricsPanel.kt` for the look, `di/SongPlayer.kt` state,
`widget/` for a small "cast to screen" entry.

**How.** New `/now` endpoint on the same listener as the party host, gated by the session
token; desktop is a Compose window that polls at 1 Hz and interpolates position. Reuse the
TV stage layout (`ui/tv/TvNowPlaying.kt`) so the visual work is already done.

**Effort.** M. **Impact.** Medium-high; strong demo, moderate daily use. **Risk.** Keeping
two clients' lyrics clocks in sync without drift; resync on a 250 ms tolerance.

**Spotify.** None.

---

### 8. Edition Detective — which copy of this album should I listen to?

**What.** For any album: every edition the catalogue knows (deluxe, remaster, anniversary,
regional, compilation), a **tracklist diff** (what the deluxe adds, what the remaster
changes), which tracks are identical by ISRC, and per-track source availability ("the 2011
remaster exists in FLAC on source B; the original does not"). Remembers your preferred edition
per album and offers to swap a saved album to it.

**Why.** Version confusion is a real, recurring frustration — the app already papers over it
in lyrics and Genius matching with regexes (`LyricsApi.bracketTag`, `GeniusMeaning.clean`).
Turning that into a feature is honest: "you saved the 2009 remaster, the original is also in
your library". Nobody does this well; Apple's Classical app only does it for classical.

**Code.** `base/api/.../Api.kt` (`Catalog.album`, `albumWithTracks`, `isrc`, `discography`,
`similarAlbums`), `base/api-spotify/.../SpotifyContent.kt` (`getAlbum`),
`base/api-spotify/.../TrackChanges.kt`, `data/entity/AlbumsModel.kt`, `data/api/LibraryEdits.kt`,
`ui/screens/AlbumByIdScreen.kt`, `ui/immersive/pages/ImmersivePagesParts.kt`, and
`extensions/ExtensionAudio.kt` to show which editions have a real file.

**How.** Search the album title + artist, cluster results by normalised title/year/label,
diff tracklists by ISRC then duration; show additions/removals. Cache per album id.

**Effort.** M. **Impact.** Medium-high for catalogue listeners; a strong "this app
understands music" signal. **Risk.** Spotify does not expose an edition graph — clustering is
heuristic and will sometimes merge unrelated albums. Keep it to "here are other pressings",
never overwrite without confirmation.

**Spotify.** No edition endpoint exists. Title/artist search + ISRC is all we get; that is
enough for a useful, imperfect feature.

---

### 9. Lyrics Fusion — one true lyric, and it does not drift

**What.** Ask every lyrics provider in parallel (already ordered by the app), align their
line sets, and produce one merged lyric with per-line confidence: lines only one provider has,
conflicts resolved by timing consensus, and a global **offset correction** learned per track.
Show "3 sources agree" and let the user nudge ±0.2 s once, stored forever. Export LRC.

**Why.** Wrong or drifting lyrics are the most common complaint about every lyrics feature,
and the app already collects multiple providers plus a health/cooldown system. Merging turns
three mediocre answers into one good one, and the offset memory makes karaoke, Live Update
lyrics and the scored mode all land on the beat.

**Code.** `data/api/LyricsApi.kt` (providers, `bracketTag` normalisation), `data/api/LyricsMatch.kt`,
`data/api/LyricsHealth.kt` (`reason`, `answered`, `failed` — the cooldown engine),
`data/entity/LyricsTiming.kt`, `audio/karaoke/Lrc.kt`, `audio/karaoke/LyricTimingEditor.kt`
(the nudge UI already exists), `ui/immersive/lyrics/ImmersiveLyricsPanel.kt`,
`ui/components/LyricsSourceSheet.kt`.

**How.** Normalise text (strip punctuation/case, collapse repeats), align with a simple
LCS/Needleman-Wunsch over lines, then refine with word timings where present. Confidence =
number of providers whose start time agrees within 400 ms.

**Effort.** S/M. **Impact.** High daily pain relief; invisible when right. **Risk.** Merging
text from different providers may mix translations or garbled lines; never merge across
languages, and keep a "use this source only" escape hatch.

**Spotify.** None (third-party lyrics; the page's own `color-lyrics/v2` remains one source).

---

### 10. Night Radio — a sleep sequence built from your own library

**What.** A bedtime mode: pick a duration, get a downward-curving sequence (energy falls,
tempo falls, vocals thin out) from your library, with a 30-minute fade, a black screen with
one slowly breathing element, optional local TTS introduction ("You're going to hear…"),
and a hard stop. Remembers where it ended so the morning recap can say "you fell asleep at
track 4".

**Why.** Sleep is the biggest non-music use of music apps and every one of them does it by
algorithm or playlist. This is a nightly habit with zero catalogue dependency: works offline,
works on a plane, works with the phone face-down. It also finally uses `Automix` analysis for
something other than transitions.

**Code.** `automix/TrackAnalysis.kt` (`loudnessDb`, `bpm`, `contentEnd` — the energy curve),
`app/myspoti/automix/BeatThis.kt` (`mel` frontend, if a "vocalness" proxy is wanted),
`data/local/ListenHistory.kt` (what you actually finish at night), `di/LoudnessProcessor.kt`
(`Loudness.gainDb`), `di/CrossfadeRamp.kt` and `AutoMix.changeMixLength` (fades),
`ui/immersive/player/ImmersivePlayerOverlay.kt`, `ui/components/Motion.kt`. TTS is new
(Android `TextToSpeech`, offline voice, optional).

**Effort.** S/M. **Impact.** Daily habit, high retention, very shareable ("my app made me a
sleep mix from my own music"). **Risk.** Dozing off with headphones and autoplay waking you —
the hard stop must be absolute; and do not call it a sleep *story* generator unless the TTS
is good enough to listen to.

**Spotify.** None.

---

### 11. Queue Bags — many queues, each remembering where you were

**What.** Named queues as first-class objects: "Kitchen", "Commute", "Album — Blonde",
"Podcast". Each keeps its own order, shuffle state, repeat, position and speed; you switch
between them from the queue sheet, and each survives a reboot. Musicolet's crown jewel,
Symfonium's "multiple media queues".

**Why.** One queue means every new album destroys your place in the last one. For anyone who
listens in more than one context, this is the difference between an app you tolerate and an
app you live in. It is also cheap: the queue is already serialised (`CollectionQueue`,
`LocalQueueOrder`) and there is already a rule layer (`api/sync/QueueSyncRules.kt`).

**Code.** `di/CollectionQueue.kt` (add/remove/clear), `di/SongPlayer.kt` (`registerContext`,
`applyQueue`, `restoreEngineQueue`), `di/LocalQueueOrder.kt`, `di/QueueSync.kt` and
`base/api/.../sync/QueueSyncRules.kt` (how a local queue is pushed to Spotify),
`ui/screens/QueueScreen.kt`, `ui/immersive/lyrics/ImmersiveQueuePanel.kt`, `data/AppStorage.kt`.

**How.** A `QueueBag` record (id, name, items, index, shuffle seed, updatedAt) in JSON; the
active bag is swapped by restoring the queue through `applyQueue`, pushed to Spotify only when
that bag is active.

**Effort.** S/M. **Impact.** High retention, low wow. **Risk.** Spotify Connect only has one
queue, so switching while casting is visible on other devices; do not pretend otherwise.

**Spotify.** One queue per session, by design. Local bags work; the remote side cannot.

---

### 12. Ear Budget — your listening health, honestly measured

**What.** A weekly dose meter: estimated sound exposure in dB(A)·hours from actual playback
loudness and the phone's volume steps (calibrated once against a known reference or your
headphones' sensitivity), with "you spent 6 h of this week above 85 dB", a gentle warning at
the WHO weekly limit, a "quiet hour" suggestion, and a hearing-safe EQ preset. Not medical,
clearly labelled as an estimate.

**Why.** Nobody in this market does it, Apple only does it for AirPods, and it is a genuinely
caring feature that produces a monthly message worth sharing. It also gives the recap a
second axis beyond "top artist", which is exactly where recap features are all identical.

**Code.** `di/LoudnessProcessor.kt` (`Loudness` LUFS from BS.1770, `follow()`), `di/SongPlayer.kt`
(per-track transitions), `data/local/ListenHistory.kt` (`record`, durations, weekly buckets),
`data/local/RecapStats.kt`, `ui/screens/RecapDashboardScreen.kt`, `data/preferences/*` for the
calibration step, `di/EqualizerProcessor.kt` for the safe preset. `android.media.AudioManager`
volume stream + `AudioDeviceInfo` for the output.

**Effort.** M. **Impact.** Medium-high in press and App-store-less word of mouth; low daily
friction. **Risk.** Accuracy — comfortable volume varies hugely by headphone sensitivity.
Lead with "estimate", include the calibration screen, and never alarm.

**Spotify.** None.

---

### 13. Quiz Night — the party queue becomes a game

**What.** Extend the LAN party host with rounds: 10-second intros ("name the song"), year
guesses, "who is this credited on" from the credits data, and a song battle where guests vote
the winner into the queue. Scores on the TV stage, a podium at the end, a shareable score
card. No app install for guests — same browser page.

**Why.** "Party Screen" already makes the TV a stage; a game makes it an *event*, which is
what people photograph and post. It reuses a server that exists and content (credits, Genius)
the app already fetches. It is also the only social feature that does not need Spotify's Jam.

**Code.** `party/PartyHost.kt`, `party/PartyPage.kt` (the served HTML), `party/PartyServer.kt`,
`party/PartyQueue.kt`, `party/PartySession.kt` (`Votes`, `Guest`), `ui/tv/TvParty.kt`,
`data/CreditsCache.kt`, `base/api-spotify/.../Credits.kt`
(`queryTrackCreditsGroupedModal`), `data/api/GeniusMeaning.kt`, `di/SongPlayer.kt` to play a
clip and a full track.

**How.** Rounds as JSON in the session state; the host device is the only authority; guests
submit answers by POST with the existing rate limiter (`PartySession.allow`). Clips are
played by the host (not streamed to guests), so nothing is redistributed.

**Effort.** M. **Impact.** High in the "tell a friend" sense; seasonal rather than daily.
**Risk.** Cheating with a second phone (Shazam) — accept it, or make it "fastest correct";
and the LAN server is already security-sensitive (`PartyNet`).

**Spotify.** None.

---

### 14. Vinyl Mode — sides, a needle, and no skipping

**What.** Split an album into Side A/B at the natural break (by duration and gaps), then play
it that way: sleeve-out motion, a needle drop, a 3-second run-in, side break with a "flip the
record" pause, and — optionally — no seeking for the first 15 seconds of a side. Off by
default.

**Why.** Pure delight, and cheap. It gives the album listener a ritual the streaming apps
removed, produces the best screenshots in the app, and pairs with the sleeve artwork work
already done (`SleeveArtwork` decodes at 2048 px). It is also the feature people mention when
they describe the app to a friend.

**Code.** `ui/immersive/player/ImmersivePlayer.kt` and `ImmersivePlayerOverlay.kt`,
`ui/components/SleeveArtwork.kt`, `ui/components/Motion.kt`, `ui/components/CanvasPlayer.kt`,
`di/SongPlayer.kt` (`registerContext`, queue order), `data/preferences/PlayerStylePref.kt`
(a third style, or a mode of the existing two), `automix/TrackAnalysis.kt` (`contentStart`,
`contentEnd` for the needle drop).

**Effort.** S. **Impact.** Medium — but the highest delight-per-line-of-code of the twenty.
**Risk.** Gimmick fatigue and accessibility (motion). Make it a per-album toggle, respect
reduce-motion, and never change default playback behaviour.

**Spotify.** None.

---

### 15. Song DNA — the credits graph you can walk

**What.** Every track's credits become navigable: producers, engineers, session players,
songwriters, each tappable to "everything in your library they touched", plus "six degrees":
*this album shares three players with that one*. Add "your most-credited collaborators" to the
recap.

**Why.** Tidal's credits are a bullet point, not a feature; nobody lets you walk the graph.
Sonnet already fetches credits and caches them, and the library index already knows what you
own. The result is genuine discovery from data you already have, with no algorithm.

**Code.** `data/CreditsCache.kt`, `base/api-spotify/.../Credits.kt`
(`queryTrackCreditsGroupedModal` — the operation is already documented in
`docs/research/2026-12-feature-space.md`), `ui/components/MeaningSheet.kt` and
`PlayerSheets.kt` (entry points), `data/index/LibraryIndex.kt` (intersection with your
library), `ui/screens/ArtistScreen.kt`, `data/local/RecapStats.kt`.

**Effort.** M. **Impact.** Medium-high for music nerds; strong differentiator against
Spotify's own app. **Risk.** Credits coverage is patchy per track (classical and electronic
are better than pop compilations); design the empty state honestly.

**Spotify.** Credits are available on the page. No new endpoint needed.

---

### 16. Upgrade Sweep — make the whole library better overnight

**What.** A scheduled job that walks the library, asks the sources what they actually have
for each track at your preferred quality, and queues upgrades where the current copy is
worse (or fake, per #1). "12 albums can be upgraded to true 24/96; 340 MB more" — approve,
run on Wi-Fi and charging, keep the old copy until the new one passes verification.

**Why.** Smart downloads (in flight) fills gaps; nobody sweeps for *quality*. This is the
feature that makes an extension setup feel like a managed library rather than a lucky
draw, and it makes the download engine spend its time where it matters.

**Code.** `data/offline/OfflineDownloader.kt`, `data/offline/OfflineCollections.kt`,
`data/offline/DownloadSpace.kt` (free-space guard), `data/offline/OfflineAccounting.kt`,
`extensions/ExtensionAudio.kt` (`warm`, `resolve`), `data/preferences/DownloadPref.kt`,
`ui/immersive/pages/ImmersiveDownloadsScreen.kt`, `data/offline/CachePrune.kt`.

**Effort.** M. **Impact.** High for heavy downloaders; the "why did I pay for a server"
answer. **Risk.** Hammering sources (they rate-limit) and wasting data — cap to N per night,
respect metered networks, and require explicit approval of the estimate.

**Spotify.** None.

---

### 17. Marginalia — notes on a song, at a line

**What.** Long-press a lyric line (or a timestamp in the scrubber) and write a note: *"this
is the bit"*, *"heard this in Lisbon"*. Notes reappear at that moment on later plays, as a
small mark on the timeline; the whole set is exportable as a listening journal (Markdown),
and searchable.

**Why.** Music memory is associative and no player keeps it. It costs almost nothing, it is
private by default (local only), and it makes the app feel like *yours* in a way skins cannot.
It also gives the recap something human to print: "your most-noted song".

**Code.** `data/entity/LyricsTiming.kt` (line index),
`ui/immersive/lyrics/ImmersiveLyricsPanel.kt` (long-press hook — the same gesture Genius
meanings use), `ui/components/MeaningSheet.kt` (sheet pattern), `ui/screens/LyricsScreen.kt`,
`data/local/MessageStore.kt` or `AppStorage.kt` (storage), `data/local/RecapStats.kt`.

**Effort.** S. **Impact.** Medium; high attachment among the people who use it. **Risk.**
Feature sprawl in the player UI — keep it in the long-press menu, not on screen.

**Spotify.** None.

---

### 18. Sample & Influence explorer

**What.** "This track samples…" and "sampled by…" for the current song, fetched by an
extension (the platform already allows a `page`/`menu.items` hook), with each sample checked
against your library ("you own the source track"). Tap to play the sample at the exact offset.

**Why.** It is the most fun rabbit hole in music and it needs a browser today. YouTube Music
now ships "Ask Music" for samples; Spotify shows none. The extension route keeps it legal and
fresh without shipping a scraped database, and "you already own the sample" is a delightful
surprise.

**Code.** `extensions/ExtensionUi.kt` and `extensions/HookDispatch.kt` (`page`, `menu.items`),
`base/extensions` manifest hooks, `data/index/LibraryIndex.kt` (ownership check),
`ui/components/MeaningSheet.kt` (sheet), `di/SongPlayer.kt` (`seek`, `play`),
`data/api/GeniusMeaning.kt` (the "find the right song" matcher to reuse).

**Effort.** S/M (mostly the extension, ~200 lines of Kotlin). **Impact.** Medium-high; a
great demo. **Risk.** Data source reliability and scraping terms — do it in the extension,
not the core app, so it can be updated or removed without a release.

**Spotify.** None.

---

### 19. Hum to Search — sing it and find it in your library

**What.** Hold the mic, hum four seconds; the app extracts a pitch contour and matches it
against the local library's melody fingerprints, then offers "not in your library — search
Spotify for these three titles" (text search only), or "it's on the radio source".

**Why.** Magical demo, and the one input mode every competitor is adding. On-device it works
offline and sends nothing — the privacy version of YouTube Music's feature. The limitation is
honest and clear: melody search over *your* music, plus a text-assisted catalogue fallback.

**Code.** New: mic capture + pitch (YIN/crepe-lite), fingerprint store beside
`library_index.json`; reuse `automix/TrackDecoder.kt` for library audio, `MelFrontend` from
`app/myspoti/automix/BeatThis.kt` for the frontend pattern, `data/api/Api.kt` `Search.tracks`
for the fallback, `ui/components/VoiceSearch.kt` (there is already a voice search entry point
to extend), `data/index/LibraryIndex.kt`.

**Effort.** L. **Impact.** High as a demo; medium as daily use; uncertain accuracy. **Risk.**
Hummed melodies are noisy and key/octave-invariant matching is hard; expectations are set by
Shazam-class products. Prototype on 50 known hums before committing.

**Spotify.** Spotify has no melody/hum endpoint, and we cannot get one. Catalogue matching is
text-only; say "in your library" in the UI.

---

### 20. Wear OS remote

**What.** A watch app: now playing with sleeve, play/pause/skip, volume, queue glance, "send
to watch" for a downloaded album (the phone already decrypts and can re-encrypt for the
watch), and a "buzz on the beat" toggle using the existing `BeatHaptics`.

**Why.** Completeness against Symfonium (which ships Wear) and a genuinely useful running /
cooking / commuting control. It is the only gap in the "surfaces" story after lock screen,
widget, TV, Auto and Desktop.

**Code.** New module; reuse `base/api` interfaces, `di/SongPlayer.kt`, `audio/capture/BeatHaptics.kt`,
`data/offline/OfflineCrypto.kt` (key handling for a watch-side copy), `base/app/.../widget/*`
for the tile pattern, `app/myspoti/power/*`.

**Effort.** L. **Impact.** Medium; matters to a loud minority. **Risk.** A second app surface
to keep alive, plus a new signing/packaging path; and offline watch playback means copying
encrypted files that only the watch's Keystore can read.

**Spotify.** None.

---

## 3. Weekend versus week

| | Ideas |
|---|---|
| **Weekend (S / S-M)** | 1 Proof of Sound (the detector itself), 2 Golden Ears, 9 Lyrics Fusion, 10 Night Radio, 11 Queue Bags, 14 Vinyl Mode, 17 Marginalia, 18 Sample explorer |
| **One to two weeks (M)** | 3 Smart Playlists, 4 Source Truth, 5 Local-first mode, 6a Sonic Map v1, 7 Kitchen Display, 8 Edition Detective, 12 Ear Budget, 13 Quiz Night, 15 Song DNA, 16 Upgrade Sweep |
| **Engineering bets (L)** | 6b Sonic Map v2 (embeddings), 19 Hum to Search, 20 Wear OS |

The three genuine bets change what the product *is*: **Sonic Map v2** makes it a library
with taste, **Hum to Search** makes it an input device, **Wear OS** makes it a platform. The
rest make it better at what it already is. Two of the three bets are also the riskiest to
promise publicly, so they belong behind a spike, not a roadmap slide.

What none of these need: a Spotify endpoint we cannot reach, DRM circumvention, or the
Spotify catalogue downloaded. The ones with a real Spotify ceiling are stated above (#8
editions, #11 one remote queue, #19 no melody API).

## 4. The three I would build next

**1. Proof of Sound (ideas 1 + 2, one release).** Ship the spectral verdict and the blind
test together as a single "Is your audio real?" theme. It is the only idea here that is both
a weekend of work and impossible for a competitor to copy without owning downloaded bytes. It
turns the app's shadiest dependency (third-party download sources) into its most trustworthy
surface, and the ABX result card is the cheapest word-of-mouth the project will ever get. The
DSP is shared: one decoder pass, one FFT, two screens.

**2. Smart Playlists (idea 3).** The retention feature. It is the one competitor capability
(Symfonium, Marvis) that this app lacks entirely while already holding every field it needs in
`IndexedItem`. Once rules exist, the index stops being a settings page and becomes the
product; it also sets up Sonic Map (rules can reference sonic neighbours later) without
committing to an embedding model.

**3. Sonic Map v1, with the v2 spike in parallel (idea 6).** Start now with `TrackAnalysis`
neighbours — cheap, ships in a week, immediately useful offline — and prototype the embedding
model on 200 known tracks before promising "sounds like". This is the feature a person
describes to a friend in one sentence ("it makes radio out of my own files, in a tunnel"), and
it is the only one that uses the app's deepest structural advantage: it can hear the audio it
owns.

Deliberately not next: Kitchen Display and Wear OS (both multiply the surfaces we must keep
alive), Hum to Search (highest expectation gap per week of work), and Edition Detective
(Spotify's data makes it good but never clean).

## Sources

- Symfonium, features and version 15.1.0: <https://symfonium.app/>
- Plexamp feature list and Sonic Analysis: <https://www.plex.tv/plexamp/>,
  <https://support.plex.tv/articles/sonic-analysis-music/>
- Apple Music Replay '26 and Replay All Time: <https://www.apple.com/newsroom/2026/11/apple-music-replay-launches-redesigned-highlight-reel-and-all-time-view/>
- Apple Music Sing: <https://support.apple.com/guide/iphone/sing-along-with-apple-music-iphe16e0f316/ios>
- YouTube Music Hum to Search and Ask Music: <https://routenote.com/blog/youtube-music-hum-to-search-feature/>,
  <https://mashable.com/tech/made-on-youtube-2026-youtube-music-ask-music>
- Tidal sound quality, credits and DJ integrations: <https://tidal.com/sound-quality>,
  <https://tidal.com/djs>
- Musicolet multiple queues (review evidence): <https://www.androidpolice.com/dont-settle-for-mediocre-audio/>
