# Changelog

Each release on GitHub shows its section below. The app shows it too when it offers the update. Every detail: [docs/CHANGELOG-full.md](docs/CHANGELOG-full.md).

## 17.6.1

- **Player:** The progress bar no longer has a dot at its end, the volume bar is as thick as the progress bar, the source label (such as Lossless) is as quiet as the times beside it, and play and pause are a little smaller.

## 17.6.0

- **Liquid Glass, closer to iOS 27:** Retuned against Apple Music screens, with a softer tone, a fine clean edge with no colour fringes, a gentler lens under your finger, and bars that turn light or dark with what is behind them.
- **Bottom bar and mini player:** Apple's sizes and fuller icons. The bar folds like liquid as you scroll, and Next stays on the mini player when it is folded.
- **Sheets, menus and pop-ups:** Thicker glass that blurs what is behind it, pop-ups laid out like Apple's, glass switches and sliding segmented controls.
- **Search:** A flat field with the mic inside it.
- **Faster:** The app opens a little faster right after an update.
- **Diagnostic report:** It now says which process ended and whether it was in use.

## 17.5.1

- **Liquid Glass, rebuilt:** The glass now bends the page at its edges with a hint of colour, and its light moves as you tilt the phone. Sheets, menus, pop-ups, chips and search fields are glass too, and pages fade softly under the top bar. With battery saver on, or when the phone runs warm or short of memory, it switches to a lighter frost.
- **Bottom bar:** Scrolled down, your tab, the mini player and Search share one row. A new **One-piece dock** switch (Settings > Display and language) joins them into one piece of glass that parts like liquid. It is off until you turn it on.
- **Back as in 17.1.0:** The pink accent, Home's glass cards and green, bouncy motion and the launch artwork.
- **Queue and player:** Swipe a queued song right to play it next or left to remove it. Covers dissolve into the next song. Wide screens show lyrics or the queue beside the page, and Studio's player follows your finger to the next cover.
- **Home and Library:** Covers say New, Heard or Continue listening, Library menus have quick actions, and Back returns long lists, albums, artists and profiles to where you left them.
- **Fixed:** Tapping anywhere on a widget opens the player, an NFC sticker written by the app plays its album or playlist, the artist chooser and accounts sheet scroll, a failed releases or followers page offers Retry, and reduced motion is respected in more places.

## 17.5.0

- **Player:** The mini player turns into the full player under your finger, with a new half-height stop that shows the song and the queue. Drag between songs and see the next cover, tap the cover to hide the controls, and flick the seek bar for momentum with light ticks.
- **Fixed:** Removing one copy of a repeated song keeps the others, an artist's full release list no longer crashes, podcast and light-mode text can be read, offline Search, Library and Home show what is on the phone, and many smaller fixes across sheets, settings, widgets and the lock screen.
- **Looks and glass:** Choose from four looks with a preview and one Glass strength slider. Spotless green is now the one accent across the app until you pick another, and words stay readable over glass. Album, artist and playlist pages and their menus take the cover's colour. Tablets and other wide screens get a sidebar and a queue pane, side by side where there is room. Studio keeps its own simpler player and Home, so some of the above doesn't show there.
- **Your history:** Import your Spotify "Extended streaming history" so recap covers your past years and Ask knows how often you played the songs in your library, open Receipts for any song, album or artist, use "Don't count this" for guests or sleep sounds, find lost favourites on Home, and keep a trip's soundtrack.
- **Queue and playing:** Shuffle only the songs you added, save the queue, step back through what played, stop after this album or a number of songs, shuffle by album, walk an artist's albums in order, build a commute mix of episodes and songs, and tune radio between familiar and new.
- **Home and Library:** Move or hide Home shelves, write living mixes that update themselves, and browse your albums as a colour wall, with a "neglected first" order.
- **With friends and out and about:** Taste match by QR code with nothing uploaded, NFC stickers that open an album, home screen shortcuts for last night's music and for shuffling your albums, Live run that matches your steps with songs whose tempo is known (BPM tags in your files, or a beat you tap in), and Continue On for Android 17 (turn it on in Settings).
- **Permissions:** NFC (for stickers), and physical activity, asked only when you start a Live run.

## 17.1.0

- **Higher lossless hit rate out of the box:** Parallel source racing is now on by default across zero-config NetEase and Tidal/Monochrome lookups, with a 12-second foreground lookup budget, shorter 900 ms metadata ISRC wait, immediate OkHttp cancellation when switching songs, reused compiled sandbox bytecode, gentler 5-strike 15 s cooldowns, and a 12 s post-fallback session window.
- **Lossless FLAC 1.3.0:** Fixed GDStudio `br=999` Hi-Res FLAC false rejections using a 200 kbps floor check, replaced the hidden ±4–8 s duration cap with configurable track length tolerance (default 10 s), fixed NFD accent folding, Greek/Hebrew/Arabic/Thai script handling, slash-band (`AC/DC`) and secondary artist matching, tried up to 4 NetEase candidates and 2 Monochrome candidates, skipped Monochrome's wasted `308` hop on redirect-capable hosts, added bounded safe HTTPS redirects, avoided persistent cooldowns from background prefetch, and fixed Control Center source copy.
- **BitChord-compatible Addon & Module Index support:** Add your own HTTPS Addon server (`manifest.json`/`search`/`stream`) or JS Module Index (`index.json`) in Immersive Settings → Playback → Audio sources. User-added sources race in parallel with ranged `bytes=0-0` preview checks and clear warnings when an addon requires BitChord app verification (no spoofing or auth bypasses).
- **Source diagnostics:** "Why this source?" now lists each sub-source tried (`netease`, `tidal`, `qqmusic`) with elapsed time and outcome reasons.

## 17.0.0

- **Lossless and audio accuracy:** Lossless FLAC 1.2.8 parses raw audio header bytes instead of UTF-8 text, accepts `audio/x-flac`, matches Greek, Hebrew, Arabic, Thai and accented Latin titles, verifies Amazon candidate metadata before selection, degrades `HI_RES_LOSSLESS` on Tidal `403`, and cools down failed Tidal token refreshes. Bit-perfect USB playback skips unnecessary 16-bit probes on high-resolution tracks, synchronizes DAC selection safely, and skips broken Samsung FLAC hardware decoders.
- **Audio smoothness:** Equalizer, loudness, spatial, crossfeed and vocal fade filters use sample-rate-correct smoothing and guard against invalid samples. AutoMix aligns stretch limits to documented ranges and supports 24-bit and 32-bit PCM decoding.
- **Security and reliability:** Download storage encryption fails closed on transient keystore errors, DASH remuxing and live playback enforce strict HTTPS, XML, segment and size limits, updates pin assets strictly to the configured repository, extension MPD host checks use a hardened XML parser, extension HTTP/random helpers are safer, handoff pairing throttles repeated wrong codes, and the local pass server limits unauthenticated headers and timeouts.
- **Offline, caching and scrobbling:** Active and upcoming extension streams are protected from cache pruning, downloads yield while local playback buffers, embedded cover art in local files is supported, downloads enforce a size cap, Last.fm stops permanently ignored items from blocking the queue, and longer lyric lookups get extra time to respond.
- **Immersive UI and accessibility:** Light Mode contrast and theme polarity are fixed across tabs, rows, dialogs, lyric skeletons and links. TalkBack roles and double-announcement fixes, 48 dp touch targets, dynamic cover decode sizes, and neutral-artwork palette protection improve comfort and clarity.

## 16.2.3

- **Your originals:** Open a local lossless file directly from Immersive Local Files without scanning your library. FLAC-only remains strict. The quality sheet and diagnostics use the current decoder input and report encoded FLAC/ALAC depth when available; provider claims do not activate the lossless indicator.

## 16.2.2

- **Cold startup:** Launcher housekeeping no longer holds up launch, and Welcome and TV avoid phone-only setup reads.
- **Spotless 13 look:** Full Bleed now works with the 13.0.1 look. Choose it under Settings → Display → Player style. Original still keeps the 13.0.1 player's mesh.
- **Startup:** Use Settings → Display → Startup logo animation to skip the Spotless animation on launch. It stays on unless you turn it off. Android’s own startup screen is unchanged.
- **Legacy Home:** Fewer animations overlap while the 13.0.1 feed appears. The layout and scrolling controls stay the same.

## 16.2.0

- **Record Shop:** Open Marketplace directly from Settings. Browse layouts, tweaks, listening tools and the bundled Nord, Catppuccin and Rosé Pine themes. Preview, apply, undo or restore your look in the Fitting Room. Installed separates disabling a package from removing it. New labels may fall back to English.
- **Queue customization:** Text-first Queue removes the artwork column to leave more room for titles. Manual Queue Count shows how many tracks you added. Queue Time and Queue Duplicates are read-only. These tools do not reorder the queue or change playback.
- **Offline by design:** The reviewed packages ship with Spotless. No network catalog, creator uploads or third-party scripts are required.

## 16.1.1

- **Marketplace:** Find Discover under Settings → Extensions. Preview Nord, Catppuccin and Rosé Pine before applying; undo a change or restore your default look. These curated palettes are bundled and work offline. Marketplace copy is translated for 11 Android locale variants and falls back to English elsewhere.
- **Queue Time:** Turn on this optional tool from Discover to see remaining durations for tracks with known lengths. It never edits your queue.

## 16.0.1

- **Landscape player:** Full Bleed Now Playing has a cinematic landscape layout with one centered square sleeve, an artwork-colored backdrop, and readable lyrics beside the transport. Play/Pause, Previous, Next and output controls remain available when Lyrics or Queue is open.
- **Spotify backup:** If FLAC cannot start and Spotify is eligible, playback continues after a 10-second countdown. Choose Stay paused to cancel. Later tracks still try FLAC first, and FLAC-only never switches.
- **Artist pages:** The artist photo reaches behind the name and playback buttons before blending into Latest release. Shuffle and Follow pick up the photo tint; Solid mode keeps an opaque surface.
- **Scrolling and lyrics:** Interrupting a return-to-top animation no longer breaks later tab taps in Classic Home, Library or Search. Scrolling honors Reduce Motion, and Karaoke reuses highlight calculations while drawing synced lyrics.
- **Network playback:** Overlapping DASH playback, warmup and seeking share the same segment index. Abandoned seeks stop reading sooner on servers that ignore byte ranges.

## 16.0.0

- **Offline downloads:** A temporary storage failure no longer empties the saved index. Settings → Storage can recheck access and leave unrecognized files recoverable.
- **Playback:** Keep the Spotify backup choice available without changing FLAC-only. Downloaded queues preserve repeated songs and which copy you selected.
- **Liked Songs:** Readable filters and Play controls in Light appearance, better fit for large text, and selections kept through screen recreation.
- **Settings:** Safer portable backups, clearer settings search and listening history controls. The update screen explains the smaller transfer and any full-APK fallback.

## 15.0.15

- **Liked Songs:** Recently liked covers glide in two rows, with a tighter layout and Underline filters directly below Play. Cover motion pauses off-screen, with Reduce Motion or Battery Saver, or when you tap Pause.
- **Real library filters:** Browse recently liked songs, downloads, your tags, artist credits, albums, known release years, song lengths, explicit tracks and listening on this device. Combine choices or tap All to reset. Play and Shuffle use the matching songs when filters are on. Options depend on available data; Spotify’s mood labels are not supplied.

## 15.0.14

- **Smaller update downloads:** After this update, Spotless can download a compressed copy or only what changed when an update supports it. This saves download data, not installed storage. The full APK is still available.

## 15.0.13

- **Lyrics and Queue glass:** The small buttons now use the same album tint as Favorite and More instead of turning black. Selected buttons still stand out.

## 15.0.12

- **Aperture Home:** The title, actions and Glass Rail filters can sit higher together in fullscreen on supported centered-camera layouts. The original spacing stays the same, and other layouts keep the existing safe position.
- **Album and playlist glass:** The mini-player and bottom bar keep picking up the page colour near the end of a collection.
- **Bottom navigation:** The Home and Library pill and the separate Search button line up with the mini-player’s outside edges. The original Home, Library and Search icons are larger.

## 15.0.11

- **Aperture Home:** The actual cover now extends behind the Home title and filters to the top edge, with a soft fade to keep controls readable.
- **Fluid Motion and Back:** Artwork and controls arrive earlier when opening Now Playing. Repeated Back presses no longer leave the page underneath a closing player. Settings search clears the same way with toolbar Up or Android Back, and nested Settings follows predictive Back. Reduce Motion removes predictive sliding.
- **Scrolling:** Lists, collection artwork and headers do less repeat work without changing how flings stop or reverse.
- **Liquid Glass:** Settings → Display now has a default-on Liquid Glass switch. Off restores the previous Glass finish; Frosted and Solid remain separate choices.
- **Diagnostics:** Frame reports distinguish player opens and closes from time spent in the Queue or Lyrics.

## 15.0.10

- **Lossless recovery:** Try one short retry after a quick temporary FLAC failure. A temporary outage no longer counts as an unavailable song when automatically skipping tracks.
- **Fluid Motion:** Now Playing lands at the current mini-player after a drag or Back. Scrolling does less repeat work while preserving the live glass.
- **Aperture Home:** The cover colors flow behind the Home title and filters without a hard edge, even on very bright sleeves.
- **Haptics:** Choose Off, Subtle or Crisp under Settings → Display → Haptic feedback. Touch feedback follows actions such as player gestures, queue changes and likes, and respects Android’s vibration settings.

## 15.0.9

- **Keep the queue playing:** After you approve Spotify as a backup, each new track still tries lossless first and can fall back to Spotify without another prompt during the listening session. Your saved quality setting stays the same, and FLAC-only still never falls back to Spotify.

## 15.0.8

- **Studio layout:** Try the bright Home, charcoal mini-player and record-sleeve Now Playing as one experiment under Settings → Display. It's off by default.
- **Your previous look stays saved:** Turn Studio off to return to your existing Home and player choices. Studio does not change your library, audio source, queue or downloads.

## 15.0.7

- **Spotless 13 look:** Bring back the original 13.0.1 Home, player, album and playlist layouts, plus the original large-screen navigation, with one switch under Display. The current look remains the default.
- **Your settings stay put:** Turn the switch off to return to your saved layout and player. This update changes the appearance, not your library, downloads or playback.

## 15.0.6

- **Mini-player:** With Fluid Motion on, the artwork expands into Full Bleed Now Playing and folds back into the bar without a blank handoff. Pull slowly, reverse mid-gesture, or press Back.
- **Navigation:** Fixed duplicate Settings pages, quick tab switches, and scroll position when returning to Home.
- **Lyrics and Queue:** Fixed interrupted pane transitions and Back while selecting songs. Lyric emphasis respects Android’s Remove animations setting without changing lyric timing.
- **Compact layouts:** Improved player controls and large text on narrow screens. Liked Songs now has a cover fallback when its image is unavailable offline.
- **Feedback:** Fixed slow dismiss swipes, double-tapped Undo or Retry, and the Offline banner disappearing when the connection changes again.

## 15.0.5

- **Original Home:** The Previous Home switch now restores the original 13.0.1 greeting, full two-column shortcuts and large lead carousel. Turn it off to return to your selected layout.

## 15.0.4

- **What’s new:** See changes grouped by release, including versions you skipped. Install the latest update in one download, as before.

## 15.0.3

- **Fluid Motion:** An optional Display setting makes navigation, Home scrolling, the player and everyday interactions flow more smoothly. Off by default; respects Android’s Remove animations setting.

## 15.0.2

- **Home layout:** A switch in Settings → Display brings back the previous Home layout. Turn it off to return to the layout you were using.

## 15.0.1

- **Aperture:** Album colours now bleed softly behind the glass header and blend into the sharp cover, without the dark strip between them.
- **Recommendations:** The “More like this” heading, titles, and artist names stay readable on light and dark album and playlist backgrounds.

## 15.0.0

- **Aperture:** Sharp cover art starts below the glass header, with a soft album-color wash behind it. The navbar and mini-player keep their existing look.
- **Scrolling and gestures:** Reordering uses the same speed at different refresh rates. The fast scrollbar reaches both ends, and interrupted drags and tab reselects recover without jumping.
- **Library and Search:** Liked Songs refresh no longer adds duplicate observers. Large playlist sorting and Find run off the main UI thread. Search suggestions no longer push the result rows down, and Liked Songs artwork responds to the next tap.
- **Player and queue:** Scrubbing and queue selection follow the exact track occurrence, including repeated songs. Hidden Canvas clips stop requesting work, synced lyrics respect manual scrolling, and karaoke no longer fails on a vocal sample outside the scoring window.
- **Startup and rendering:** Welcome and the Home intro prepare artwork without blocking composition. Energy Saver and refresh-rate preferences use one setting path, and glass avoids redundant work when a surface is hidden or solid.
- **Downloads and artwork:** Durable download edits move off the UI thread, bulk removal updates the index once, and higher-quality artwork can return early when no other verified candidate can beat it. The audio extension stays at 1.2.7.

## 14.1.9

- **Home top bar:** Scroll down to tuck the top bar away, then pull down to bring it back. On by default for all top-bar styles. To pin it, turn off **Hide top bar on scroll** under Settings → Display and language → Home screen. Reduce Motion keeps it pinned.
- **About:** Open **What’s new** to read release notes for your installed version, even offline. **Check for updates** stays separate.

## 14.1.8

- **Smooth transitions:** In Settings → Playback, one switch replaces the separate AutoMix and crossfade controls. Compatible songs blend without skipping the first note or changing tempo. Spotify streams stay unmixed.
- **FLAC recovery:** If a FLAC stream can’t start and Spotify is available, tap **Play on Spotify** for just that song. Your source settings stay the same. In **FLAC only**, Spotless never switches to Spotify.

## 14.1.7

- **Five new Home layouts:** In Settings → Display → Home screen → Home layout, choose Aperture, Record Desk, Rewind, Prism or Listening Room. Current is still the default. If you used the pre-14 Home, it stays selected as Previous.
- **Home top bar:** Choose Glass Rail, Underline or Single Row under Settings → Display → Home screen → Top bar. It works independently of your layout. Current is the default. The mini-player and bottom navigation keep their existing design.
- **Full screen:** Immersive now hides the phone’s status bar by default. Swipe down from the top to reveal it temporarily, or turn off Full screen in Settings → Display to keep it visible.
- **Playlist and album titles:** Long names wrap in the full header and scroll between the controls in the compact header. With Reduce Motion, titles stay still.
- **About → Open-source notices:** Read credits and licences offline or open the source code for this version.
- **In-app update:** Update from 14.1.6 without reinstalling. No changes to mixing, audio sources or FLAC playback. The optional Lossless FLAC extension stays at 1.2.7.

## 14.1.6

- **Extensions:** Update a recognized official Lossless FLAC file install from the app without downloading or selecting a ZIP. Unknown builds stay user-managed.

- **Diagnostics:** Reports put playback first, distinguish lookup, stream opening and decoder output, and show per-provider results for Lossless FLAC 1.2.7.

- **In-app update:** No reinstall needed. After updating Spotless, open Settings → Playback → Sources → Lossless FLAC to update the extension separately. These changes do not add new audio sources.

## 14.1.5

- **Updater:** In Immersive, the Version/About sheet opens the same Liquid Glass update popup as the main app. Review the full release notes before choosing to install; the old dark update card is gone from About.

## 14.1.4

- **Offline library:** A failed playlist refresh no longer deletes saved tracks. Library and Liked Songs keep loading beyond pages containing an unavailable item.
- **Playback:** Pause, queue edits and new playback choices take priority over late replies. FLAC-only recovery and restored queues respect the selected source policy.
- **Lossless FLAC 1.2.6:** More careful recording and edition matching, checks additional exact candidates when an earlier offer is lossy, and rejects expired stream links. Install the verified optional extension update in Settings → Playback → Sources. No service or catalogue was added.
- **Full Bleed:** An unboxed ribbon or Spotify badge shows the current verified source between the player clocks. Tap it for quality and output details. The rest of the player and mini-player stay the same.
- **Updater:** Hide the download and keep listening. Verified resumable downloads can pause and resume. Installation still needs confirmation.
- **Network:** Offline rules apply before connection checks. A Spotify or network transition no longer makes every independent source look offline.
- **Library UI:** Releasing a drag without moving anything keeps the current sort. Grid view restores the More menu and bases its columns on the space left in the window.
- **Account data:** Library search indexes are separated by account. The first verified sync rebuilds older shared index data without removing downloaded audio.
- **Radio:** A station that cannot start shows an error instead of ignoring the tap. If the directory cannot load, retry from Live Radio.
- **In-app update:** Same app ID and signing key as 14.1.3. No reinstall needed.

## 14.1.3

- **Sharper player covers:** Apple, Deezer and MusicBrainz artwork lookups run together. Spotless chooses the largest matching cover it can check, with the original artwork as an immediate fallback.
- **FLAC playback compatibility:** Use standard 16-bit output on Galaxy S24 FE (SM-S721B) on Android 17 to address fast or distorted audio. It keeps FLAC as the source and works with Skip silences off. Other phones can opt in under Playback → Equalizer.
- **AutoMix:** Turning AutoMix off during a transition ends the mix and restores the selected speed and normal pitch.
- **In-app update:** Same app ID and signing key as 14.1.2. No reinstall needed.

## 14.1.2

- **Glass update popup:** Future update prompts show release notes in a glass sheet with Cal Sans, the download size when known, and real download progress.
- **FLAC-only queue:** Turn on Skip unavailable tracks in Settings → Playback → FLAC only to skip up to two queued songs in a row that fail to start. It’s off by default and never switches to Spotify.
- **In-app update:** Same app ID and signing key as 14.1.1. No reinstall needed.

## 14.1.1

- **Lossless FLAC 1.2.5:** Playback → Sources offers the verified newer extension and leaves your source order alone. Track matching keeps Tamil and Hindi text intact, and the extension reports the FLAC format it can verify rather than guessing from bitrate. Update the extension separately in Sources (or install the 1.2.5 ZIP from file if it was sideloaded). This improves lookup; it does not add a catalog or guarantee a stream for every song.
- **Playback:** A delayed Spotify retry no longer replays the old track after you pause, skip, or choose another song. Spotify fallback respects your current streaming quality. When online, FLAC only can look beyond a saved lossy copy rather than stopping on it; it never starts Spotify. Repeated tracks are kept in extension queues and saved queue previews. A late radio reconnect no longer replaces the station you just chose.
- **Library and Home:** Library search comes into view when you tap Search, says when nothing matches, and keeps your library intact. Liked Songs stays in the music shortcuts. The logo, navbar, mini-player, and Liked Songs artwork layout are unchanged.
- **Player:** Sound quality stays reachable while a source is loading in Full Bleed and Original. USB settings distinguish a requested mode from verified output. Lyrics keep their scroll position when the same song’s text is refreshed.
- **In-app update:** Same app ID and signing key as 14.1.0. No reinstall needed.

## 14.1.0

- **Hi-Res stays Hi-Res:** 24-bit FLAC and WAV songs play with every bit kept, instead of being cut to 16 bits, and the equalizer, loudness, AutoMix, the vocal fader, crossfeed and spatial still work on them. While Skip silences is on, songs play as before.
- **One kind of message:** In the Immersive look, messages like Added to queue or Couldn't play this song appear as one glass card above the player instead of system toasts. A message is not repeated, errors come first, TalkBack reads them, and Undo sits on the card. Swipe down to dismiss.
- **Predictive back:** On Android 13 and later, the back swipe previews where it goes. The Immersive player sinks toward the mini player as you swipe and springs back if you change your mind, pages slide back as you swipe, and going home shows the home screen behind the app.
- **Faster network:** The app's own requests (updates, lyrics notes, radio, scrobbling, music videos, covers in the notification) share one set of warm connections instead of each opening its own, and small answers like the release list and radio directory are kept on disk for a quick reload.
- **Bit-perfect USB:** On Android 14 and later, a new switch in Settings > Playback sends songs from your files, downloads and extensions to a USB DAC exactly as the file holds them, past Android's mixer, whenever every effect is off and the DAC takes the song's format. The row says what it is doing, and warns that the DAC then sets the volume.
- **Lossless badge:** The Immersive player shows Lossless, Hi-Res or Bit-perfect beside the title when every bit of the file reaches the output. A tap shows the file, how the player decodes it and where it goes.
- **In-app update:** Same app ID and signing key as 14.0.7; no reinstall needed.

## 14.0.7

- **Artist pages:** The Liked Songs row is hidden by default. Restore it under Settings → Display → Artist pages. Your main Liked Songs library and player controls are unchanged.
- **FLAC lookup:** Fixed a probe that could reject valid FLAC if a server sent more than the requested sample. The optional Lossless FLAC 1.2.4 extension allows more time for foreground catalog lookups, skips lossy-only sources in strict mode, and reports more specific lookup failures. Install its ZIP from this release in Settings → Extensions → Install from file. No new catalog is included; live FLAC for individual songs remains unverified.
- **In-app update:** Same app ID and signing key as 14.0.6; no reinstall needed.

## 14.0.6

- **Lossless reliability:** Background lookups no longer put the FLAC source in cooldown after short timeouts. The player distinguishes an unverified result from a network failure or a confirmed miss, still honors a provider’s rate limits, and keeps quick repeat taps from restarting a lookup.
- **FLAC only:** An optional switch in Settings → Playback. Never falls back to Spotify for music, retries one early connection failure, and rejects a selected audio format that isn’t FLAC. A recording still needs a source that can provide playable FLAC. No new streaming catalog is included.
- **In-app update:** Installs over 14.0.5 with the same app ID and signing key. The Liked Songs design is unchanged.

## 14.0.5

- **Liked Songs:** The regular playlist layout on a near-black background. Up to three covers from your liked albums fan out on entry. Tap or swipe the stack to bring another cover forward without changing playback. Motion follows Android accessibility settings.
- **In-app update:** Same app ID and signing key as 14.0.4. No reinstall needed.

## 14.0.4

- **Previous Home layout:** Opt in under Settings → Display → Home screen. It restores the original greeting, full-width Continue Listening hero, and shortcut grid. The current Home remains the default, and the navbar and mini-player are unchanged.
- **In-app update:** Keeps the same app ID and signing key as Spotless 14.0.3.

## 14.0.3

- **In-app updater:** See when Spotless is connecting, how much has downloaded, and when the file is being verified. Interrupted downloads can resume when the server supports it. The APK's checksum and signing certificate are still checked before installation.
- **Playlist and album menus:** The top-right More and Sort menus match the page's colors and Spotless controls. Download now has a labelled row.
- **In-app update:** Installs over Spotless 14.0.2 without changing the app ID or signing key.

## 14.0.2

- **Automatic cover colors:** Immersive album and playlist pages derive a palette from their own cover. Color carries into the tracklist, text adapts on pale artwork, and monochrome covers stay neutral.
- **Tracklists:** Larger song titles, more breathing room, bigger playlist thumbnails, and an easier-to-tap More button. The hero layout, navbar and mini player are unchanged.
- **In-app update:** Installs over Spotless 14.0.1 without changing the app ID or signing key.

## 14.0.1

- **Albums and playlists:** Edge-to-edge artwork in the dark phone layout, a compact inset cover in light or wide layouts, and tracklists tinted by the cover. Play, Shuffle and Save have larger touch targets. Find, sort and other playlist actions are under More.
- **Spotless font:** Select Spotless in Display → Font to use Cal Sans for headings and Plus Jakarta Sans for body text and controls.
- **Player:** Queue and Lyrics respond to slow vertical swipes without closing the player.
- **In-app update:** Installs over Spotless 14.0.0 without changing the app ID or signing key.

## 14.0.0

- **Immersive Home:** Spotless green, Cal Sans for titles, Plus Jakarta Sans for smaller text, a quick shortcut rail, tall Front Row artwork, and a dedicated album shelf. The original mini player and bottom navigation are unchanged.
- **First launch:** Moving artwork, larger glass buttons and a clear Spotify sign-in action. Motion respects the Android accessibility setting.
- **Fresh install:** Spotless 14 uses the Android app ID `app.spotless.music` and signed `Spotless-14.0.0-*.apk` downloads. It installs alongside 13.x, not over it. Sign in again; app-only settings, downloads and installed extensions from the old app stay there.

## 13.6.0

- **Tablets and foldables:** In Immersive, a window 600 dp or wider puts the tabs in a rail on the left edge. From 840 dp, while a song is loaded, the queue and the mini player sit in a pane beside the page. The back swipe now pulls the player down with your finger before it closes, on Android versions that show predictive back.
- **One Transparency setting:** Display has one choice, Glass, Frosted or Solid, in place of the separate liquid glass, solid surfaces and glass strength settings.
- **Labs finished:** The Immersive looks that were in Labs are now the standard look: the refreshed glass bars, the fuller player and lyrics, colour-washed album and artist pages, and the springy tab bar. The Labs page is gone, and Bouncy motion now sits in Display.
- **Seek bar:** The player's seek bar doubles in height under your thumb and its times brighten while you drag. Nothing around it moves.
- **Queue:** Select several songs at once to play next or remove, and reshuffle the queue while shuffle is on.
- **Installing an extension:** In Immersive, the install prompt is a full sheet. It shows who made the extension and how trusted its source is first, lists critical actions as red cards with the author's reason, folds the source and file hash under Details, and keeps Install within reach at the bottom.
- **Clearer words:** Each setting's description is one short sentence, and import or loading failures say what happened in plain words instead of showing technical error text.
- **Offline:** When the phone has no connection, a small Offline pill shows under the top bar, Home starts with your downloads, and songs that need a connection are dimmed and say so.
- **Setup:** A fresh Immersive setup is two steps: pick the look on its live preview, then Ready. Notifications and Bluetooth are asked for the first time a download or a Bluetooth device needs them.
- **Spotless's own colours and names:** In Immersive, Liked Songs has its own pink-to-amber art, and settings say what they do: Spoken introductions, Start mixes at a section change, Bass swap and filters, and Continue from another device.

## 13.5.0

- **Safer updates:** The updater checks each download's SHA-256 against what GitHub reports, and before installing it checks that the APK is Spotless, is newer, and is signed with the same key. Every release also lists a SHA256SUMS.txt.
- **Clear errors:** Playlist, album and podcast pages that fail to load say why in your language and offer Try again, instead of showing technical text.
- **TalkBack:** While the Immersive player is open, TalkBack stays in it instead of reading the page underneath. The player is announced as Now playing.
- **Languages:** The language picker shows how much of the app each language covers. Partly translated languages sit in their own group.
- **Light mode:** Sheets and dialogs opened in the Immersive look use its own text colors, so they stay readable in light mode. Small captions are a little darker so they're easier to read, and long titles fade out at their edge instead of ending in half a letter.
- **Smoother and lighter:** Images use less memory when Android asks for it, the screen runs at its full refresh rate at the current resolution, and Canvas videos stop decoding in the background. Press effects cost less on every tap. Unused libraries were removed, so the app is smaller.
- **About:** Shows that Spotless is based on Myspoti, its GPL-3.0 licence and a link to the source.
- **Simpler settings:** Settings opens on the essentials. Turn on Show every setting at the bottom to see the rest, and search still finds every setting. Experiments like liquid glass moved to a Labs page under App.
- **When the web player breaks:** If Spotify changes its web player and playback can't start, a notice says so and offers Retry, instead of a silent spinner.
- **Downloads:** When Android ends the app's background download time, downloads pause with a notice instead of crashing, and carry on when you open the app.
- **Extensions:** Player commands from extensions wait their turn behind your own taps, so they no longer cross each other.
- **Faster pages:** Spotify responses are read off the main thread, so pages scroll and open more smoothly while loading.

## 13.0.1

- **Original look restored:** Spotless keeps its new name and brings back the original MySpoti icon and intro. The handwritten M, launch motion, launcher colors, notification icon and TV banner match 12.1.4. Playback and settings are unchanged.

## 13.0.0

- **MySpoti is now Spotless:** The app name, in-app branding, launcher icon and opening animation changed. Playback and extensions are unchanged. Installing over 12.1.4 keeps your data, and the APK names keep their prefix so older versions find the update.

## 12.1.4

- Add an experimental, off-by-default parallel FLAC lookup in Immersive Playback settings. It uses the configured providers and does not treat an unverified result as a catalog miss.
- Clarify diagnostics when no source has been verified. Update Lossless FLAC to 1.2.3 from Playback → Sources.

## 12.1.3

- **Player artwork:** High-resolution artwork has to match the release, not just the recording. Older cached compilation covers are no longer used.
- **Lossless FLAC:** With Prefer playable FLAC on, a slow or inconclusive source no longer silently hands a song to Spotify. A confirmed miss or an explicitly reported lack of FLAC still allows a fallback.
- **Lossless FLAC source:** The first-party extension update repairs the moved catalog address and gives manual or opted-in FLAC lookups more time. Go to Settings → Playback → Sources to apply the extension update.

## 12.1.2

- **Immersive intro:** A normal fresh open now shows the full signature and zoom into Home even if Home is already cached. The intro is tap-dismissible and still respects reduced motion.
- **Branding:** Restored the previous flat green launcher, splash and About logo. The optional MySpoti Green theme accent is unchanged.
- **Lossless playback:** Give a FLAC stream one fresh try after a connection interruption before moving to a fallback, and preserve the reason a lookup failed.

## 12.1.1

- **Immersive launch:** The MySpoti signature draws over emerald glass, then expands and fades into the real Home screen. Fast starts, warm resumes, deep links, Battery Saver and reduced-motion settings bypass the intro when appropriate.
- **Branding:** The approved Liquid Glass icon is used for the launcher, welcome screen and About. Choose **MySpoti Green** in the Immersive accent picker without changing your current theme.
- **Radio:** Fixed a crash when starting a station. Popular stations still have a fallback when the directory is offline; artist lookups explain a missing match instead of silently playing another station.
- **Profile menu:** Removed the recap, year deck, recents, extensions and support shortcuts. Extension controls remain in Settings.

## 12.1.0

- **Full Bleed player:** A softer artwork fade carries more of the cover’s colors through the title and controls, with a more compact layout and double-triangle skip icons.
- **Playback source:** The Spotify or lossless source caption now sits between the timestamps below the scrubber. The seek bar’s thickness and playback behavior are unchanged.
- **Queue:** Shuffle and repeat live inside the Full Bleed Queue. Lyrics, audio output, and Queue remain accessible from the player.
- **About:** Removed the Discord and Source code rows and fundraising prompts. The version and updater remain.

## 12.0.5

- **Home Glass:** The category bar and selected pill now have fully rounded ends and use the same glass treatment as the bottom navigation and mini-player.
- **Category labels:** Audiobooks and other long labels fit with more room at the edges. On narrow screens or with larger text, the chips wrap instead of clipping.

## 12.0.4

- **Home Glass:** The selected category uses fully rounded ends. Short labels like All have a slightly wider pill, without making the bar taller.
- **Cal Sans:** Bundles the full official font, with separate optical sizes for small labels and larger headings. Select it in Settings → Display → App font. The default font stays the same.

## 12.0.3

- **Home Glass:** Optional artwork-tinted glass for the Immersive Home screen. To try it, turn on Immersive Edition and then Home Glass in Settings → Display. Off by default.
- **Volume:** Loudness normalization for FLAC, downloads, and local music is now off after updating. To opt back in, open Settings → Playback → Equalizer → Same level for every song. Spotify playback and your EQ settings are unchanged.

## 12.0.2

- **MySpoti branding:** New green and black icon and MySpoti name. Existing installations can update in place.
- **Immersive lyrics:** The active line follows playback more closely, including after seeks or timing corrections. Lyrics matching now avoids using synced timings from a different recording when it can distinguish the versions.

## 12.0.1

- **Lossless FLAC:** A normal replay no longer skips a source that just worked. Temporary lookup failures are not remembered as proof a recording is absent. Spotify remains the fallback when the preferred lossless source cannot play.
- **Manual source switching:** The picker distinguishes a timeout, an unavailable source, a confirmed no-match and a result that does not offer FLAC. An in-progress lookup does not take over after you change tracks or sources.
- **Extension update:** After updating Sonnet, open **Settings → Playback → Sources → Lossless FLAC → Update** if offered. This updates the extension in place using the usual approval prompt.

## 12.0.0

- **Immersive Edition:** Turn on **Settings → Display → Immersive Edition** for artwork-led Home, Continue Listening when a session is available, album covers that move from Home into the album page, focused listening lyrics, and a queue laid out like a setlist. The existing look stays the default.
- **Tab motion:** **Settings → Display → Spring tab transitions** adds an optional directional page slide while keeping the bottom tab pill's motion. System Reduce Motion still takes precedence.
- **Lyrics:** Word by word now tries the next timing result when an earlier one only has lines or does not match. Real word durations fill across the letters; start-only sources light each word on cue. Line-only sources still highlight the whole line.
- **Full Bleed:** Near-black cover artwork now fades into matching dark frost instead of a charcoal band. Colorful covers keep the existing treatment.
- **Home and startup:** Same-name albums and playlists no longer collapse if their IDs differ. Optional Library warming waits until Home is usable and runs only under suitable power and network conditions. Added separate measurements for the first frame and usable Home.

## 11.1.0

- **Optional Immersive glass:** Turn on **Immersive glass refresh** in Settings → Display to match the floating mini-player and navigation on Home, Search, and Library, with lighter Home album shelves. In portrait Full Bleed, the sharp artwork extends farther down and fades closer to the song title. Off by default. Classic is unchanged.
- **Home:** Isolate playback badge updates so other cards don't have to recompose, and warm album and playlist shortcuts by their actual IDs even when two titles look the same.
- **Performance verification:** Add repeatable launch and Home-scroll measurement tools, with a separate physical-device protocol for weak connections and screen-off battery.

## 11.0.0

- **Playback recovery:** FLAC-first retries keep each stream's cached bytes separate. Spotify fallback waits for the play command to go out before timing it. Pause can cancel a pending start, and a skip or pause cancels stale next-track work.
- **Queue:** Less work for long queues when playback state changes. Save queue changes without encoding the whole queue on the UI thread. Immersive queue actions now work without swipes, and Clear Queue asks first.
- **Immersive player:** Vertical swipes no longer adjust seek or volume. Playback and panel controls are easier to use with accessibility tools. Lyrics respect reduced motion, and Full Bleed keeps the open panel across layout changes without replacing the frosted artwork.
- **Sound quality:** In Immersive, see what the source reports, what the decoder could verify, and the playback device separately.
- **Speed and network:** Reuse artwork lookups, request covers at the displayed size, cancel stale searches and limit background playlist and audio prefetch. Preserve the existing no-data mode.
- **Background audio:** Keep foreground playback and CPU protections, but request a high-performance Wi-Fi lock only where it can help active Wi-Fi playback.

## 10.5.1

- **Full Bleed:** The sharp cover fades into a frosted background made from the same artwork, so the controls pick up the album's colours instead of sitting on a flat tint.
- **Lyrics and Queue:** The cover and song details collapse into a compact header within the player. Playback controls stay visible and usable while either panel is open.
- **FLAC first:** The setting previously called Strict FLAC tries enabled FLAC sources first, then falls back to Spotify if no usable FLAC is available. Spotify is asked for the highest supported quality for the account when data settings allow it. Mid-track fallback retains the playhead and local queue.

## 10.5.0

- **Full bleed:** The queue slides up from the player and slides back down when dismissed. The Apple-style cover and controls are unchanged.
- **Strict FLAC:** Turn it on under Settings → Playback to stream through a FLAC extension without silently switching to Spotify. If a suitable stream is unavailable, playback stops with a message instead.
- **Playback:** Improved recovery from short interruptions and kept loudness gain steady during a track. When fallback is allowed, it keeps your place.
- **Queue:** Keeps local queue order, manual additions and repeated tracks when restoring. Spotify playback retries no longer turn on shuffle.
- **Performance:** Faster sorting, searching and shuffle-off on large lists; less artwork-cache work during startup and track changes; less redraw work around the player controls.

## 10.4.1

• 🖼️ **Full bleed now shows the player the debug build showed.** The Immersive Full bleed player keeps the Apple cover at the top, full width, about 60% of the page, sharp down to about 78% of its height and fading only in its last 22% into the solid colour sampled from the bottom of the cover, exactly as in the debug screenshot Suven approved, and the words and the controls under it are now the ones from that debug build: the title on one line that scrolls, the star and more in grey circles, the big transport with the 88 dp play button, the volume bar and the lyrics, capsule and queue row at the foot. The small transport and the four circles at the foot that the release showed were never in the debug build, so they are gone. The frosted glass below the cover is gone too: the approved debug shot shows a flat solid below the cover, no blurred texture, so the fade ends at full solid again. Classic is untouched in this release, exactly as it was in 10.4.0. Original is untouched too and stays the default, and a stored Player background of Cover can no longer turn Original into the cover crop variant, since the Settings row that set it is gone.

## 10.4.0

• 🖼️ **The Apple cover now lives under Full bleed.** Picking Settings → Display → Player style → **Full bleed** draws the new Apple Music style player: the sleeve as a full width crop across the top of the page, about 60% of the page, fading into frosted glass below it. The glass is the cover artwork blurred across the whole page with a dark tint over it, so the title, the scrubber, the transport and the buttons sit on soft blurred colour, not on flat paint, and the tint darkens gently toward the bottom so white text stays clear. The cover stays sharp down to about 78% of its height and fades only in its last 22%, just above the title, so there is no visible line at its foot. Paused, the cover stays the same size as playing, with no shrink and no rectangle, and the play and pause change, the panels and the collapse all move smoothly.
• **Original is the old player again, and stays the default.** Player style → **Original** draws the player exactly as it was in 10.3.2, with its card, its mesh background, its pause step back and its dismiss strip. Nothing about the default player changes unless Full bleed is picked.
• **Glass is gone.** Player style is Original and Full bleed only. A phone that had Glass picked falls back to Original.
• ⚙️ **Settings → Display is simpler.** The Player background and Cover colours rows are removed. Player style, Playlist colours in the player, Apple Music style pages and Capsule in the player stay where they were.

## 10.3.2

- 🖼️ **Cover is the reference layout now, not a photo with controls on it.** The artwork is a full-width crop across the top of the player — about 55 % of the page, square-cornered, no card, no shadow — and its foot dissolves into the sleeve's own colours, so the title, the scrubber, the transport and the buttons sit on a clean wash rather than on the picture. That is how Apple Music and Laya draw it: the sleeve fades out as it comes down to the player.
- Both player arrangements follow the same rule (the Original player and the Apple/full-bleed one), and the podcast players drop their card too.

## 10.3.1

- 🩹 **Cover works in every player style now.** 10.3.0 hid the sleeve card only in the Apple/full-bleed arrangement, so on the **Original** player — the default — nothing looked different: the card stayed, the artwork doubled behind it, and the setting read as broken. The card is now left out (its room kept, so the words and the transport do not move) in the Original player and in both podcast players, and the light appearance's white wash no longer erases the sleeve.
- The Cover ground is drawn where a player already draws the sleeve as its page, and skipped where the card is the page.

## 10.3.0

- 🖼️ **Cover is the full-bleed page now, the way Laya draws it.** Picking Settings → Display → Player background → **Cover** leaves the sleeve card out entirely: the artwork itself runs to every edge of the screen, sharp, and the words, the scrubber and the transport sit on its lower third over a gradient that goes to near-black under them. Nothing about the player's own layout, controls, order or sizes changes — the same credits row, the same scrubber, the same transport, the same foot buttons, in the same places; only the ground under them is the sleeve instead of a field of its colours.
- The ground's scrim is a four-stop gradient for Cover (0.16 at the top, 0.26 at 42%, 0.62 at 70%, 0.88 at the foot) rather than a uniform wash, so the artwork stays readable over its top half and the type over it stays legible at the bottom.
- Mesh, Artwork and Both are untouched, and Mesh is still the default.

## 10.2.0

- 🖼️ **A fourth player background: Cover.** Settings → Display → Player background gains **Cover** — the artwork sharp and edge to edge across the page, the way a full-bleed player shows it, with a heavier scrim than the soft ground carries so white words never land on a white sleeve. It crossfades between tracks like the other grounds and decodes at 1024 px, so a 10000 px master is never pulled in whole to be a background.
- The three earlier grounds are unchanged and Mesh is still the default, so nothing about the player changes unless Cover is picked.

## 10.1.0

- 🎨 **The player's background is yours to choose.** Settings → Display, under Player style, three controls — the app's own field stays the default, so nothing changes until you pick something.
  - **Player background:** **Mesh** (the four-colour field the app has always drawn), **Artwork** (the cover itself, decoded at 96 px and drawn across the page — soft by construction, so the ground keeps the sleeve's own light instead of four averages of it, and no GPU blur is needed on any Android version), or **Artwork + mesh** (the field laid over that ground).
  - **Cover colours:** **Swatches** (the four most telling colours of the cover, as before) or **Layout** (the same four read as the cover's corners, so each blob starts in the part of the picture its colour actually comes from and the field keeps the composition of the artwork).
  - **Playlist colours in the player:** mixes a quarter of the colours of the page you played from into the field, so a playlist has an identity in the player rather than only the sleeve of whatever is playing. Off by default, read once per context from the page cache and kept for four.
- The artwork ground crossfades with the track, carries the same scrim the mesh does (text contrast is unchanged), and the mesh keeps its eight-second settle — continuous drift is the most expensive thing you can leave running on a screen that stays open for an hour.

## 10.0.0

The version where the app stops doing work nobody can see. No screen was restyled: every change below
removes a computation, an allocation, a wake-up or a write that happened for nothing.

**Frames**
- 🔁 **Two swipe gestures stopped recomposing their row at pointer rate.** The swipe-to-remove strip and the queue row's own strip read their animated offset in composition, so a finger on a row re-ran that row at 120–240 Hz and inserted the strip's whole subtree on the first pixel of travel. Both read a derived boolean now, and the row's ground is painted in a draw pass, so a drag over a row invalidates drawing only.
- 🎨 **Brushes and masks are built once, not every frame:** the pulse visualiser's fourteen gradients (and fourteen colour copies) per frame, the lyrics fade mask, and a two-element list allocated on every draw of the artist's play button.
- 🕰️ **The player's clocks stopped formatting strings fifteen times a second.** The timeline derived a formatted pair on every tick for a pair that changes once a second; it derives two numbers now, and formats on the second. The speed note and the output glyph stopped reading an animated tint and an animated volume in the scrubber's own scope, where they recomposed the bar and both clocks on every frame of a fade or a drag.
- 🥁 **The DJ disc's pulse no longer animates 1 → 1 forever.** With the DJ silent it was an infinite transition between two identical values, holding the frame clock at every vsync for as long as the player was open.

**Lists**
- 🔎 **Search results, artist rows and playlist rows follow only their own answer.** Each row derived "is this the playing song" from the player state in composition, so one track change recomposed every visible row; in the playlist, the hidden-song check re-ran for every row on every hide. All per row and derived now.
- 📄 **The artist page's release filter is remembered** instead of re-lowercasing every release type up to twice per element on every chip tap.

**Memory**
- 🖼️ **The year deck's cover cache is bounded.** It was a process-wide map of 1000 px Bitmaps (4 MB each) that kept every cover of every deck ever opened — tens of megabytes after a few minutes of browsing. It holds twelve now, which is a deck's pages and a neighbour, so nothing re-fetches within a deck.
- 📚 **The library index no longer copies itself once per changed row.** Marking play counts and download marks rebuilt the whole map for each row it touched — a gigabyte of map churn on the first launch after a week of listening at ten thousand rows. One copy, only if anything changed.

**Battery**
- 🔇 **Show mode's analyser stands down when nobody is looking.** With the phone in a pocket and beat haptics off, nothing reads the pulse, so the FFTs (a hundred a second) and the tempo fit are paused; the recorder keeps filling the ring, so the first frame back is live.
- 🧩 **Writes left the frame thread:** the sleeve-lookup cache built its whole JSON document on the caller's thread (a screen's `LaunchedEffect`), messages, phone playlists and downloaded-list bookkeeping fsynced on the main thread from a tap, and each of them now writes on one background thread in the order the taps happened.

**Files**
- 🗂️ `docs/audit-2026-12-08.md` is the audit these came from: 28 findings at their call sites, the ranked backlog, and the measurement script.

## 9.0.2

- 🧊 **A sheet over the player stopped re-running the glass on every frame.** The material a sheet is made of re-recorded the whole page behind it — colour matrix, blur and the AGSL lens over a full screen — on every draw, because its redraw window was zero. Dragging a finger through a sheet's rows invalidates the draw on every frame of the scroll, so scrolling one over the player paid for a full-screen effect chain per scroll frame, on top of its own rows: reported as "very very laggy" on the song menu. Every glass sampled from the page now keeps its recorded layer until the page itself changes or the surface moves 6 dp (the window bars already had), which is invisible under a blur.
- ⏸️ **The page stops animating for the glass while a sheet covers it.** The player's playing bars and seek bar redrew it fifteen times a second, and each of those frames asked every glass on screen to run its effects again. A modal sheet now holds the page: its clocks stop, its recording stops reporting movement, and what is under the scrim is a still frame nobody is watching. Scrolling a sheet over a playing song costs what the same sheet costs over a silent one.

## 9.0.1

The audit release: everything between a finger and a frame, read and fixed. Nothing was restyled.

- 🖼️ **Covers stop paying master prices.** A song whose bigger artwork a catalogue had published drew its *master* URL (up to 10000 px, 1–3 MB) on every surface a list draws — the 72 dp row, the queue line, the 160 px widget, the lock screen — where Glide only ever decoded it back down. Lists now ask the same CDNs for their 640 px copy (Spotify's own ceiling, so nothing is lost against the worst case): a thumbnail is tens of kilobytes instead of megabytes, and the disk cache holds thousands of covers instead of a hundred masters. The player still opens on the master.
- 📜 **The queue is a lazy list.** It was one list item holding every row, so a 100-song "next up" built a hundred rows, a hundred image requests and two gesture detectors each in the frame the sheet opened. Rows are composed as they arrive now; drag-to-reorder, the accent drop line, the edge auto-scroll and swipe-to-remove behave as before.
- 🎚️ **The seek bar answers the finger.** A detent tick every 2% of the track while dragging, a click on release — it was the one direct manipulation in the app with no haptics. Its thickness also stops overshooting: it grew ~16% past the mark under the finger, so the bar was widest where you were trying to aim.
- 📱 **The tab bar answers on touch:** a press shrink and a tick the moment a tab is taken, rather than only once the destination had committed and the pill moved.
- 🧊 **Sheets arrive with a tick**, and a confirm when they are dismissed by a swipe; the modal was the one surface that appeared in silence.
- 👆 **Swipe-to-change-track says when it has armed**, with a tick at the threshold: the capsule never moves under the finger, so the tick is the gesture.
- ⏱️ **Springs where tweens were.** The artwork-into-lyrics travel is a 0.32 s spring rather than a 420 ms tween (the credits, the cover and the lyric list re-measured on every frame of it), player panels crossfade on one 220 ms spec, and "Remove animations" now cuts a page change instead of fading the new page up from the page colour — a visible dip on every navigation for the people who asked for less motion.
- 🏠 **Home draws the feed it already has.** A warm launch paints the cached feed on the first frame and refreshes behind it, instead of showing the skeleton for the length of an IO hop and a JSON decode.
- 🎞️ **The skeleton sweeps as one**, one clock per screen instead of one per placeholder box — about sixty independent animations on Home, each with its own frame callback and phase.
- 🖌️ **A cover's colour can no longer land on the wrong song.** Palette extraction answers only for the cover it was asked about and is cancelled when the song changes, so skipping quickly no longer paints the previous song's tint; it also reads on the application context, so a colour read while a screen closes still reaches the cache for the next one.
- 🎨 **Pause steps back once, softly:** one overshoot of about 2% settling by 380 ms, instead of two wobbles over 570 ms — and it honours "Remove animations", as its own note always claimed.
- ⚡ **Two recomposition leaks closed:** a swipe strip no longer recomposes its row at pointer rate, and a download's progress tick no longer invalidates every other row in flight.
- 📄 **`docs/audit-2026-12-08.md`** — the audit this came from: 28 findings at their call sites, a ranked backlog with effort, the comparison against Spotify and Apple Music as they are this month, and the five-scenario script that turns the next one into numbers instead of estimates.

## 9.0.0

Nine new things, all built on what the app already had on the phone — no account, no cloud, nothing sent anywhere.

- 🔎 **Ask your library.** A page where you ask a question about your own music and it answers offline: "songs by Radiohead", "the one that goes *I'm a creep, I'm a weirdo*", "from 2003 and longer than 6 minutes", "not played in a year", "most played" — and/or combined. It builds an index from your library, play counts, last-played, durations and the lyrics already cached on the phone, matches lyric lines fuzzily (a half-remembered line finds the song, and numbers in it must match exactly), and answers a 5,000-song lyric query in about 150 ms.
- 🩺 **Playlist doctor.** A check-up of your playlists: songs saved twice, the same playlist twice, lists that are the same in another order, songs Spotify no longer plays, empty playlists, playlists untouched for a year, and phone files that are gone — each with one action. Plus **back up every playlist to one JSON file** (or M3U each) and restore from a backup.
- 🎙️ **A DJ between songs.** As a song enters its last seconds it says one line over the music, ducked and picked back up where it was: "here is X, from the album you played straight through last March", "this one has been in your library since 2019 and you have never played it", "three in a row from the same record". Every line comes from data on the phone; Android's own offline voice speaks it. Off / Introductions / Introductions and history.
- 🎉 **Party, properly.** The LAN room now has **votes** (one per guest per song, the queue ordered by votes, ties by who added first), **author chips** on every row, a **six-digit join code and a QR**, a lock, "votes decide" and skip. Nothing is added to your Spotify account.
- ⬇️ **Smart downloads.** Rules instead of a tap: auto-download Liked Songs, your top N of the last 30 days, anything added this week; download only on Wi-Fi, only while charging, only inside a nightly window; and a storage ceiling that evicts least-recently-played first. A status card says what is queued, what failed and why, and what the ceiling dropped.
- 🔒 **The current lyric line on the lock screen** and in the media controls (with the artist kept in the metadata for every client that shows both), and a **4×2 home-screen widget**: artwork, title, transport and the next two songs.
- 🎤 **Karaoke scoring.** With a karaoke track, the mic opens only while the stage is up and the song is playing, and each line is scored for **rhythm** and **pitch** — consistency with the take's own key, said plainly, because the app has no record notes — with a live verdict under the line, a running score, and a shareable end card. Nothing is recorded to disk.
- 🎧 **Sound you can tune to your ears.** **Crossfeed** for headphones (700 Hz head shadow, 270 µs interaural delay, a strength slider), **AutoEq CSV import** (frequency/gain, frequency/gain/Q, and AutoEq's published CSV) alongside the profiles already there, and the **measured loudness** with the gain applied now visible in Stats for nerds.
- 🔁 **Handoff.** Continue what plays on your other phone or the desktop: the phone publishes a resume point over the LAN (track, position, queue, context), the other device pairs with a six-digit code and takes over at the same position, one owner at a time, exactly as Spotify Connect behaves. The desktop client speaks the same protocol.

Everything in 8.1.0 is here too.

## 8.1.0

- 🔤 **The real Inter, weighted like SF Pro.** The Inter bundled in the APK was a 424-glyph subset
  with only `calt`/`locl` — the tabular figures the player's clocks ask for did not exist in it, so
  the clock reflowed on every digit change. It is the full Latin variable cut now (474 glyphs,
  165 KB), keeping `tnum`, `pnum`, `case`, `zero` and the character variants, and its weights are
  remapped onto SF Pro's measured strokes (Inter 390 draws the same stem as SF Regular, 570 as
  Semibold, 685 as Bold) with the optical-size cuts and Apple's tracking table unchanged. Inter is
  the closest open face to SF Pro there is — 0.887 glyph overlap, against 0.81 for Roboto — and
  SF Pro itself cannot be shipped: Apple's licence forbids embedding it in any non-Apple product.
- ☀️ **Light mode's contrast, measured and fixed.** Every screen was rendered in light and each text
  node's ink sampled against the pixels behind it. Fifteen defects were under 4.5:1 and are fixed:
  the hero card's title over its scrim (1.05:1), the profile initial on the accent (2.95), the accent
  used as text on a row or a label (2.92–3.15), white labels on the accent (3.15), the download
  badges' glyphs on white (~1.0), the toggle chips' glyphs and plate, the karaoke's unsung lines and
  second singer, and the Apple play pill on a white wash (1.0). The accent gets an `AccentInk` that
  is deepened in light until it clears 4.5:1 on every plate, and a `OnAccentLabel` that is black in
  light and white in dark; dark resolves to the values it had, and the six dark screenshots are
  byte-identical to before.
- 🎚️ **A seek bar you can see and catch.** 8/12 dp instead of 6/10, the played track at full white
  rather than 92 % of it, the rest of the track at 30 %, corners a half-circle of the bar's height.

## 8.0.0

- ☀️ **A light appearance, dark still the default.** Settings → Display → Appearance: Dark (as it
  always was), Light, or follow the phone. In light the page is near-white, a card is white, the
  ink is near-black, separators are black hairlines and the glass is a white plate — the same
  material, lit the other way. Dark resolves to exactly the values it had, so nothing about the
  look you know changes unless you ask for light. The lyrics and queue panels' ink follows it too.
- 📳 **Real haptics, everywhere a finger lands.** One vocabulary of seventeen events — selection
  ticks on the tab bar and its pill, a press and release on every card and button, a longer buzz on
  a long press, an on/off click for switches and chips, detents when a sheet snaps, a tick per
  percent while scrubbing, a threshold click on a swipe, a thud when a dragged row lands, success
  and error for likes and downloads, and the transport's own light and medium impacts — each with
  the best the phone can do: a composed multi-step effect on Android 11+, a predefined effect on 10,
  a view constant below that. Off / Light / Full in Settings → Display in both looks, silent when
  the system's haptic feedback is off, and nothing fires twice for one gesture.
- 🔍 **Buttons and rows are visible on the AMOLED setting again.** The full-black setting had made
  every raised surface pure black too, so a card, a row or a chip had no plate on the black page.
  The page stays pure black; a surface is the darkest grey that still reads as one.
- 🖋️ **Black on the accent, not white.** The filled button drew white on the accent — 1.92:1 on the
  green accent, under the 4.5:1 body text needs. It draws the accent's own ink now (6.16–10.94:1 on
  every accent), as the explicit badge and the play pill already did.
- 🧪 **A layout check suite that renders the screens.** Twenty-four tests draw the player in all
  three styles at three window shapes, plus Home, Search, Library, Settings, the queue, the lyrics
  panel, a playlist page and an artist page at two sizes, and fail on a control that collapses to
  zero height, lands off the window or goes missing. 7.0.0's broken player fails five of them.
- 📚 Three studies in the repo: this one's predecessors — `docs/research/ui-next-2026-12.md` (28
  ranked items across the surfaces we had never compared) and
  `docs/research/visual-system-2026-12.md` (24 places where the look stops looking like one app).

## 7.1.0

- 🪟 **A Liquid Glass player.** Settings → Display → Player style now has a third choice: the sleeve
  as the whole page, its foot faded, and the words and every control on one plate of the app's
  glass floating over it. The plate is a real glass — the sleeve is recorded for it, so the artwork
  bends, blurs and catches the light through the sheet as the bars do on the pages — with its rim
  and shadow keeping it a thing on the picture rather than a hole in it. In the Classic look, which
  has no glass material, the choice draws the sleeve-as-page player it is built on.
- 🫧 **Bouncier motion.** Presses spring back with a little wobble instead of settling dead, a tap
  on a tab makes the selection pill overshoot and come back, and a sheet's release bounces once.
  Same springs, same durations, a touch less damping — "Remove animations" still holds everything
  still.
- ☁️ **More of the look on the material.** The lyrics panel's karaoke, romanise and translate
  chips and the queue's shuffle and repeat discs were flat translucent circles; they are the app's
  glass now, the same plate as the tab bar, with the lit state as before — one component for all of
  them instead of a copy per screen. The "Edit word timing" pill in the karaoke editor is the
  material too, and every sheet already was.
- 🎧 **Lossless leads, always.** When the app's own lossless source is installed it is asked first
  for every song, ahead of any other source, and the others only answer where it cannot — unless
  you have ordered the sources yourself in Settings → Playback → Sources, which still wins.

## 7.0.1

- 🩹 **The player's layout, back where it was.** 7.0.0 shipped with a broken player: the whole
  controls column collapsed to the bottom edge and the cover shrank to the header's thumbnail, in
  both player styles. The two hairline ticks added at the ends of the seek bar were drawn by a
  canvas that filled all the space offered to it instead of the bar's own height, so the bar took
  the player's remaining height and pushed everything else out. They now take the bar's size and
  nothing more. Found by rendering the player off-device at 411 × 891 and 891 × 411 and reading the
  layout tree, not by eye.
- 🌑 **The AMOLED setting is a full black now, not just a black background.** Cards, rows, chips,
  sheets and the glass body all go to the page's own black, so the whole Immersive look is black
  with hairlines and glass edges — every pixel an OLED panel can switch off. Settings → Display →
  AMOLED Theme, in both looks; the detail line says what it does now.

## 7.0.0

The release where the app stopped spending frames it did not need, and picked up the behaviours it was missing next to Apple Music. Nothing was restyled: every screen you know is the screen you know, drawn once instead of three times.

**Butter**

- 🧈 **Home scrolls without the stutter.** Three things were drawing the whole page every frame: the recording the glass samples, a second recording for Haze that nothing on Android 12 and later reads, and the wash behind the feed, which was then drawn again under a page that already draws it. A scroll now costs one page render instead of three, with the same pixels.
- 🪟 **The glass keeps up with the scroll.** Each plate — floating header, facets bar, tab bar, shortcut tiles, every card — re-ran its colour matrix, blur and AGSL lens on every frame. Glass over the fixed wash behind the feed now keeps its recorded layer until it has moved about 6 dp (half a card's blur, the window the blur already averages over); the bars' glass follows the page at the page's own rate instead of the 5 Hz ticker, so the blur no longer jumps every 200 ms under a 120 Hz scroll.
- 🎞️ **Things that painted by recomposing now just paint:** the welcome glow (60 fps of whole-screen recomposition for a light that only needed a redraw), the TV shimmer and seek bar, the playing bars (which now sit in their own layer instead of re-recording the page 120 times a second), and the player's mesh, which allocates nothing per frame during the eight-second drift after a song change.
- 🖼️ **Covers stop rebuilding their request**, and the app stops reading the root composition for a song change: the playing song is followed as a flow, so skipping no longer recomposes the whole app.
- 📜 **Screens follow one value instead of the whole screen:** lyrics (a line change redrew every visible line), the inbox (marking one read re-sorted and re-grouped all of them), downloads, search, artist, album/playlist, library, local files and podcast pages; the player's tint and the sheets' accent are read where they are painted, not at the top; and the lists that had no keys have them.
- ⚡ **Far fewer wakes with nothing playing.** SponsorBlock's 3 s check runs only while an episode plays; a download queue waiting for Wi-Fi wakes on the network change instead of every 5 s per song (36,000 checks an hour for 50 songs became none); mDNS device search stops while the app is off screen; a paused cast device is polled every 30 s; the playlist prefetch waits for the app to be in front; the media notification is only rebuilt when what it shows changed; the Android 16 lyric live-update wakes at the next line rather than once a second; and the extensions' playback watch sleeps when no extension is listening.
- 🧠 **The data path stopped touching the main thread:** the credits cache, the sleeve-lookup cache and the artwork palette no longer parse JSON or read the disk there, the library index no longer rewrites itself when a re-read changed nothing, downloads no longer re-parse the index per song, per-row lookups stopped allocating, and the artist and Canvas caches are bounded.
- 🏗️ **The baseline profile is honest now.** It carried 53 wildcard rules for classes R8 renames, and none of them ever reached the APK; it lists what R8 keeps, at method level, and says how that was measured.

**Apple Music parity**

- 📻 **Radio is a tab.** A page of your stations, popular stations, stations from the artists in your history and a "Start radio" action, built from the radio module the app already had. The bar now carries Home, Library and Radio in the pill with Search in its circle; when the labels do not fit (a 320 dp phone at a large text size) it keeps the glyphs, each still named for TalkBack, rather than shrinking the type or cutting a word.
- 🎨 **The artwork wash reaches artist pages**, as Apple did in iOS 27: the photo dissolves into a wash of its own colours under the name and the buttons, and the page is back to its background before the first shelf. Album and playlist pages are unchanged to the pixel.
- 🎚️ **Hold previous or next to rewind and fast-forward.** After 400 ms the song winds at ten times, with a haptic tick a second, and lands where you let go; a tap is still a tap.
- ⏱️ **The scrubber gained its details:** tabular figures so the clocks stop jittering, both clocks following the thumb while you drag, a hairline tick at either end of the track, and the sleeve now casts a shadow and presses in like a card.
- 🔈 **The output button shows the output** — headphones, speaker, Bluetooth, cast — and reads muted when the volume is at zero.
- 🎤 **One Translate & Pronounce sheet**, with show translation, show romanisation and hide-the-original beside the target language, writing the same settings the old switches wrote.
- 🧭 **The queue names its source and links back to it**, and its now-playing row is a real row: tap plays it from there, long press opens the menu.
- 🔍 **Search remembers the words you typed**, not only the things you opened, and a search that finds nothing says why and offers one action.
- 🔤 **Apple's type ramp**, exactly, in one table: large title 34/41, subhead 15/20, and Apple's own tracking per size. Page titles grow two points; nothing else in size.
- ♿ **Large text to 200 %:** the action buttons, the search field, the home shortcut tiles and the album page's play pill grow instead of clipping.
- 🧱 **Solid surfaces**, the app's answer to Reduce Transparency: a Display switch that turns every glass surface into the app's own opaque raised material, with a contrast floor, applied live in the Immersive look.
- 🗂️ **Sheets float**: inset 8 dp from the edges with all four corners rounded, as iOS 26 draws them, and the navigation bar's inset is consumed once so nothing is double-padded.
- 🗣️ TalkBack names lyric lines and queue rows properly instead of reading them as unnamed buttons.

## 6.0.2

- 🏷️ **The player always says where the sound comes from.** The source line under the title used to vanish for Spotify while the page had not yet reported its stream — the first seconds of a song, an ad, a slow start — so the one place that answers "is this Spotify or the extension?" went blank right when you looked. It says **Spotify** from the first frame now, and adds the codec and bitrate as soon as the page answers ("Spotify · AAC · 160 kbit/s").
- 🟢 **Lossless shows at a glance.** When what plays is FLAC — an extension's Hi-Res or CD stream, an extension that announced one, a FLAC download — the line is drawn in the app's accent in both looks instead of the muted grey; lossy sources and Spotify stay quiet. Read from the audio actually playing (the player's own format, else the source's announced quality), not from a setting, so it cannot claim lossless for a song that is not.
- 🌐 The line still opens the quality sheet on a tap and Stats for nerds on a long press, and follows "Show the source in the player" in Settings → Display.

## 6.0.1

- ⚡ **A sleeve is found in one wave of requests, not five in a row.** The artwork lookup asked Apple, then Spotify for the ISRC, then Deezer by ISRC, then Deezer by name, then the Cover Art Archive — each one waiting for the one before it, so on a slow connection the player's sleeve could sit there for ten seconds behind five round trips. The catalogues are asked together now and read in preference order (an answer that already arrived costs nothing to await), the ISRC has 2.5 s before the lookups that need it carry on without it, a whole lookup gives up after 6 s and leaves the cover the app already drew, and at most three lookups run at once so a screenful of sleeves cannot starve the screen's own requests. Same cover chosen, same size rule: Apple's master only when it is really 1000 px or more, else Deezer's, else the archive's.

## 6.0.0

- 🎧 **A lossless source ships with the app.** Settings → Playback → Sources now offers **Lossless FLAC** — one tap downloads and installs it from this repository (`extensions/lossless-flac/`), through the same prompt, permissions and checks as any extension, and it is put first in the source order so the next song plays from it. It is not inside the APK: the package, its sources and the script that rebuilds it live beside the app, and installing fetches them. What it gives you is FLAC — 24-bit/192 kHz, 24-bit/96 kHz or 16-bit/44.1 kHz CD — from NetEase, Monochrome, Tidal, Qobuz, Deezer, JioSaavn, QQ Music and YouTube Music, with no account needed for the keyless ones and 320 kbps AAC where a catalogue has no lossless. Every stream is checked before it is called lossless: a direct URL is probed for `fLaC` in its first bytes, a DASH manifest for a FLAC representation, and a Tidal preview is refused. Spotify keeps counting the play through the app's own muted mirror.
- 🔒 **That source asks for named hosts, not the internet.** Its manifest lists the 26 hosts it contacts instead of `*`, it no longer carries a borrowed Tidal client id and secret (Tidal sign-in wants your own, and everything else works without), its nine source files are published and its `main.js` is byte-for-byte their build, and installing it offers to turn the dead Mornye integration off.
- 🏷️ **An extension's source names the host it really came from.** Installing from the store built the "Installed from" line as `https://github.com/<owner>/<name>` for every host, so a GitLab or Codeberg extension showed an address that 404s — the row above it was labelled GitHub too. Both come from the origin now: the repository's own page, and its host's name.
- 🧹 **Mornye is out of the app.** Its one-tap install row in Settings → Playback, its row in Settings' search and its name in the setup step are gone, with every string behind them in all eleven languages — the Sources block and the "no download source" line say Extensions instead. Nothing else about it changes: an already-installed Mornye stays an ordinary extension, uninstalled the same way as any other.

## 5.2.3

- 🔑 **Signed with the app's own key again** — `myspoti-release.jks`, `CN=Myspoti`, SHA-256 `b934b20c…`, the certificate the installed app already has, so this one updates in place with nothing to export and nothing to uninstall. 5.2.2 shipped signed with the new Sonnet key by mistake: same package id, different certificate, and Android refused it at the installer — which is exactly right, and exactly why it never reached a phone.

## 5.2.2

- 🆔 **The package is `app.myspoti.stable` again; the name is still Sonnet.** Mornye verifies the app it runs in through Android key attestation, and that chain carries the **package name and the signing certificate** — the rename to `app.sonnet.v5.stable` meant its server saw an app it had never allowed, so it granted the permission and then answered "not available" for every song. Spotify kept working because it never asks Mornye anything. The id is back; the label, the icon and the README stay Sonnet.

## 5.2.1

- ↩️ **The extension-audio change from 5.0.1 is reverted.** Two things went in there — the next song asked of an audio-source extension a song early, and a song waiting up to two minutes while a consent question was on screen — and with Mornye in the mix the result was that Spotify played everything. Both are gone; the pick is the six-second one it was before, and warming happens only where it already did (a page's own songs, and a source change).
- 🎞️ **A tab change moves the page, and now you can see it.** 5.1.3 made the *nav host's* tab transition a 20% slide and it still read as a fade: both pages are opaque and full-screen inside that host, so what the host animates is never the thing your eye is on. The motion is the page's own now — a tab page starts 28% of its width aside, in the direction the bar moved, and slides to its place over 320 ms while the host hands over in a single frame — so the incoming page visibly travels over the one it replaces. Same in both looks; "Remove animations" still holds it still.

## 5.2.0

Settings travel between installs now, and the motion is written the way Apple writes it.

- 💾 **Export and import your settings.** Settings → Data → *Settings backup*: export writes the look, the font, the equaliser, the crossfade, the quality, the data saver and what is hidden into one text document you can send anywhere; import takes that text back and writes it. Not your library (that is the transfer screen) and never your sign-in: anything that opens an account, names the device or carries an e-mail is filtered out by key, on the way out and again on the way in. A document from a newer version, or one this app cannot read, leaves your settings exactly as they are.
- 🌀 **Springs are quoted as Apple quotes them: response and damping.** `ImmersiveMotion` now takes `spring(response:damping:)` and converts (`stiffness = (2π/response)²`), so the numbers read as the ones in every WWDC talk instead of stiffnesses nobody can reason about. Three values changed with it, all toward Apple's own: the chrome fold is **fully damped** because it follows a tap — WWDC18's rule, "100% damping… because the tap doesn't have any momentum" — the glass travel spring goes 0.72 → 0.86 (Apple's `interactiveSpring`), and the release 0.62 → 0.80 (its swipe-dismiss value). The player's rise stays critically damped at response 0.45.
- 📻 **Live Radio: the crash on picking a station, and the stations that never played.** A station's address was handed to ExoPlayer with no MIME type, and building the MediaSource happens on the calling thread: for a playlist address (an `.m3u8` manifest, or any URL ExoPlayer infers HLS from) the build had no HLS module, so it threw where nobody could catch it — a hard crash at the moment of the tap, not a playback error. The HLS module ships now, so those stations play instead of failing, and `setMediaItems` is guarded so a MediaSource it cannot build is a logged line rather than the process dying. Separately, the directory answers the same station twice — a mirror of many servers — and two rows with one key in a lazy list throw "Key … was already used" at composition; stations are deduped by uuid now.
- 👆 **Touch response, on every tap.** `immersiveClickable` — the press under every card, row and tile in the Immersive look — read "is pressed" as state and started its animation from an effect, which put a recomposition and a frame between the finger and the shrink. It now snaps from the interaction stream in the frame the finger lands and springs back on release, the same shape the other press path already had.
- 📄 The research behind it, with sources: `docs/MOTION.md`.

## 5.1.3

- 🎞️ **A tab change is a slide, not a fade — 5.1.2's cross-fade was still there and read as nothing.** The page kept fading in over 180 ms while it moved, so the move happened while the page was still mostly transparent: what reached the eye was the old dissolve, and once the outgoing page had faded there was no motion left to see. Both pages now stay opaque for the whole move and take the same 20% step together over 300 ms on the Standard curve, the new one sliding in over the old, which is the shape the bar's pill already has. No fade is left in it; "Remove animations" still holds the pages still and fades.

## 5.1.2

- 🎞️ **A tab change moves the page, it does not dissolve it.** Home, Search and Library swapped with a cross-fade while the bar's pill slid under your finger — two gestures in one beat, one of them motionless. The page now takes the same short step the pill does, with the direction read from the bar's order: forward, the old page leaves to the left and the new one comes in from the right; back, the reverse. A 10% shared-axis shift over 260 ms on the Standard curve, the fade running behind the movement so the hand-over is not visible as a cut. Both looks, and "Remove animations" still holds everything still.

## 5.1.1

- 📐 **The floating bars sit at the screen's foot, not above it.** They stood off the bottom edge by the whole navigation-bar inset — 24 to 48 dp on most phones — plus 2 dp more, which read as chrome hovering over the screen rather than resting at its foot. They now give 8 dp of that inset back, and never stand lower than a gesture bar's own height, so the pill and the mini player come down without landing on the gesture line. The room the lists leave for them follows the same number, so nothing is covered either way.
- 👥 **Friend activity reads both of Spotify's feeds, not whichever answered first.** `friendActivity()` asked the desktop's buddylist and **returned the moment it was non-empty** — the mobile listening feed was only read when the buddylist came back empty. An account whose buddylist answers with five friends never has its listening feed asked, whatever that feed holds — seen as five in the app against more than ten in Spotify's own sidebar. Both are read now and merged: one row per user, the fresher of their two, newest first, so neither source's friends are thrown away and nobody appears twice. Whether the second source holds the missing ones is what the count line below settles.
- 🧾 **The screen writes how many rows it got into the log.** A short list is only a bug if the source had more: `friends: N rows` in a diagnostic report says whether Spotify sent five or we dropped five, instead of leaving it to inference.

## 5.1.0

The app asks the panel for its fastest mode, and starts measuring what it was only claiming.

- ⚡ **The window takes the display's highest refresh mode.** Android picks a mode for the content, and a music app is mostly still frames with a slow sweep: on a 120 Hz panel it settles at 60. The activity now sets `preferredDisplayModeId` and `preferredRefreshRate` to the fastest mode the panel reports, so the pages, the sweep and the artwork are drawn at the rate the phone can actually show. The system keeps the last word under thermal or power pressure — nothing here fights it, it is only what the app asks for when it is free to.
- 📊 **The frames that run late are counted, and a report says where.** A performance claim with nothing behind it is how a janky build ships as a smooth one: JankStats now watches the window and writes one line a minute into the log — how many frames were late, and the worst of them — so a diagnostic report from a real session carries the number rather than a hope. Counting costs a listener per frame; the line costs one write a minute.
- ⚡ **A dragged queue row no longer re-sums every row above it**, the downloads list stops re-sorting on every progress tick, and the add-to-playlist and library-selection rows are keyed by identity and typed per kind. Three costs, each measured before it was touched; the walk the queue's binary search replaced is the test.

## 5.0.2

Three costs, each one measured before it was touched rather than guessed at.

- ⚡ **A dragged queue row no longer re-sums every row above it.** The sheet lays its rows out at fixed heights, so where an entry begins is arithmetic — and it was done as one: a running sum over every entry before the one asked for, called for the row under the finger and again in the draw phase, so a drag frame over 500 songs did hundreds of thousands of additions and as many list copies. The positions are summed once per queue now, and the entry under a y position is found by binary search (`QueueGeometry`, with the walk it replaced as a test). The entry list is also kept across recompositions instead of being rebuilt on every state the sheet saw.
- ⚡ **The downloads list stops re-sorting on every tick.** It sorted the whole download store on every composition — a progress tick included — and now derives it, so it sorts when the store changes and not when a row's percentage does.
- ⚡ **Two picker lists are keyed by identity and typed per row kind.** The add-to-playlist and library-selection sheets listed rows by index, so typing in their search rebuilt each row in place; keyed by the playlist's own id and typed per kind, the rows reuse their composition instead of being rebuilt at every keystroke.

Not here, and why: the queue sheet still composes every upcoming row when it opens — converting it to lazy rows changes the drag maths, and I would not ship that without a device to drag on. And the page's own rAF loop still runs at panel rate while the app shows its own screens; a throttle is a small change with a real risk of breaking the page's own animations, and it wants a session on the phone to measure before and after.

## 5.0.1

- 🎧 **A song asked of an audio-source extension waits while a consent question is on screen.** The pick holds for six seconds before Spotify starts the song; a question the app is asking for that extension ("An extension asks", with its "Always allow") sits in front of the answer, so the six seconds ran out under the prompt, Spotify played, and the prompt was still up when the song changed. While a question is waiting the pick now runs to the sandbox's own bound instead — the song waits on the user, not behind them.
- 🎧 **The next song is asked of the extensions a song early.** A source that answered in eight seconds lost every song to Spotify at six; asked a song ahead, its answer is in hand before that song starts. The app already did this on a source change; it now does it on every track change, when nothing else is playing and nothing is metered.

## 5.0.0

- 🏷️ **The app is Sonnet.** A new name, a new app id (`app.sonnet.v5`, the stable channel `app.sonnet.v5.stable`) and a new signing key, so it installs beside Myspoti 2 and 3 rather than over them. The Kotlin packages keep their names — `com.music.spotui`, `app.myspoti.engine` — because they are the fork's provenance, and renaming them would touch 400 files and change nothing a user sees. Nothing carries over by itself: export from the old app and import into this one, which resolves the matches before anything is written.
- 🔑 **A new release key, and it is not in the repository.** `base/keystore/sonnet-release.jks` with its `keystore.properties`, both gitignored, alias `sonnet`, 4,096-bit RSA, valid to 2056. It has never signed anything yet: 5.0.0 is its first release, so the first APK it signs is the one every later update has to install over. Back it up before it signs anything — the key is the one thing this project cannot regenerate.
- 🎛️ **Liked Songs and every list take a genre filter.** The chips under a list now offer the genres its rows carry, most common first, beside the tags and the AI guess: pick several and the list keeps the rows that carry any of them, pick one again and it leaves. A row the index has no genre for yet is kept rather than dropped — the index learns genres per artist as pages are read, and a list opened before that must never empty itself under the user.
- 🎤 **Lyrics that were timed get their timing back.** Enhanced LRC (`A2`) carries `<mm:ss.xx>` before each word; the parser took everything after the line's own tag verbatim, so those markers rendered as literal text. They are timing now, with each word running to the next, and the last one to the line's end.
- 🎤 **NetEase is asked for its word-level payload (`yrc`).** The call requested `lv`, `kv`, `tv` and `rv` only; a word-synced `yrc` was never fetched. Where NetEase has one it is used in place of its line-synced LRC, so the sweep has per-word starts and ends for the CJK catalogue that already gives the best translations.

## 3.0.0

Myspoti 3 is a new app beside Myspoti 2, not an update to it: its own id (`app.myspoti.v3`), its own signing key, its own data. Both install and both keep working. Nothing carries over by itself — export from the old app and import into this one, and it resolves the matches before anything is written.

- 📚 **The app knows what you have.** A local index behind every list: your own tags with a chip filter, sort by year and by plays, an honest **AI?** badge with a "Not made with AI" correction that survives rebuilds, hide podcasts, audiobooks and explicit tracks everywhere, a reset for Recently Played, and pins past the four Spotify allows.
- 🔁 **Import and export, in both directions.** CSV, JSON, M3U8, plain lists. Every uncertain match is shown with alternatives and can be replaced or dropped before a single playlist is written; a duration check refuses a candidate 60 seconds off rather than mislabelling it. Export what you have — Liked Songs, a playlist, the whole library — in the same CSV the importer reads back.
- 🕰️ **History you own.** Every play recorded, skips included, with an honest count rule; scrobbling to **Last.fm** and **ListenBrainz** from one pane, queued offline and flushed in order; export the lot. **Time Machine** replays any hour of your listening life.
- 🎞️ **Recap 2.0.** This month, this year and all time, with a stories reel you can save as an image or an MP4 and **Month as a Poster**. Streaks tolerate one missed day.
- 🎤 **Karaoke.** Word-by-word lyric fill, oversized, with the next line ghosted and a duet split — and a **vocal fader** on audio you own, which takes the centre channel out of your own downloads and local files. It is a filter, not a stem, and it says so.
- 🎚️ **Sound you can see.** Show mode captures our own output — never another app's — draws a spectrum and a beat, buzzes the phone and can drive your room lights through an extension. A five-second self-test at Settings says whether it works on your phone and why, and everything it feeds stays off until it does.
- 📺 **Party Screen.** The TV becomes the stage; guests scan a QR and queue from their own browser, with a six-digit code, rate limits and a host who approves skips. No Jam, no Premium, no app to install.
- 🔔 **Android, properly.** Live Update lyrics on Android 16 through the notification, a vinyl widget that turns while a song plays, a Quick Settings tile, shortcuts, and 48 dp everywhere they were missed.
- ✍️ **Credits and Audio Path.** Songwriters, producers and engineers as a real screen, tappable through to the artist. AutoEq curves onto the ten bands, per headphone, with headroom that cannot clip.
- ⬇️ **Offline that stops guessing.** Storage accounted per download and per list before you start, LRU pruning that never touches the playing song or the next one, sha256 at download with a repair action, and lyrics kept for downloaded tracks. Your files are the source of truth now: a missing index no longer reads as "nothing is downloaded".
- 🧩 **Extensions you can judge.** Trust tiers — verified, community, unreviewed — resolved only from the listing, a `myspoti-ext gate` check run in CI, a security-disclosure page, and a first-party anti-algorithm Home extension to copy from.

## 2.10.2

- 🔑 **The sign-in page now uses the phone's own browser identity by default.** A report from a phone that could not sign in showed the login stopping at Spotify's `login/code/send` with HTTP 400 while the page was asked for with a spoofed desktop identity from an Android WebView — exactly what Spotify's anti-bot check rejects. The player keeps the desktop identity it needs; only the sign-in pages change.

## 2.10.1

- 🔑 **A second way past "Oops! Something went wrong" at the sign-in.** Spotify's own risk check answers that to some browser identities at the e-mail step. The sign-in's Help now has **"Use the phone's own browser for the sign-in"**: it asks the sign-in page for the phone's own browser identity instead of the desktop one the player runs with, and restarts the flow. Off by default; the player still uses the identity it needs.

## 2.10.0

Another release with no visual change: what the app stops doing.

- ⚡ **A track change no longer redraws the page it happens on.** The collection pages (album, playlist, Liked Songs, and the Classic ones) read the player's state at their root, so every skip, pause and like recomposed the whole page and its rows; they now follow only whether this list is the one playing, and each row follows only its own song. Measured in a harness: an unrelated write that used to recompose 8 of 8 visible rows now recomposes none, and a track change that recomposed the page body no longer does.
- ⚡ **Lists tell the lazy layout what each row is.** 4 of 155 scrolling containers declared a content type before; the mixed ones (search results, Home feeds, the queue, activity) do now, and keys no longer carry the row's position where an id exists — so a list reuses rows instead of rebuilding them.
- ⚡ **The player stops reading a page nobody is watching.** A 2 s read of the web page ran forever with the screen off and nothing playing; it now sleeps until the page reports a change or the app comes back, and the Connect device list is read every 30 s instead of every 6.
- ⚡ **The 10 s token ask is gone** where it did not need to be fresh, so API calls stop queueing behind a page round trip.
- ⚡ **The widget's cover comes from Glide's cache** instead of a fresh download per song, and **listen history is written off the main thread**.
- ⚡ Covers: the mini player preloads at 640 px, not the full-size original.

## 2.9.9

Nothing moves in this one: it is speed.

- ⚡ **The Immersive look records its glass far less.** Every page re-recorded itself offscreen at full rate for three seconds after arriving and for fifteen seconds after every touch, and every move of a finger restarted that. It now settles in 0.6 s, counts as in use for 4 s, and only a finger going down restarts it. This is the biggest single smoothness win in the app.
- ⚡ **A WebView is no longer built in the first frame.** The player page (Chromium's own start-up included) used to be created in the same frame as the app's first draw; it now waits 120 ms, so the first screen appears sooner.
- ⚡ **Image memory is given back.** The app never asked Glide to release anything when the system ran low: now it does, on any low-memory trim.
- ⚡ **Dates are formatted once, not per row**: three lists compiled a date formatter inside every row they drew.

## 2.9.8

- ↩️ **The player and the pages are the 2.9.7 ones again.** The 2.9.8 rebuild of the Full bleed player, the rebuilt collection page, the mini-player morph and the panel sheet, and the 2.9.9 cover flight are all out; this build is 2.9.7's code. A version has to move forward for an update to install, which is why it carries the 2.9.8 name.
- ⚡ **Two things that made the app work harder than it needed to**: a player state was posted from the web page, parsed and applied on the main thread on every tick of every song, because the comparison that was meant to skip unchanged states included the playhead — it now goes out only when something other than the playhead changes, or every 5 s for the clock. And list covers crossfaded individually, which meant an animator per row across every fling; they arrive without a fade now.

## 2.9.7

- 🎬 **The mini player arrives and leaves**: it fades and rises 16 dp over 250 ms when a song starts and fades and sinks when it stops, and the bar folds to exactly the right height rather than leaving a gap — the Classic bar's motion, in the Immersive look.
- 🗂️ **Switching tabs fades the outgoing one** instead of vanishing in one frame, behind the incoming tab, with each tab's scroll position kept.
- 📋 **Sheets resize** when their content changes (a section opening, a row appearing) instead of cutting to the new height, and the selected tick in a sheet fades and scales in over 150 ms.
- ♿ All three are instant when "Remove animations" is on.

## 2.9.6

- 🍎 **The collection page is the Apple Music page now** (Settings, Display, Apple Music style pages): the sleeve is a large inset square that melts into the page's colour, floating glass circles for back, share and the page's menu, the title and publisher centred under it, the white Play capsule between a round shuffle and a round save, the description clamped with MORE, and the numbered or thumbnailed rows below on the wash.
- 🎚️ Find and sort moved under the Play capsule (the reference's top cluster holds only share and the menu), the download stays with them, and the page still refreshes, reorders and shows who added a song exactly as before.

## 2.9.5

- 🖼️ **The Full bleed sleeve is real full bleed again**: it fills the top of the page under both bars, its foot dissolving into the wash of its own colours, with the sheet's handle on it. The words, a thin scrubber with its two times, bare transport glyphs, the volume line and three round glass buttons sit under it — the Apple Music player, as the references show it.
- 👆 **The transport answers the finger** in both looks: each glyph shrinks under it and springs back.
- ↔️ **The queue swipes both ways**: swipe left on a row in Next up (or Next from) and it plays next; swipe right takes it out. The row shows which one you are about to do while you drag it.
- 🎙️ **Episodes get the same page**: the podcast player's Full bleed style is the sleeve edge to edge with the episode and show under it, the scrubber, the 15-second transport, and the row of speed, sleep timer, devices and queue.

## 2.9.4

- 🍎 **The Full bleed player is the Apple Music player now** (Settings, Display, Player style → Full bleed): the sleeve is a rounded card on the wash of its own colours instead of a picture cropped to the screen, the title and artist sit under it on the page, and the scrubber, the transport on its white disc and the row of round buttons follow beneath — every control a circle or a capsule.
- 📐 **Roomy by construction**: the card takes the largest square the space between the bars allows, so it is never stretched, and a phone on its side still gets the side-by-side layout.
- 🎤 **Lyrics and the queue open over the card** as sheets, rather than pulling the sleeve up into a header.
- The Original style is untouched: this is only the other style's drawing.

## 2.9.3

- 🍎 **Apple Music style pages** (Settings, Display, off by default): albums, playlists, mixes and Liked Songs drawn the way the Apple Music app draws them — the sleeve full width under the status bar, the page's ground kept in the cover's own colour instead of fading to black, the title and artist over the sleeve's foot, and the play button as a white pill between a round shuffle and a round save.
- 📄 **A description that folds**: two lines with a **MORE** under them, as in the reference, instead of three fixed lines.
- 🎚️ The round buttons under the header keep doing what they did: download, smart shuffle and move. The page's own layout is untouched when the toggle is off.

## 2.9.2

- 🎨 **Player style** (Settings, Display, in both looks): **Original** is the player as it was before 2.9, and it is the default again; **Full bleed** gives the whole screen to the cover. Picking one applies at once.
- 🔠 **Full bleed is the same player now, not a smaller one.** Its title, artist (the show, for an episode) and transport are the Original's own sizes and weights — the transport is the Original's own, called from the same place, so the two can't drift apart again.
- 🖼️ **A sharper sleeve.** The full-screen player looks the cover up once per song and draws the largest one that exists (by ISRC at Deezer and Apple, else an exact title, artist and album match), instead of upscaling Spotify's 640 px image. The cover you already have shows immediately and the bigger one replaces it when it arrives; a lookup that isn't sure changes nothing.
- 🔤 **App font** (Settings, Display): the typeface of the whole app — Manrope, Inter, Cal Sans, Google Sans Flex, or the phone's own. Left unpicked, each look keeps what it had: Manrope in Classic, Inter in Immersive.

## 2.4.0

- 🎧 **AutoMix**: two decks and a whole-song analysis mix the next song in on the beat, in both players, with a new engine that plans each transition: where the next song comes in, for how long and how the sound changes hands (you can turn it off in Settings). Next can do a real mix too (Settings: Cut, Quick mix or Real mix). Faster analysis, a faster start after leaving the app, a gentler tempo lock, and the speed coming back to normal slowly.
- 📺 **Android TV**: Myspoti is in the TV launcher, with a short version for the remote (Library, Liked Songs, Search and the player).
- 🔔 **New releases** of the artists you follow in a notification (Settings, on by default), and a **What's New** page behind a bell on Home.
- 🈁 **Romanized lyrics** read apart from a translation, and extensions can now provide them.
- ⏭️ **The next song kept ready**: songs from audio-source extensions go through the media cache (256 MB by default) and the next one is read whole ahead off mobile data, so it plays through a dropped network.
- 👥 **Several Spotify accounts**, a **Friends** tab, **Jam** joined by link or QR, **Live Radio**, voice search, SponsorBlock for podcasts, spatial audio, and your own playlists reordered by hand.
- 💿 **Share an album** from its menu; a guide to extensions linked from the Extensions page.
- ⚡ **Faster**: the client token kept across launches, lists read four pages at a time, a source's status checked behind the song instead of before it, the audio sources started first at launch, and covers that wait for slow networks.
- 🛠️ **Fixes**: seeking in the Immersive player after a song change no longer skips to the next song; shuffle on a long extension list no longer freezes the app; a song stuck at 0:10 on a stale token reloads instead of retrying for minutes; resuming with Tidal or another source after a relaunch; Podcasts and Documentaries no longer empty; Home refreshed; the birth month at sign-up; a soundbar's volume left alone (#159); the dark search field (#157); the tab bar's glass while changing tabs (#172); music paused during a phone call; playlists picker no longer loading for a minute (#145); Android Auto and Bluetooth controls (#142, #151); and the bugs reported on Discord and Reddit.
- 🌍 Translations of everything new.

## 2.3.0

- 🔁 **Repeat the song for good** is back, with Repeat once as a fourth mode.
- 🔀 **Myspoti shuffle** (Settings, Playback, off by default): every song of the list once, in a really random order, before any comes back.
- 🎚️ **Equalizer**, playback speed and skip silence for extension, downloaded and device songs, and **Stats for nerds** in the player's menu.
- 🧩 **Extensions bring their own settings** to Playback and Downloads: the first source of the order shows its own (its quality, per network), and an extension above Spotify replaces Spotify's quality settings there.
- 🎛️ **Switch the source from the player**: the quality sheet lists Spotify and your audio extensions; the one you pick plays this song at the same spot and the next ones, until Myspoti restarts, with Back to my order.
- 📚 **Library**: a By me filter, a Podcasts filter with every show you follow, and New episodes of them.
- 🎤 **Lyric translation** in the Immersive player; the liked star and the download mark on Immersive song rows.
- ⬇️ **Downloads and Spotify**: a downloaded song also plays muted on Spotify when you are online, so it counts and your devices see it (Settings, Playback); likes made offline are kept per account and sent as soon as Spotify answers; deleting downloads while they play no longer stops playback.
- 📺 **Chromecast** plays Spotify songs too, through Spotify's own receiver.
- 🏠 **Liked Songs** first in Home's shortcuts; switches in Settings, Display to hide the player's lyrics preview, its source line or its capsule; the keyboard closes when you tap a search result; a tap on an installed extension in the store opens its full page.
- 🛠️ **Fixes**: no run of skips or the wrong song after an ad, a pause during an ad stays a pause, a tap on the title opens the album for every song, playback on a locked Samsung explained in Settings, and the issues found by a code audit (downloads never removed when the app reads a backup index, safer file writes, stale page answers ignored, masked secrets in the diagnostic, a hardened Cast server and updater).
- 📦 **One APK per phone architecture** (arm64-v8a, armeabi-v7a), lighter to download: the in-app update takes yours, and Obtainium users set the new APK filter from the README.
- 🌍 **Brazilian Portuguese**, and translations of everything new.

## 2.2.0

- 📺 **Chromecast** for extension, downloaded and device songs, without Google Play Services: Cast devices show up in the device picker and the song streams from your phone over your network.
- 📱 **Tablets, foldables and Samsung DeX**: a navigation rail in Classic, a side-by-side bar in Immersive, more grid columns, two-pane players, free rotation, resizable windows and keyboard shortcuts.
- 🚗 **Android Auto**: Home, Library and Downloads tabs with artwork, search, Start radio, and downloaded songs that play offline.
- 🎬 **Canvas in the Immersive player**: the song's clip plays behind the player and the cover opens into it.
- 🎙️ **Podcasts**: unplayed first or hide played, New marks on fresh episodes, played ticks and progress bars, and new releases of followed shows open the show.
- ➕ **Queue whole lists**: Play next and Add to queue for playlists, albums and Liked Songs. With an extension source, your queue follows on Spotify.
- 🎤 **Lyrics**: tap a word to play from that word, lyrics from another catalogue no longer drift, and Genius notes in Immersive.
- 🔁 **Repeat once**, and repeat one restarts at 0:00 on extension songs.
- 🔊 **Smoother sound**: no click on skips and pauses, and a crossfade that really fades, extension, downloaded and device songs included.
- 💾 **Downloads belong to their account**: signing out puts them aside, signing back in brings them back.
- 🛡️ **Safer extensions**: their streams and downloads cannot reach your local network, every redirect is checked, Connect works with them below Android 13, and their errors are clearer.
- 🛠️ **Fixes**: the liked heart is right after a restart and after a like made in the official app; the audio source line no longer pushes the title up; shuffle and repeat always in reach in the Immersive player, with a landscape layout; clickable links in descriptions; song count next to a playlist's duration; artist releases in full date order; Spotify local files in playlists; and the bugs reported on Discord.
- 🌍 Translations of everything new.

## 2.1.0

The first stable release since 2.0.1, with everything from the 2.0.2 betas (their notes are below) and more.

- ✨ **New Immersive look** (optional, Apple-Music-like): Liquid Glass bars that fold away when you scroll, animated player and lyrics, glass sheets, and its own pages for albums, folders, local playlists, extensions and podcast episodes. Switch in Settings, Display; Classic stays the default. Each look keeps its own **accent colour** and shows only its own settings.
- 🧩 **Extensions**: audio and download sources are extensions now, ordered as you like with Spotify among them, found on GitHub, GitLab and Codeberg. Safer: public hosts only, new permissions need your OK, a crash no longer takes the app down.
- 📱 **Spotify Connect with extension sources**: when an extension plays a Spotify song, the phone stays a Connect device. The official Spotify apps and your other devices see it and control it, and the song counts on Spotify through a real muted play at low quality. Turn it off in Settings if you prefer to save data and battery.
- 📊 **Plays count on Spotify**, Recents included. **Listening stats** and **friend activity**.
- 👥 **Collaborative playlists**: leave one, or manage it as the owner.
- 🚫 **Fewer "Spotify refused to play this"** (402) and no songs skipping on their own; better ad blocking (more ad hosts, ads found by their metadata, reloads that stay silent).
- 🔀 **Shuffle in Immersive** goes through shuffle, smart shuffle and off, as in Classic.
- 🔎 **A song played from search** goes on with related songs, no longer with your Liked Songs.
- 📻 **Radios**: the playing-from header and the song title open the right page and album.
- 👋 **New onboarding**: how Myspoti works, then what extensions are and where to find them (shown once after the update too).
- 👆 **Easier taps**: wider back and profile buttons, and the glass bars no longer let taps through to the page.
- 🎧 **Headphones and car**: 15 s skips for podcasts, Android Auto that keeps playing, background playback that keeps running.
- ⚡ **Faster and lighter**: pages and Liked Songs kept on the phone, cached lyrics and searches, a smaller image cache, smoother lists and animations, Remove animations honoured everywhere.
- 🌍 **More languages**: Chinese, Russian, Polish, Turkish, Indonesian, and Spanish for Argentina and Mexico.

## 2.0.2-beta.8

- 🎚️ **Source order** (Settings, Playback and Downloads): put your audio and download sources in the order you want; each song is asked from top to bottom. Spotify has its own place too, first if you like. Each source shows only what matters, details on a tap. Installing a second source no longer clashes with the first.
- 🔄 **Updates**: a Check now button in Settings, About, and the app looks more often (at most once an hour, again 10 min after a failed check).
- 💎 **Liquid Glass** on the top bar of every tab, with a rounded bottom; the blur follows tab changes live. Fixes going back from a playlist that stayed on the playlist.
- ↕️ **Immersive queue**: a dropped song goes straight to its place, without jumping back first.
- 🎙️ **Podcasts**: the headphone next and previous buttons skip 15 s forward and back (Settings, Playback).
- 📖 **Genius** song meanings in the Immersive look.
- 🔒 **Safer extensions**: network calls limited to public hosts, an update that asks for more needs your OK, Spotify writes granted one by one, an extension crash no longer takes the app down.
- 🌍 More texts translated.

## 2.0.2-beta.7

- 💎 **Real Liquid Glass** (Immersive): lens refraction, specular rim and a live blur of what scrolls behind, now also on phones with system window blurs off (Android 13+; live blur on Android 12). Softer springs and press feedback across the look.
- ⏭️ **Songs skipping on their own**: when Spotify drops several songs in a row, the app stops and tells you instead of chaining through your queue. Diagnostic reports now say why every song changed.
- ↕️ **Immersive queue**: dragged songs stay where you drop them, move between "Next in queue" and "Next from", and the list scrolls at the edges.
- 🖼️ **Sharp covers in Immersive** after opening the lyrics.
- 🎨 **Accent colour** now applies to the Immersive look; no more click sound in its full-screen player; lyrics follow the song after a skip.
- ⏮️ **Previous** goes back a song instead of restarting it when tapped right after a skip.
- 🔁 **Reopening the app** brings back the song from an extension or a download, its queue and position.
- ✖️ **Clear button** in search fields.

## 2.0.2-beta.6

- 🔔 **Update popup fixed**: it shows as soon as the app knows about the update, a stray tap no longer closes it, and after "Later" the update stays in Settings, About.
- 🗂️ **Settings in tabs** (classic look): Playback, Downloads, Appearance, Extensions, About. About shows your version and the update when there is one.
- 🧩 **Extensions**: Refresh really refreshes now (no stale cache, real errors, update check of installed extensions). Extensions are also found and installed from **GitLab** and **Codeberg** (topic `myspoti-extension`). Uninstall an extension right from the list (trash icon), which now also clears its sign-in and cache.
- 🚗 **Android Auto**: playback started from the car no longer stops after a few seconds, and the car's buttons keep working.
- 🔀 **Real crossfade** for songs played from extensions, downloads and device files (Settings, Playback). Spotify streams keep their fade out and in.
- 🖼️ **Sharp covers everywhere**: notification, lock screen, Android Auto, share card. Fixes a crash at playback start (#77).
- ✨ **Immersive look**: drag songs to reorder the queue, and the "playing from" source line is no longer cut off.

## 2.0.2-beta.5

- ✨ **New Immersive look** (optional, Apple-Music-like): glass tab bar and mini player that fold away when you scroll, animated player and lyrics, grouped Settings, glass sheets (Spotify Connect, queue, quality…). Offered at the first open after the update; switch any time in Settings, Display. Classic stays the default.
- 🎤 **Lyrics** (Immersive): the new line loses its blur the moment it becomes current.
- 🖼️ **Sharp covers** in the player: the large image instead of a stretched thumbnail.
- 🎧 **Background playback**: the player keeps running when you switch apps or turn the screen off.
- 🚫 **"Spotify refused to play this" (402)**: commands sent like the browser's, a Chromium network retry after a refusal, and no more ghost copy of this phone among your devices. Still refused? Please send a diagnostic report from this version: it now opens with a short summary of the cause.
- ⏭️ **No more songs skipping on their own** when Spotify limits audio licences: the app waits instead of asking again.
- 🧹 **Lighter diagnostic reports**: a third shorter, without the repeated lines.

## 2.0.2-beta.4

- 🧩 **Download sources are extensions now**: the app no longer carries any download source. Install a download-source extension (Settings, Extensions) and downloads work as before: checked, encrypted, kept in Myspoti. Without one, downloads say so.
- 🔌 **For extension authors**: the `download-source` hook, `playback` events (start, progress, pause, resume, seek, skip, end) and `spotify.raw.request` (docs/extensions/API.md).
- 📊 **Plays now count on Spotify**: once the device is registered, the play reports (melody) leave from the app itself.
- 👥 **Collaborative playlists, owner side**: remove someone as a collaborator or from the playlist, or stop the collab (with a warning). Invitation links stay valid until they expire.
- 💾 **No save button** on your own playlists.
- ➕ **Add a playlist or album to another playlist**, with the choice of what to do about duplicates.
- 🗂️ **Library filter chips**: playlists, artists, albums, songs.
- 🌍 **Chinese, Russian and Polish**.
- 📈 **Listening stats**: top artists and tracks (4 weeks, 6 months, year), minutes per week counted on the phone, a "your #N artist" badge, and **friend activity**.
- 🎬 **Music videos**: a switch to turn them off, and **picture-in-picture** for clips.
- 🎧 **Songs played by an audio-source extension**: the player shows which extension plays and the quality it announces, the song shows at once with its large cover, lyrics, Canvas and like button, and the queue works as with Spotify (Play next, Add to queue, the song's radio after the last song). A song no extension has plays on Spotify instead of being skipped, and the next one goes back to the extension.
- ⚡ **Faster starts with extensions**: the next song is prepared during the current one, and a source that is slow or down is left sooner.
- 🩺 **Extensions say whether their source answers**: one that does not is shown inactive and skipped until it answers again. The extensions screens are simpler.
- 📴 **Likes and additions made offline** are sent when the network is back.

## 2.0.2-beta.3

- 👋 **Leave a collaborative playlist** you joined, from the playlist's menu, like on the web player.
- ⬇️ **Downloaded playlists play from your phone**: picking a song in a fully downloaded list plays its file, online too, instead of streaming it again.
- 🩺 **"Spotify refused to play this"**: the diagnostic report now says much more about why Spotify refuses. If it happens to you, please send a report from this version.

## 2.0.2-beta.2

- 🎵 **Playback works again**: beta.1 could leave Spotify's player without a device ("Device not found"), so nothing played. The page now starts exactly like in 2.0.1: the play reports leave from the page again, and the check for protected audio runs only after a play fails.
- Everything else from beta.1 stays (Recents, refused plays, ads, Connect, repeat, sign-in, downloads, Android Auto, playlists, font).

## 2.0.2-beta.1

- 📊 **Your plays count on Spotify**: the report of what you really listened to now leaves from the app like the playback itself, so normal plays should reach your Recents and your Wrapped. Recents also no longer hides a play whose playlist or album row was not announced.
- 🎵 **"Spotify refused to play this"**: a play Spotify acknowledges but never starts now goes on to the fallbacks instead of staying at 0:00.
- 📺 **Ads**: a song left paused right after an ad break starts by itself.
- 💻 **Spotify Connect**: while another device plays, Myspoti no longer seeks or skips on it, so the computer stops jumping tracks.
- 🔁 **Repeat** keeps your choice after a new play or a reload.
- 🔒 **No sound at all?** If your WebView cannot play protected audio, the app now says so and tells you to update Android System WebView and Chrome.
- 🔑 **Sign-in**: a slow phone is no longer sent back to the login page in a loop.
- ⬇️ **Downloads**: slowed, remastered and featured versions are found.
- 🚗 **Android Auto** no longer freezes on big libraries (300 items per folder).
- ❤️ **The + button** of other songs is no longer checked because an own playlist plays.
- 🖼️ **Playlists without a cover** show the mosaic of their albums; big playlists show their controls sooner.
- 🔤 **New font, Manrope**: Cyrillic and Greek text now uses the app's font.

## 2.0.1

- 🎵 **"Spotify refused to play this"**: on the accounts where Spotify refused every play (free accounts on some phones and in some countries), a refused command is now sent again the way other web-player apps send it, and playback keeps going that way when it works. If it still refuses, please send a new diagnostic report: it now says which way was tried.

## 2.0.0

Myspoti 2.0 is a new app, rebuilt from the ground up: Spotify with no ads and with lossless downloads, on a free account.

- 🚫 **No ads, on a free account**: the ad breaks of Spotify's own player are switched off at the source. Pick any song, skip as much as you want.
- ⬇️ **Lossless downloads**: songs, albums, playlists and Liked Songs in FLAC (CD or 24-bit hi-res) or small AAC — the very recording, found by its ISRC on Tidal or Qobuz, encrypted on your phone. Downloaded playlists stay in step.
- 🚀 **A new engine**: faster screens, quicker skips, and playback that recovers by itself.
- 🎤 **Word-by-word lyrics** from several sources, with translation and **song meanings from Genius**.
- 🎬 **Official music videos**, in sync, in full screen, silent or with the clip's own sound.
- 👥 **Playlists**: create and edit them, **add songs** from a search, **collaborative playlists** with invites and who added what.
- 🔀 **Smart Shuffle**, a draggable queue, crossfade, sleep timer.
- 🎙️ **Podcasts and audiobooks**, with their own player and downloads.
- 📷 **Spotify Codes** to share, profiles, Recents, Browse, New releases, Your recap, Jam, Android Auto.
- 🌍 **7 languages**, in-app updates, and a diagnostic report to send in one tap.

This release installs as **Myspoti**, next to Myspoti Beta if you have it.

## Since 2.0.0-beta.9

- **Word-by-word lyrics from more sources** (Apple Music timing through LyricsPlus, lrc.red, Kugou), lined up with Spotify's own, words lit whole as they are sung; a setting picks word by word or line by line.
- **Song meanings from Genius**: the light bulb opens the story of the song; underlined lines open their explanation with a long press, best-liked first, translated into your language as they arrive.
- **Music videos with their own sound**: "Sound: clip" plays the clip's audio while the song keeps playing silently on Spotify (it still counts). Clips in 1080p on Wi-Fi, fewer freezes, the full-screen button in the clip's corner, the right cover after the clip, and label uploads found when Spotify itself has the video.
- **Add songs to a playlist** from a Spotify search right under its cover, with suggestions.
- **Collaborative playlists**: invite with a link, members' faces in the header, who added each song, and collaborators can add and remove songs.
- **Share as a Spotify Code**, with the link under it.
- **Queue**: a line shows where a dragged song will land, and a song moved into or out of the queue no longer gets stuck.
- **Smart Shuffle**: suggested songs are marked and can be kept with +, and they light up when they play.
- **Shared links open the page** (playlist, album, artist, show) instead of starting it.
- **Fixed**: a crash when typing or deleting in a playlist's search while music plays, a skip when a clip went full screen, the status bar over the login page, the + of a song played from your own playlist, and lyrics hard to read on some colours.
- **A crash or a freeze now shows in the next diagnostic report.**
- **A new welcome screen** and a smoother setup.
- **Smoother player, lighter on the battery**: the hidden player page was redrawn with every frame the app drew (and kept animating its own UI underneath), and the progress bar redrew the whole player 15 times a second. The page now stays out of the app's drawing and the bar redraws only itself, as often as it actually moves. Measured on the player screen: 0 late frames instead of 86 %, about a third less CPU — and a tap on a song or "next" is heard ~150 ms sooner.
- **The player recovers from a page that fails to load**: when Spotify answered an error to a reload (seen: 504), the app stayed on it, refusing every command until restarted. The page is now loaded again, sooner first, then every minute.
- **"Next" that does nothing**: when the player page answered "ok" to a skip but stayed on the song (the sound dipped, then nothing), the song after it is now asked for by name.
- **Spotify refusing playback (402)**: after a refusal, the app now also tries taking playback to this phone first, then the list on shuffle, before telling you; the diagnostic report now says which kind of account plays and whether a refused command targeted this phone or another device.
- **Smart shuffle from the player keeps the song playing**: on a long playlist the song was often not found and a random one started; the playing song now always stays first.
- **Fast taps on "next" in the player land where they should, and the screen follows**: each tap showed the same second song (held for seconds while the page went on to the fifth), and a first skip Spotify applied late could push the player one song past the target. The screen now shows the song the taps add up to, and where the skips landed is checked and corrected.
- **A song picked just before an ad plays after the ad** instead of the old queue going on (reported with a song picked in another playlist).
- **Profile playlists without a cover of their own show their mosaic** instead of a grey square.
- **"Restart the player" in Settings says it did.**
- **Shuffle no longer flips back**: a state sent by the page before it took the tap could turn the button off again, and the list and the player then disagreed.

## 2.0.0-beta.9

- **Fast skips during an ad or a reload**: the song your taps point to plays once the ad or the reload is over, and the screen shows that same song (the sound and the screen no longer drift apart); "previous" during an ad no longer restarts the ad.
- **Ad breaks are stopped at the source**: the player page's own ad managers (audio and in-stream) are switched off from the app, and again each time an ad shows up, instead of patching the web player's own files (the way SpotX does it, done here at runtime so an update of the page cannot break it). The device also no longer tells Spotify it cannot read mp3 (`file_urls_mp3`) — the registration some free accounts were refused for (`402 COMMAND_FAILED`).
- **No more silence until a restart**: an ad mute whose unmute was lost (the page never reports the end of a break) is lifted after 75 s, the mute is only trusted once it reached the media elements, and a podcast stalling is caught like a song.
- **The login page can no longer spin for ever**: the app does not wait on the address alone any more; no signed-in token 25 s after the player page came back, and the login page is shown again so it can be tried.
- **The page rebuilds itself after a renderer crash** (the reported "the app crashed", "no sound until the player is restarted") instead of leaving a dead page behind.
- **One client identity across launches**: the client token's device id is kept, so Spotify no longer sees a new client at every start.
- **Your phone tells Spotify its own name**: the device registration now carries the phone's name (the one Android knows), so the other devices' list shows it instead of a generic one, and the registration is again exactly what the real web player sends (no ad-format difference left to single it out).
- **Every install looks like its own browser**: the browser version and the system it claims are drawn once per install instead of being the same string on every phone. A single rule could have covered every Myspoti at once; it now covers one client, like a real browser would.
- **A login that goes nowhere leaves a trail**: each sign-in step reaches the log (`login step #n POST /login/v3/…`) with the status of anything Spotify refuses, instead of ending on a spinner with nothing to look at.
- **A report you can send us**: Settings → **Export a diagnostic report** writes the app's recent log (the player page, the relay, the ads, the refusals) and the device details to a file and opens the share sheet — the log needed `adb` until now, so a report of a refusal or a login that fails was impossible to hand over.
- **Covers and profile pictures that never loaded are fixed**: the profile endpoints hand out `spotify:image:…` identifiers rather than a picture's address, and the image loader was given that identifier as it was. Public playlists of a user and their profile picture now show their covers.
- **Upcoming lyrics are readable on a dark card**: they were drawn in black at 55 % of opacity, so invisible on the AMOLED card; they now follow the card's own background.
- **During an ad the screen says so** instead of leaving the previous song stuck on "buffering", and the player header keeps the playlist's own name when Spotify's label comes back empty; the artist page has its own options menu again and the separator reported missing from the profile header is back.
- **No more light band under the app**: the navigation bar was left to the system (a white strip with dark icons under an always-dark UI) — it now blends in.
- **Crossfade, for real this time**: the player had a stub that always answered "no crossfade" and the setting had been removed, so the slider testers were looking for did nothing. Settings → Playback now offers Off / 3 / 6 / 9 / 12 s: the current song fades out over its last seconds and the next one fades in — one player, one stream, so the two never overlap, and the label says so. Two independent fail-safes put the volume back, and no exit path can leave the sound down.
- **Scrolling the player no longer opens the lyrics**: any upward drag used to count as the swipe shortcut; it now takes a deliberate flick, judged on release.
- **A Connect switch no longer restarts the song**: when another device had taken playback and Myspoti takes it back, the position is remembered and restored if the page rolled back to the start.
- **The notification keeps up in the background**: the refresh loop waited for a device that had taken playback, which only a pull-back sets — so an app started in the background never refreshed it. It now runs whenever the service is up.
- **Local Files lists what other players list**: the query only took what Android's index calls music of 30 s or more, so a phone full of recordings or downloads showed "your audio files will appear here" while another player listed them (reported: 29 tracks). Everything over 20 s now counts, minus Ringtones/Notifications/Alarms/Android — 59 files listed on the test phone where 77 exist.
- **Remove a song from a playlist, and add it to another**: a playlist you can edit now offers « Remove from this playlist » in the song's own menu (with Undo), and « Add to another playlist » opens a picker of your playlists with a search field.
- **Stop all downloads**: one action cancels everything running or waiting **without deleting a single file** (« Remove all downloads » is still the separate, destructive one).
- **Updates on your terms**: a setting turns the automatic check off (it stays on by default) and « Check for updates now » is right there.
- **The mini player names your headphones**: Bluetooth icon and device name (or « Headphones » for wired) when the sound does not come from the phone.
- **Android Auto works from a cold start**: the car's tree is there at once and a browse or a play waits for the player instead of failing while it loads.
- **The player keeps its colour on AMOLED**: the tint from the cover's colour used to disappear in AMOLED mode; it is now there in both, as asked.
- **A song Spotify marks unavailable is still tried**, and if it really cannot play the app says « Not available in your region » instead of leaving a tap that does nothing.

- **Podcasts download without SpotiFLAC and play like in the stock app**: an episode now downloads with a free account — the file is the **publisher's own plain MP3** (`passthroughUrl`, resolved right before each attempt), fetched in chunks with resume, checked (type, header, size), encrypted and kept in the offline store under `episode:<id>`. Spotify exclusives (`passthrough = NONE`, Widevine-encrypted) are **refused with a clear message**, DRM is never attempted. A queue of its own, one worker, resumed at start-up.
- **Show and episode pages**: a header with the cover and its gradient, publisher/authors/narrators, rating, **Follow**, Episodes/Chapters and About tabs, newest/oldest sort, episode rows with "11 min left" and a "played" mark; the episode page has its actions (✓, download, share, ⋮, Play) and **"Mark as played / unplayed"**, written to the account's collection (so it follows you). An audiobook page is no longer empty: chapters plus authors and narrators.
- **A podcast player of its own**: −15 s / +15 s, speed 1 → 3×, a clock that toggles elapsed/remaining, sleep timer, no shuffle or repeat. Two causes of episodes stopping in the background are fixed: the autoplay guard paused episodes, and a resume the page ignored was never asked again.
- **The stock app's gestures**: tapping the active tab again scrolls **Home** and **Your Library** (list and grid) back to the top without reloading, tapping **Search** again focuses the field; tapping the **cover** in the player switches to an **immersive full screen** (controls folded into a strip), undone by another tap — the quick swipe to the lyrics still works.
- **Recents, as in the official app**: the entry leaves Your Library for the profile panel, under "Your recap". The page has a "Recents" header with back, **Music / Podcasts** pills, dated sections (Today, Yesterday, then the date) and rows **grouped by container** — "4 tracks played • EP • …", "9 tracks played • Playlist", "12 tracks added • Playlist" for Liked Songs (heart badge), an artist with their round picture, a Blend — 56 dp covers, a round chevron to **unfold** the container's tracks, a tap on the row to open it. The counts come from the page itself (groups, content type, "added" vs "played"), not a guess, and match the stock app's on the same account.

- **A bottom bar that looks like Spotify's**: the icons were declared bigger but a Material component clipped them to 24 dp, the tabs sat in the middle of the bar instead of spreading evenly, and the selected label could turn grey under a white icon. The bar now uses three equal tabs across the full width, 28 dp icons, 11 sp medium labels, Spotify's idle grey, and the selected tint on both icon and label — on top of the system gesture bar.
- **Signing in no longer lies**: Spotify's e-mail step sends the page back to open.spotify.com, and the app took that address for a session — so leaving it to read the mail ended on an anonymous player with nothing playable. The sign-in page now stays in front until a real token exists, the short grace only counts while the app is on screen, coming back re-reads the token, and an anonymous token sends you to the sign-in page instead of pretending.
- **The app presents itself like a real browser, consistently**: the user agent now carries the reduced version every desktop Chrome sends (no build number in it), the brand list follows the version the way Chromium builds it, and what is remembered per install is how far behind the WebView it sits — so the claim follows WebView updates instead of drifting.

- **Dragging a song to the edge of the queue scrolls the list**: the reorder used to work only among the visible rows; a drag near the top or bottom now scrolls the sheet (speed growing toward the edge) and the song can be moved across the whole queue.
- The log line `login=` (it only meant "the page is on a login URL") is now `session=signed-in|anonymous|login-page`, read from the token; a relayed request now carries the page's cookies and the browser's own transport headers.
- **Fewer needless reloads**: a page that misses one answer (a long render, a busy main thread) is no longer taken for a dead one — the reload waits for two silent ticks in a row, so a short hiccup does not cost a full page reload.
- **An episode stuck at its end goes on to the next one** instead of starting again from 0:00 (the stall recovery only knew songs).
- **Spotify's colours everywhere, and smoother motion**: switches, sliders, radio buttons, dialogs and spinners took the phone's wallpaper colours (or Material purple); they now use Spotify's green and greys. Covers fade in instead of popping, play/pause morphs instead of swapping, the mini player's colour cross-fades from one song to the next, the podcast player takes the cover's colour, unfolded Recents rows slide in, and the bottom bar's fade is dense enough that covers no longer show through the tab labels. The episode page's Play button now turns into Pause while it plays.

## 2.0.0-beta.8

- **SpotiFLAC**: when it is not verified (or the verification lapsed), Downloads and any download open the verification first, then the songs download; its page is full screen (Retry and Skip were hidden under the mini player); sessions follow SpotiFLAC Mobile's rules (renewed once, in their last hour, and a download refused because another one just renewed it is sent again), so many downloads at once no longer end the verification; you are told when it must be done again.
- **Automatic downloads wait for Wi-Fi**: downloaded lists keep in step only on Wi-Fi; a download you start on mobile data goes ahead with a warning.

## 2.0.0-beta.7

- **Music that keeps playing**: a frozen player page is caught and reloaded in seconds, and the song goes on where it was; no more silent songs after a skip, "previous" or an ad; play right after launch works.
- **Skips about three times faster** (~0.8 s from tap to sound instead of ~2.5 s), and much less work in the background: far fewer calls to the player page and to Spotify.
- **Ads**: an ad that gets through is silent, and ad breaks are shorter.
- **Myspoti plays on this phone again** when the Spotify app (or another device) took playback without being picked here; free accounts refused by Spotify in some countries get a fallback and a message.
- **Canvas**: the player opens straight on it, with a smooth fade when it is still loading; tap it to watch it alone. No more flashing buttons.
- **Faster artist pages and playlists**; your **liked songs by an artist** come first and open their own page; hearts are right on long lists.
- **Smart shuffle** keeps the song going, adds songs to every playlist and has its own icon.
- **New**: followers and following on profiles, episodes in playlists, unavailable songs greyed out, fast scrollbar, share as image (Instagram story), swipe up for the lyrics, foldable-friendly player.
- **Settings**: autoplay, accent colour, screen rotation.
- **New languages**: German, Spanish, Portuguese and Greek.
- **GrapheneOS**: the player loads with "secure app spawning" on.
- **GitHub Sponsors**: support Myspoti on GitHub Sponsors too, next to Ko-fi.

## 2.0.0-beta.6

- **Fewer ads abroad**: ads from other countries' ad servers are blocked, sponsored playlists and promotion shelves are hidden; ads are recognised even when they look like songs; an ad that still gets through is muted and skipped.
- **Steadier player**: play, pause and skips go one at a time (fast taps no longer jam it), and a song that did not start is asked again.
- **No more "pop" between songs**: a very short fade on every skip.
- **Smart shuffle from the player**: tap shuffle twice on a playlist or Liked Songs.
- **Remote control**: with another device playing, the notification and the slider keep up.
- **Sleep timer "end of track"** works with episodes, local files and repeat one; artist pages load the whole discography.
- **Artist discography** (Releases) shows albums and singles again.
- **Long names fit**: long playlist names and artist mixes no longer push the layout; big titles shrink to fit, cards in a row keep the same height.
- **A pause stays a pause**, even right at the end of a song.
- **Downloads are safe**: a damaged download list no longer deletes your downloaded songs.
- **Changes Spotify refuses are undone on screen** (likes, playlist visibility), with a message.
- **Search** keeps your query when you come back, and says when it is loading, empty or failed (with Try again). Artist and profile pages can be reloaded too.
- **Jam**: join with a copied link; sharing an episode works.
- **Logout** stops everything (local songs, video, notification); the data saver applies from launch.
- Player buttons are named for TalkBack.

## 2.0.0-beta.5

- **Encrypted downloads**: downloaded songs only play in Myspoti, on your phone.
- **Offline queue**: the queue of downloaded songs shows what really plays next, and can be edited.
- **Downloaded songs are no longer reported to Spotify**: no more album starting over a downloaded song.
- **In-app updates**: download and install without leaving the app.
- **Jam QR scan** no longer crashes; a banner tells when downloads need the SpotiFLAC verification.
- **Your playlists, edited in the app**: name, description, cover (from your photos), public, private or collaborative, delete.
- **Profiles**: search people, open a profile (followers, public playlists), follow; a playlist's owner opens theirs.
- **More from Spotify**: "Don't play this artist", save episodes, search suggestions, "More like this" under albums, library sorted by recents or recently added, pin and move items into folders.
- **Sort in both directions** (tap the chosen sort again), remembered for each playlist.
- **Fixes**: AMOLED black everywhere, lists no longer end under the mini player, full-screen music videos show, the Spotify account page stays under the status bar, "Saved in" confirms each change, fast skips no longer jam the player, no white screen on phones in light mode.
- **Security and reliability fixes** (Android Auto, library pages, logout, links, video lookups).

## 1.1.1

- **Data saver** (profile menu): on mobile data Myspoti uses no data at all. Only downloaded songs and Local Files play, downloads wait for Wi-Fi, and the Spotify player comes back on its own on Wi-Fi.
- **Find in a list**: search inside Liked Songs, a playlist or Local Files (title, artist or album).
- **Your Library**: moving a playlist (hold, then drag) works, in the list and in the grid; the drag stopped as soon as it started.
- **Settings** open in full, so the list scrolls without moving the sheet.

## 1.1.0

- **Downloads**: download a song (from its menu), an album, a playlist or Liked Songs, and listen without a connection, from **Downloaded** in Your Library or from the album or playlist page.
  - The audio comes from YouTube Music, as YouTube serves it (no re-encoding). Each song is checked against the original recording; when none matches, the song is marked as not downloadable instead of saving the wrong one.
  - Files stay inside Myspoti. A downloaded album or playlist stays in step: songs added to it are downloaded, songs that left it (a renewed Blend, a removed song) are deleted, unless another downloaded list or your own download keeps them.
  - Once a list is downloaded, its button becomes a bin. In Downloaded, swipe a song from right to left to remove it, or remove everything from the profile menu.
- **Folders**: Your Library shows your Spotify folders and opens them level by level. The + at the top creates a playlist, a folder (a real Spotify folder) or a playlist on this device; a folder can be renamed.
- **Sort and reorder Your Library**: sort by custom order, alphabetical or creator; hold a playlist, then drag it to move it (kept on this phone). Liked Songs, Local Files and Downloaded stay on top.
- **Local files in playlists**: the + of a song in Local Files adds it to a playlist on this device, or to one of your Spotify playlists, under **Added on this device** (Spotify can't receive phone files, so they stay on the phone).
- **The + of a song**: the first tap saves it in Liked Songs; tapping the green check then opens **Saved in** to add it to your playlists. Saved in only lists the playlists you can change, and says so when Spotify refuses a change.
- **Player**: pull it down from the top to close it, like the back button.
- **Go to song radio** in every song's menu (player, search, playlists…).
- **Music videos**: a title with an apostrophe ("J'SAVAIS") no longer gets the clip of another song; instrumental uploads are skipped.
- **Home** in the bottom bar always opens Home.
- **Search**: playlists in the results, and filters for songs, artists, albums and playlists.
- **Podcasts and audiobooks are hidden for now**; they will come back in a later version.
- **Artist pages**: the whole discography, not only the releases Spotify highlights.
- **Language**: French on a French phone, English on any other, with no more mixed languages. **App language** in the profile menu picks another one (Spotify's labels are translated, Myspoti's own texts stay in English).
- **Steadier and lighter player**: the hidden Spotify player stays on a tested version kept on the phone, so a Spotify website update can no longer break the app overnight, and it no longer loads covers, Canvas loops and fonts nobody sees (about half the memory and a quarter of the requests at startup).
- **Restart the player** in the profile menu, for when the music stops responding.
- **Battery saver**: Myspoti's own saver is independent of Android's (which already lowers the screen rate) and only follows its switch. The AMOLED theme is its own choice too, and returning to the app no longer looks up a music video for nothing.
- **Crossfade**: no background work when it is off, and the setting is kept when the player reloads.
- **About** in the profile menu: the version, the [Discord server](https://discord.gg/jXKnGVFnGS) and the source code.
- **Support Myspoti**: Myspoti is free and has no ads; you can now support it on Ko-fi from the profile menu or About. A short reminder appears a day after installing this version, then every 2 weeks; "No thanks" closes it, and nothing is locked behind a donation.
- New versions are checked every 3 hours instead of once a day.
- Your Library still opens Local Files and Downloaded without a connection, and the notification shows the cover of local and downloaded songs.

## 1.0.4

- **Local Files**: a folder in Your Library, right under Liked Songs, with the music stored on your phone. It plays in the app like the rest (player, mini player, notification, lock screen, headset buttons).
- **Spotify Connect**: the notification now follows track changes on the other device; it could stay on the previous song.
- Fewer updates from the player while it plays on another device (less CPU and battery).
- No like button on local files.
- One more Spotify ad server blocked.
- The update window shows what's new.

## 1.0.3

- **Spotify Connect**: music no longer jumps back to the phone or stops by itself.
  - Playing from Liked Songs goes to the device that is actually playing.
  - Swiping the app away no longer pauses a Connect device.
  - A Connect session closed by the system no longer pulls playback back to the phone.
- **Crossfade** (Settings, 0–12 s): the end of a track fades out and the next one fades in.
- **Background playback**: Myspoti asks once to lift battery optimization, so music and Connect keep going with the screen off. Also in Settings.
- **Android Auto** works again: Liked Songs, playlists, albums, artists, search and voice play.
- **Android 10 and 11** are supported.
- The update window matches the app's style.

## 1.0.2

- New welcome screen before signing in, and a new crash screen.
- Every screen follows the phone's language (official labels in 73 languages, English and French for Myspoti's own texts).
- New icons, new notification icon, older screens removed.

## 1.0.1

- **Spotify Connect**: the notification keeps following the other device with the screen off.
- Reopening the app no longer moves playback back to the phone.

## 1.0.0

- First release: Spotify with a free account and no ads, native interface, synced lyrics, official music videos, Spotify Connect.
