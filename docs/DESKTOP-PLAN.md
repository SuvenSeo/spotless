# Myspoti for Windows: feasibility, architecture and plan

Research written 2 December 2026 against the tree at `2.10.2` (`docs/PROJECT-STATE.md` was last
updated at 2.9.2). Scope: **Windows 10 and 11 only** — one installer, one architecture, no macOS or
Linux. It answers one question — *can this be a Windows app, looking and behaving like the phone one,
without rewriting the product?* — and then says what it would cost, in what order, and what would
kill it.

Everything below is either measured on this repository, quoted from a vendor document with a link, or
labelled **INFERENCE** where it is a judgement. The one measured binary claim (§7, size and packaging)
comes from a probe built on the research machine.

---

## 1. The answer

**Yes, and Windows is the cheap place to do it.** Narrowing to one OS removes the two most expensive
parts of a cross-platform port — Apple notarisation and three ways of publishing to the operating
system's media panel — and it makes the best host available: **WebView2**, which is already on every
Windows 11 machine and most Windows 10 ones, is Edge under the hood, and supports the DevTools protocol
the repo's host is built on.

The engine does not need rewriting. `:api`, `:api-spotify`, `:automix`, `:extensions`, `:extensions-cli`
and `:host-cdp` are `kotlin.jvm` modules with no Android in them, and they build and test today on a
plain JVM with no Android SDK:

```
./gradlew :api-spotify:test :automix:test :extensions:test :extensions-cli:assemble
→ BUILD SUCCESSFUL in 3m 09s, no Android SDK present
→ :api-spotify  247 tests, 0 failures
→ :automix + :extensions  408 tests, 0 failures
→ :host-cdp:jar, :extensions-cli:distZip built
```

That is the whole Spotify engine — 179 GraphQL operations, the 89 page services, the bridge protocol,
the ad/state-machine rules, AutoMix, the Rhino extension sandbox — running on a desktop already.
`:host-cdp` has **zero** `import android` lines ([CdpHost.kt:3-27](../base/host-cdp/src/main/kotlin/app/myspoti/host/cdp/CdpHost.kt)):
it drives the Web Player over the DevTools protocol, and the repo's live API tests have been running
that way since the Spotify engine was written.

Two things are not portable: `:app` (110k lines, Compose on Android) and one file in `:host-android`,
`WebPlayerHost.kt` (1,157 lines).

| | Verdict |
|---|---|
| Product logic, API, models, extensions, AutoMix | Reused as-is. Verify, don't rewrite. |
| The Spotify Web Player host | Rewritten once (~400–600 lines), against WebView2 or Edge — and *simpler* than the Android one |
| The UI | Not redesigned; re-plumbed. ~11% of its lines compile untouched, ~74% are mechanical, ~15% need real work |
| Playback (DRM) | Works if the page runs in WebView2 or Edge — both carry Edge's Widevine. Do not embed a self-built Chromium |
| Media keys, now-playing panel | Solved on Windows by existing Kotlin libraries (SMTC), no C code needed |
| Packaging | MSI or `.exe`, per-user, no certificate required to be usable — only to avoid SmartScreen |
| **Effort to a Windows beta at parity** | **~10–14 engineer-weeks** (a solo part-time maintainer: 3–4 months) |

The one-sentence version: **on Windows this is a port of the shell, not of the product — and the shell
is where the platform-specific work always was.**

---

## 2. What is actually being ported

Today's structure ([settings.gradle.kts](../base/settings.gradle.kts)) maps onto a Windows build like
this:

| Module | Lines | Today | On Windows | Fate |
|---|---:|---|---|---|
| `:api` | 1,143 | `kotlin.jvm` | unchanged | **reuse** |
| `:api-spotify` | 10,848 | `kotlin.jvm` | unchanged | **reuse** |
| `:automix` | 6,953 | `kotlin.jvm`, ONNX via `onnxruntime` (the JVM build is already wired in [automix/build.gradle.kts:15](../base/automix/build.gradle.kts)) | unchanged | **reuse** |
| `:extensions` | 8,858 | `kotlin.jvm`, Rhino | unchanged | **reuse** |
| `:extensions-cli` | 1,236 | `kotlin.jvm` | unchanged | **reuse** |
| `:host-cdp` | 1,031 | `kotlin.jvm`, Chrome over CDP | becomes the production host, attaching to WebView2 or Edge | **extend** |
| `:host-android` | 5,477 | Android WebView + service | only `WebPlayerHost`'s behaviour is wanted; ~4,500 lines are Android platform (media session, notification, relay, proxy, cronet, logbook) | **rewrite thin, delete the rest** |
| `:app` | 102,637 main (110,482 with tests) | Compose for Android | new `:windows` Compose Multiplatform app + `:ui` shared module | **re-plumb** |

Three seams carry the design:

1. **`BridgeHost` is three members** — `evaluate`, `evaluateValue`, `messages`
   ([BridgeHost.kt:19-32](../base/api-spotify/src/main/kotlin/app/myspoti/spotify/bridge/BridgeHost.kt)).
   The contract between the app and Spotify's page is *tiny*, and `CdpHost` already implements it in
   145 lines.
2. **`MyspotiRuntime`** ([MyspotiRuntime.kt](../base/host-android/src/main/kotlin/app/myspoti/host/android/MyspotiRuntime.kt))
   is one singleton that wires host → `SpotifyApi` → the app. Windows needs a sibling,
   `WindowsRuntime`, not a redesign.
3. **`Graph`** ([Graph.kt](../base/app/src/main/java/com/music/spotui/di/Graph.kt)) is a 49-line
   service locator whose only Android dependency is `Application`. Point it at a `Platform` interface
   and the whole view-model/data layer of the UI becomes platform-free.

### 2.1 The bridge does not assume Android

Audited file by file. `player-bridge.js` (843 lines) already speaks two channels — the Android
message listener `MyspotiHost` and the CDP binding `__mspHostPost` — with no user-agent sniffing and
no Android-specific timing; only its comments mention the WebView. The Android-shaped code around it
exists to compensate for WebView *artefacts*, and it disappears rather than porting:

| Android code | Lines | Why it exists | On Windows |
|---|---:|---|---|
| `ControlRelay` | 942 | Every WebView request carries `X-Requested-With: <package>`; Spotify acknowledges Connect commands carrying it and never delivers them. The relay re-issues command requests from the app without it | **deleted** — neither WebView2 nor Edge sends that header |
| `MediaProxy` | 102 | Remove the same fingerprint from audio requests. Currently `ENABLED = false` ([MediaProxy.kt:72](../base/host-android/src/main/kotlin/app/myspoti/host/android/MediaProxy.kt)) | **deleted** |
| `CronetStack` | 110 | Chromium network stack for pre-Android-14 WebViews | **deleted** |
| `Fingerprint` | 157 | Draws a per-install browser identity so every Myspoti does not look identical | **deleted** — WebView2/Edge *is* the identity |
| `WebPlayerHost` | 1,157 | Page lifetime, DRM grant, licence-429 holding, login, reloads | **reimplemented thin** (~400–600 lines) |

So the Windows host is not a port of 4,800 lines; it is a smaller, cleaner thing. The one part that
is genuinely hard to replace is not the protocol — it is **page ownership**: every self-healing path
in `WebPlayerHost` assumes a view it can destroy and rebuild. Over CDP you own a socket to somebody
else's browsing context, and when it goes away you get `Inspector.detached` and a reconnect
(**INFERENCE**, derived from the code's own repair paths and CDP's event model).

---

## 3. The make-or-break question: who runs the Web Player

Myspoti never decrypts anything. The page asks for EME and the browser's Widevine CDM answers.
`docs/api/CAPTURE-MAP.md:26-27` records the licence pair
(`widevine-license/v1/application-certificate`, `…/audio/license`) as "handled by the browser CDM". So
the question is exactly: *which process has a Widevine CDM that Spotify's licence server will accept?*

On Windows there are four answers, and only two of them are worth building:

| Host | CDP | Widevine for Spotify | Present on the machine | Licence | Verdict |
|---|---|---|---|---|---|
| **WebView2 (Evergreen runtime)** | yes | **very likely** — see below | included in Windows 11, "vast majority" of Windows 10 | Microsoft EULA, not redistributed by us | **primary, pending a spike** |
| **Edge or Chrome over CDP** | yes | **yes** — the real component-updated CDM | Edge ships with Windows | free | **fallback, already working** |
| WebView2 Fixed Version runtime | yes | unproven, and PlayReady is known broken in it | shipped by us | — | avoid |
| JCEF/CEF in a Compose window | yes | **no** | — | BSD engine, Google CDM licence | cannot play |
| Stock Electron | yes | **no** | — | MIT | cannot play |

Why WebView2 is the primary candidate, not a footnote:

- The **Evergreen runtime is part of Windows 11**, and Microsoft states "the vast majority of Windows
 10 devices have the WebView2 Runtime installed already", with a ~2 MB bootstrapper for the rest
  ([distribution docs](https://learn.microsoft.com/en-us/microsoft-edge/webview2/concepts/distribution)).
  That is a far better dependency story than "the user must have Chrome".
- It **is** Edge's engine, so it carries Edge's Widevine. A Microsoft engineer on the Teams/DRM thread:
  "WebView2 uses a runtime bundled with the Edge browser, which already meets the Widevine
  specifications … it does support Widevine out of the box"
  ([live-share-sdk#14](https://github.com/microsoft/live-share-sdk/issues/14)). Microsoft's own WinUI 3
  issue tracker tells media developers to use WebView2 *because* the native path has no DRM
  ([microsoft-ui-xaml#10918](https://github.com/microsoft/microsoft-ui-xaml/issues/10918)).
- EME in WebView2 works **when the Spotify page is the top-level document**, which is exactly how this
  app uses it. The known failure mode is a cross-origin iframe missing
  `allow="encrypted-media"` ([msteams-docs#14456](https://github.com/MicrosoftDocs/msteams-docs/issues/14456)) —
  irrelevant to a page we load directly.
- It supports the DevTools protocol, so `CdpHost` needs no rewrite: start the environment with
  `WEBVIEW2_ADDITIONAL_BROWSER_ARGUMENTS=--remote-debugging-port=9222`
  ([Microsoft's VS Code guide](https://learn.microsoft.com/en-us/microsoft-edge/webview2/how-to/debug-visual-studio-code), [Playwright's WebView2 guide](https://playwright.dev/docs/webview2)).

What is **not** proven: no vendor document says Spotify's licence server accepts a WebView2-embedded
CDM, and one open feature request claims Widevine is missing from WebView2
([WebView2Feedback#4828](https://github.com/MicrosoftEdge/WebView2Feedback/issues/4828)). The evidence
above points the other way for the Evergreen runtime, and the request may be about the Fixed Version
runtime. **This is a half-day experiment, and it is M0.**

Two hazards specific to WebView2, both avoidable:

- **Never pass `--disable-component-update`.** Chromium's component updater is what keeps Widevine
  current, and the warning is documented in the field: with it off, "Widevine DRM won't self-update …
  protected video playback (Netflix/Spotify Web/etc.) may not work"
  ([WebView2 setup notes](https://rostacik.net/2026/05/03/things-you-might-consider-as-part-of-your-webview2-setup/)).
  An old CDM is precisely this repo's documented 403 mode (`Widevine.kt:3-24`).
- **Do not hide the view in a way that suspends it.** WebView2 exposes `TrySuspend`; the host must
  never call it while playing, and should pass
  `--disable-backgrounding-occluded-windows --disable-renderer-backgrounding` so an invisible view keeps
  its timers. Audio playback is already exempt from Chrome's throttling
  ([timer throttling](https://developer.chrome.com/blog/timer-throttling-in-chrome-88)), but the bridge's
  polling must not rely on being lucky.

**If the spike fails, the fallback costs nothing:** the app launches Edge with
`--remote-debugging-port` on its own `--user-data-dir` and attaches `CdpHost`, which is what the repo
already does today. Since Chrome 136, remote debugging on the default profile is ignored
([Chrome 136](https://developer.chrome.com/blog/remote-debugging-port)), so a dedicated profile is
mandatory either way — which is also the isolated Myspoti session you want. The only UX loss is that
the one-time Spotify sign-in happens in a visible Edge window instead of inside the app.

---

## 4. Recommended architecture

```mermaid
flowchart LR
    subgraph App["Myspoti.exe — JVM, Compose Multiplatform"]
        UI[":windows — Compose UI<br/>the phone UI, re-plumbed"]
        API[":api-spotify<br/>SpotifyApi · bridge protocol<br/>GQL · ad rules"]
        HOST[":host-cdp<br/>CdpHost: evaluateValue,<br/>lifecycle, reconnect"]
        WV[WebView2 view<br/>hidden behind the UI<br/>+ --remote-debugging-port"]
        PRES[Tray · SMTC · single instance<br/>close-to-tray · autostart]
        UI --> API --> HOST
        UI --> PRES
        HOST -- "CDP WebSocket" --> WV
    end

    WV --> SPOT["open.spotify.com<br/>+ Edge's Widevine CDM"]
    SPOT -- "EME audio, decrypted in WebView2" --> SPK((Speakers))
```

Playback path, end to end:

```mermaid
sequenceDiagram
    participant App as Myspoti.exe
    participant WV as WebView2 (hidden view)
    participant P as Web Player page
    App->>WV: create environment with --remote-debugging-port
    App->>WV: GET /json/list, attach WebSocket
    App->>P: Runtime.addBinding("__mspHostPost"), Runtime.evaluate(bridge JS)
    P-->>App: {"type":"ready"} then {"type":"state"} every ~1s
    App->>P: Runtime.evaluate('Myspoti.call(id,"player.play",…)')
    P->>P: asks EME for Widevine, plays
    P-->>App: {"type":"result","ok":true} + state
```

### Components

**`:windows`** — a `org.jetbrains.compose` application: one window, the existing UI moved into a `:ui`
multiplatform module, plus a hidden WebView2 surface, a tray icon, and a first-run screen that explains
what is being launched. Windows pipeline: remember size and position, close-to-tray, single instance
via a named mutex, autostart through the `HKCU\…\Run` key, `spotify:` / `open.spotify.com` link
handling through `HKCU\Software\Classes` (no admin needed).

**`:host-cdp` (extended)** — `CdpHost` already opens the tab, binds `__mspHostPost`, and blocks ad
hosts via `Fetch.enable` patterns ([CdpHost.kt:114-141](../base/host-cdp/src/main/kotlin/app/myspoti/host/cdp/CdpHost.kt)).
It needs three local additions: `evaluateValue` (so a dead bridge fails immediately instead of after a
20 s timeout), page-lifecycle events (`Inspector.detached`, target closed), and a re-attach loop.

**WebView2 embedding** — WebView2 is a native window, so it is hosted as a child HWND over the Compose
window and kept invisible except during sign-in. This is proven work, not research: several JVM
libraries already do it through a small native bridge —
`com.saralapps:composemultiplatformwebview` (JNA + `NativeWebView.dll`),
`io.github.kdroidfilter:composewebview`, and Nucleus's WebView2 `CompositionController`
([ComposeMultiplatformWebview](https://github.com/saral-apps/ComposeMultiplatformWebview),
[Nucleus ComposeNativeWebview](https://github.com/NucleusFramework/ComposeNativeWebview)). **INFERENCE:**
expect to vendor or fork one of them rather than depend on it; they are young, and a hidden, always-
running view with a CDP port is not their tested path.

**Media presence** — this is now a solved Windows problem with existing Kotlin code, not a native
project. `Selemba1000/JavaMediaTransportControls` publishes metadata to SMTC and receives media keys
([repo](https://github.com/Selemba1000/JavaMediaTransportControls)); the Nucleus framework ships the
same thing as a JVM module ([media controls docs](https://nucleusframework.dev/en/docs/os/media-control/)).
Either gives title/artist/cover in the Windows media flyout, play/pause/next/previous from hardware
keys, and the Windows 11 now-playing overlay for roughly a week of integration.

---

## 5. UI reuse, honestly numbered

Method: rule-based classification of all 238 files in `ui/` (66,274 lines) by imports, then a hand-read
of the ten largest screens to check the rule. "Rewrite" means the file contains `AndroidView`,
`android.webkit`, Media3, `RuntimeShader`/`RenderEffect`, Palette, or an Activity/AppWidget surface.

| Bucket | Files | Lines | Share of `ui/` |
|---|---:|---:|---:|
| (a) compiles unchanged on Compose Multiplatform | 59 (24.8%) | 7,180 | 10.8% |
| (b) needs a seam or a mechanical swap (`LocalContext`, `R.*`, Glide, `BackHandler`) | 143 (60.1%) | 49,045 | 74.0% |
| (c) needs a real rewrite of a section | 36 (15.1%) | 10,051 | 15.2% |

**So: ~85% of the UI's *design and layout* survives, ~11% of its *lines* compile untouched, and the
honest cost sits in bucket (b) — which is repetitive, not creative.** The two numbers that set its
size are **85 files using `LocalContext`** and **171 files using `R.*`**.

What is already good news:

- The UI is 96% pure Compose: 7,122 of 7,402 androidx imports are `androidx.compose.*`. `import
  android.*` appears in 158 of 421 app files, and the flagship screens are clean — `SearchScreen.kt`
  (1,028 lines) has zero `android.*` imports, `ImmersivePlayer.kt` (1,799) has none either.
- **It is already a desktop-shaped app.** `WindowSize.kt` implements Material window size classes and
  the manifest opens in a 1100×760 resizable freeform window with `configChanges` so layouts follow a
  drag; there is even a right-click path (`isSecondaryPressed`,
  [WindowSize.kt:101](../base/app/src/main/java/com/music/spotui/ui/components/WindowSize.kt)). The app
  was designed for DeX and tablets, which is most of the work of being a Windows app.
- **The visual language has already shipped on Compose Desktop.** The Immersive look is ported from
  BitChord, whose header on 69 files names a KMP source tree (`sharedUi/src/jvmSharedMain/...`), and
  BitChord shipped Compose Desktop builds for Windows through v1.8 — "on Windows: Mica/Acrylic sidebar,
  native window drag, media keys and the volume flyout"
  ([v1.8](https://github.com/kushagrasinghx/BitChord/releases/tag/v1.8)). It was then discontinued
  without a published reason ([#1385](https://github.com/kushagrasinghx/BitChord/issues/1385)), which is
  a caution about *maintenance*, not about feasibility.

Blockers, in dependency order — five one-off infrastructure tickets and then a sweep, not 40 screen
tickets:

| # | Blocker | Evidence | Cost |
|---|---|---|---|
| 1 | No multiplatform module exists | `app/build.gradle.kts` is `com.android.application`; `MainActivity` is the only `setContent` | one-off, blocks everything |
| 2 | Foundations are `Context`-shaped | `Graph.kt:10` holds `Application`; 183 `context: Context` parameters; 46 prefs call sites; 20 Android-only initialisers | one-off seam (`Platform` + a prefs facade over `java.util.prefs`), then mechanical |
| 3 | Resources: 568 files, 73 locales, 1,588 strings, 4 variable fonts, `R` used in 171 files (2,928 refs) | `base/app/src/main/res` | one-off, scriptable (`Res.string.` rewrite + directory move) |
| 4 | `material-icons-extended` has **no desktop artifact past 1.7.3**; 77 files, 171 icons | Maven Central | one-off: vendor the vectors or pin |
| 5 | Imaging: Glide compose is `.aar`-only (99 call sites); `androidx.palette` (2 files) | Maven Central | Coil 3 swap behind one wrapper; Palette → small k-means |
| 6 | Platform surfaces: the Liquid-Glass backdrop is AGSL (`RuntimeShader`, 11 files); Media3 `PlayerView` for Canvas video; 5 `AndroidView` sites; `AccountBrowser` activity; AppWidget; TV screens | `ui/immersive/shell/backdrop/`, `PlayerScreen.kt:1197` | shader → SkSL is one file + shader strings; the rest are per-surface |

Two dependencies can be deleted before the port starts: `androidx.mediarouter:1.8.1` is declared but the
only call site uses framework `android.media.MediaRouter2`, and `glance-appwidget` has zero Kotlin usage
(the widget is `RemoteViews`).

---

## 6. Parity on Windows: what the app loses and what replaces it

| Android capability | Where | Windows fate |
|---|---|---|
| Haptics (14 files) | `ui/components`, `immersiveClickable` | **dropped**; no equivalent, no loss |
| Android Auto, Android TV / leanback (1,446 lines, `ui/tv`) | `xml/automotive_app_desc`, `ui/tv` | **dropped**; those are other screens on other hardware, not a Windows surface |
| Media notification + foreground service | `PlaybackService.kt` (793) | **tray icon with a now-playing menu**; close-to-tray keeps playback alive |
| Media session, lock screen, headset buttons, Bluetooth buttons | `MediaSessionCompat`, `HeadsetButtons.kt` | **SMTC** (Windows media flyout + hardware media keys) through JavaMediaTransportControls or Nucleus — one library, no native code |
| Chromecast (hand-rolled CastV2, 1,551 lines) | `cast/` | **dropped** — Spotify Connect, which lives in the page, covers remote playback |
| Home-screen widget (RemoteViews) | `widget/` | **dropped**; the tray menu and the taskbar are the equivalents |
| Picture-in-picture, `ScreenWatch` | manifest, `ScreenWatch.kt` | **replaced by a resizable window and Windows snap** |
| Battery exemption, wake locks, energy policy | `power/`, `MyspotiApplication` | **dropped**; Windows does not suspend an app that is playing audio |
| QR code scanning (invite, support links) | `play-services-code-scanner`, zxing | **dropped**; paste the link, or open it in the app via the `spotify:` handler |
| Share sheets, FileProvider | `AboutSheet`, invites | Windows share sheet / clipboard |
| In-app APK updater | `UpdateChecker`, `AppUpdater` | same GitHub check, an asset matcher for `.msi`/`.exe`, and a self-replace in place |
| adb CLI (`com.music.spotui.cli`) | `cli/` | **dropped** |
| Downloads / offline store | `data/offline`, `OfflineStore` | **kept** — `%APPDATA%\Myspoti\downloads`, with a file picker for local files |
| Extension sandbox (Rhino, 8,858 lines) | `:extensions` | **kept unchanged**, already plain JVM |
| Equaliser, loudness, crossfade of local files | Media3 `AudioProcessor`s | **rewrite on VLCJ or ffmpeg** — the one audio feature with no free port |
| Canvas music video | Media3 `PlayerView` | **rewrite** (VLCJ, or a second hidden WebView2 showing YouTube) |

Two of these deserve emphasis, because they are the ones a user notices: **music videos and the
equaliser on local files need a new audio backend**, and **SMTC is the only integration that needs a
library you would not otherwise use**. Everything else is either dropped harmlessly or reimplemented in
Kotlin.

---

## 7. Packaging, release and updating on Windows

| Step | Tool | Notes |
|---|---|---|
| Image | `createDistributable` (Compose Desktop) | jlink runtime + app jars. A hello-world build measured **130 MB** (83 MB runtime, 46 MB jars) on the research machine; expect **~150–200 MB installed, 60–100 MB installer** for the real app (**INFERENCE**) |
| Installer | `packageMsi` / `packageExe` → jpackage + WiX 3 | Must be built on Windows; jpackage does not cross-compile ([Oracle](https://docs.oracle.com/en/java/javase/25/jpackage/packaging-overview.html)) |
| Install scope | `--win-per-user-install` | No admin prompt. `--win-upgrade-uuid` gives the MSI a stable identity so a new version upgrades in place instead of stacking |
| Signing | `signtool` with an OV/EV certificate, or Azure Artifact Signing | Optional to *work*, needed to avoid SmartScreen's "unrecognised app" wall ([SmartScreen](https://learn.microsoft.com/en-us/windows/security/operating-system-security/virus-and-threat-protection/microsoft-defender-smartscreen/)) |
| Updates | the existing GitHub Releases check | `UpdateChecker` already reads `/releases/latest` for `UPDATE_REPO` and matches asset names ([UpdateChecker.kt:108](../base/app/src/main/java/com/music/spotui/data/api/UpdateChecker.kt)); only the matcher changes. A per-user install can replace its own files, so v1 is a self-replace without an installer, and update4j is the upgrade path if signed in-place updates become worth it |

**Releases stay where they are** — GitHub Releases on `SuvenSeo/Myspoti`, with
`Myspoti-<v>-win-x64.msi` (or `-setup.exe`) beside the existing APKs and the `git archive` source zip.
`PROJECT-STATE.md` notes releases are cut locally because the tag job's keystore secrets are unset; the
same stays true for the Windows artefact unless a `windows-latest` runner is added, and the build there
is a single job, not a matrix.

### GPL-3.0 obligations (checklist)

`LICENSE:1-2` is GPL **v3**, not AGPL, so §13's network clause does not apply; duties attach when a
binary is conveyed ([gnu.org/licenses/gpl-3.0](https://www.gnu.org/licenses/gpl-3.0.html)):

- [ ] Corresponding Source offered with every binary (§6) — the existing per-release source zip does this if it sits next to the download and covers the exact tag
- [ ] Modified-version notice (§5(a)): the About box and the installer metadata must say this is a modified fork, with a date
- [ ] Appropriate Legal Notices in the UI (§5(d)): copyright, licence, no warranty, where to get source — `AboutSheet.kt` currently shows version, Discord, GitHub and Ko-fi, and **no licence text**
- [ ] `LICENSE` installed with the app (§4) and third-party notices shipped (`THIRD_PARTY_NOTICES.md`, `base/licenses/`); jpackage has `--license-file` for exactly this
- [ ] Bundled OpenJDK shipped with its own licence file (an aggregate, permitted by §5)
- [ ] No added restrictions in the installer/EULA (§10)
- [ ] **Do not ship a Widevine CDM or a self-built Chromium.** Using the WebView2 runtime that Windows already has keeps this an ordinary use of a system component; bundling a CDM is the one question with no good answer
- [ ] Trademarks: the GPL does not license Spotify's marks, and Spotify's design guidelines forbid using them in a product name ([design guidelines](https://developer.spotify.com/documentation/design)); keep the "unofficial, not affiliated" language in the app, the icon and the installer

---

## 8. Milestones

Each milestone has an exit criterion you can *see*. M0 is deliberately a half-day experiment, not a
milestone.

| # | Milestone | Work | Effort | Exit criterion |
|---|---|---|---:|---|
| **M0** | **Playback, proven** | A throwaway Compose Desktop window hosting WebView2, started with `--remote-debugging-port`; attach `CdpHost`; log `navigator.requestMediaKeySystemAccess('com.widevine.alpha', …)`; `player.play` | **0.5–1 day** | A real track audibly plays, `state` arrives every second, and `widevine-license/v1/audio/license` does **not** 403. If it does, fall back to Edge over CDP (§3) and re-measure |
| **M1** | Desktop skeleton | `:windows` module, `:ui` multiplatform module, `Platform` seam replacing `Context`, prefs facade, resources migration, icons, Coil | 3–4 weeks | The app launches on Windows, signs in to Spotify inside its own window, and Home + Search + player render and play |
| **M2** | Host parity | `evaluateValue`, lifecycle/reconnect, licence-429 holding, resume-after-reload, hidden-view tuning | 1–2 weeks | A whole listening session survives a page reload, a network drop and a WebView2 process restart, unattended |
| **M3** | UI parity sweep | The 143 bucket-(b) files: `LocalContext` → `Platform`, `BackHandler` → `ui-backhandler`, insets, Toast/intents, Palette → k-means, AGSL → SkSL | 3–4 weeks | Both looks (Classic and Immersive) work at 900×700 and 1600×1000, glass included |
| **M4** | Windows-native | Tray, close-to-tray, single instance, SMTC + media keys, autostart, `spotify:` links, local files, downloads folder | 2–3 weeks | Music plays with the window closed; the Windows flyout shows the track and media keys work |
| **M5** | Ship | MSI/EXE, updater, licence notices, icon and About, optional signing | 1–2 weeks | An installer on a clean Windows machine plays music and updates itself |

**~10–14 engineer-weeks to M5.** A solo maintainer working evenings: 3–4 months. The riskiest unknown is
not in that table — it is M0, which is half a day and answers the only question that can void the plan.

---

## 9. Risks, ordered by how likely they are to kill the idea

**1. Distribution kills it before marketing does (very likely, if it ships publicly).**
The exposure is not the Windows port; it is the ad machinery that already ships. Spotify's User
Guidelines forbid "circumventing or blocking advertisements or creating or distributing tools designed
to block advertisements" ([user-guidelines](https://www.spotify.com/us/legal/user-guidelines/)), and
Spotify told GitHub in November 2026 that a third-party Kotlin client "is also used to bypass Spotify
technological measures, including … Digital Rights Management tools, which allow users to avoid or
block advertisements"
([DMCA notice, 2026-11-12](https://github.com/github/dmca/blob/master/2026/11/2026-11-12-spotify.md)).
The statute theory is weak — ad audio is a plain unencrypted MP3 (`docs/api/ADS.md:30`), which is not
"descrambling or decrypting" under [17 U.S.C. §1201](https://www.copyright.gov/title17/92chap12.html) —
but a repository disable does not need a winning theory. ReVanced pulled its Spotify patch days after a
September 2025 notice ([announcement](https://revanced.app/announcements?id=15-spotify-dmca-notice-seeking-legal-help)),
and upstream `kota-zo/myspoti` now redirects to Orpheon, which **removed Spotify playback entirely** in
v1.0.0 ([releases](https://github.com/kota-zo/Orpheon/releases)) five days after those notices (the
timing is an inference; the removal is not). *Mitigation:* keep the Windows build private or
Premium-gated; drop the state-machine rewriting (`AdBlock.withoutAds`) before any public binary; the
fingerprint spoofing is already gone on this path, which is one fewer exhibit.

**2. WebView2's Widevine is unproven for Spotify (likely, and it decides the architecture).**
The evidence is indirect: Microsoft engineers say WebView2 has Widevine out of the box, Teams relies on
it, and Microsoft points media developers to WebView2 for DRM — but no vendor document promises
Spotify's licence server. *Mitigation:* M0 answers it in half a day, and the Edge-over-CDP fallback is
already implemented and already tested by this repo's live suite. Budget the fallback's UX cost (a
visible Edge window for the one-time sign-in), not its engineering cost.

**3. The host gap: you no longer own the page (likely, medium cost).**
The Android host's 1,157 lines are mostly *repair* — reloads, timeouts, renderer death, licence storms,
page-not-answering heuristics. Against WebView2 or Edge you get a socket, `Inspector.detached`, and
nothing else. Expect a month of real-world bugs that the phone's accumulated fixes hide.
*Mitigation:* port the *decisions* (`SpotifyPlayer.playOn`, `AdRecoveryRules`, the reload policy) and
re-derive the mechanics; treat M2 as at-risk, not as plumbing.

**4. Windows' invisible-surface trap (moderate, and specific to this design).**
A hidden WebView2 is exactly the situation where a browser stops working: suspended views, throttled
timers, occluded-window backgrounding. The phone already fought a version of this (its WebView lies
about visibility so the compositor survives). *Mitigation:* the visibility work is a checklist item in
M2 with a test — an hour-long soak with the window minimised, asserting the bridge's state messages keep
arriving.

**5. SmartScreen and antivirus (moderate, embarrassing).**
An unsigned installer from a GitHub release gets "Windows protected your PC", and a client that drives a
browser with a debugging port is a behaviour AV heuristics watch. *Mitigation:* sign the binary if the
budget exists (OV cert or Azure Artifact Signing), publish checksums, and expect a reputation lag even
so.

**6. Drift, in three directions (moderate, permanent).**
Spotify changes the Web Player; Microsoft ships a new WebView2 runtime; Compose Desktop's libraries lag
the Android BOM (`material-icons-extended` stops at 1.7.3 for desktop, and Material 2 is used as heavily
as Material 3). Every release is still one build and one smoke test on one OS — which is the real reason
Windows-only is the right scope. The cautionary data point is upstream: BitChord shipped Compose Desktop
and then discontinued it.

**7. "Exactly like the phone" is a promise the screen breaks (certain, cosmetic).**
A 1600×1000 window is not a 411 dp phone. The app has window size classes and DeX support, so it
degrades gracefully, but full-bleed players, bottom sheets and the tab bar will look like a phone
stretched — and the honest Windows answer (sidebar rail, two-pane library, hover states) is design work
nobody has scheduled. *Mitigation:* define "parity" as *behaviour* parity plus a layout pass in M3, not
pixel parity.

---

## 10. Do not do this

1. **Do not embed a self-built Chromium.** JCEF/CEF and stock Electron cannot play Spotify: no
   proprietary codecs, no CDM, and a `403` on the audio licence when someone rebuilt with them.
   WebView2 is different because it *is* the system Edge runtime — that distinction is the whole
   argument, and it is also why the Fixed Version runtime is not an option.
2. **Do not pass `--disable-component-update`.** It freezes Widevine, and an old CDM is this repo's
   documented 403 mode.
3. **Do not port `WebPlayerHost`, `ControlRelay`, `MediaProxy`, `CronetStack` or `Fingerprint`.** Four of
   the five exist solely because of WebView artefacts, and the fifth is a lie Windows does not need.
4. **Do not fork `:app` into a Windows module by copying 110k lines.** Extract `:ui` as multiplatform,
   keep one copy of every screen, and let the `Platform` seam do the work.
5. **Do not rewrite the UI in another toolkit** (Flutter, React, Electron-with-own-UI). That *is*
   rewriting the product, and it throws away the only thing that transfers cleanly: the design.
6. **Do not try to run the Android app in a box** (WSA, Waydroid, an emulator). No installer story, no
   tray, no media keys, enormous footprint, and WSA is gone.
7. **Do not drive playback headless** or in a genuinely occluded window. Keep the view mounted and the
   timers unthrottled.
8. **Do not add a download path** while porting. The project ships no download source by design
   ([README.md:147](README.md)); Windows, with a filesystem and a "Save as" reflex, is where that rule
   is easiest to break and hardest to defend.
9. **Do not ship a public, free-account, ad-blocking binary with the current README framing.** Risk 1 is
   not theoretical and it is not about Windows.
10. **Do not promise feature parity by name.** Haptics, Android Auto, TV, Cast, the widget and PiP are
    gone; say so in the first line of the Windows README.

---

## 11. What this research could not settle

- **No end-to-end playback test was run.** It needs a signed-in Spotify account and a browser with a
  real CDM, neither of which exists on the research machine. M0 is exactly that test.
- **WebView2's Widevine status has no vendor document either way.** The strongest evidence is a
  Microsoft engineer's statement about Teams and the Teams DRM roll-out; one open feature request
  contradicts it and may be about the Fixed Version runtime.
- **No JetBrains or Microsoft statement exists on embedding WebView2 in a JVM window driven over CDP.**
  The hosting libraries exist; a hidden, long-running view with a debugging port is not their tested
  path, hence the "vendor or fork" note.
- **The effort numbers are estimates** derived from the file/line split, not from a build. The two
  buckets that could move most are the resource migration (§5 blocker 3) and the hidden-view work
  (Risk 4).
- **The test suite is green only when one Gradle run owns the checkout.** Run alone,
  `:api-spotify:test` passed 247 tests in 3m09s with no failures. Two overlapping invocations against
  the same `build/` directory corrupted `test-results/test/binary` and produced spurious failures
  (`java.io.EOFException`, then `NoSuchFileException`) that vanished on a clean re-run. Not a defect,
  but a CI job that runs Gradle twice against one checkout would hit it.
- One contradiction inside the repo, noted while cross-checking: `base/api-spotify/README.md` lists
  podcasts and ads as live-test-covered and then says "Not covered yet: ads on free accounts …
  podcasts" at the end of the same file. The trailing line looks stale; nobody should treat either claim
  as current without running the tests.

---

## Appendix: sources

Repo evidence is linked inline. External sources, grouped:

- Windows host and DRM: [WebView2 distribution](https://learn.microsoft.com/en-us/microsoft-edge/webview2/concepts/distribution) ·
  [WebView2 debugging over CDP](https://learn.microsoft.com/en-us/microsoft-edge/webview2/how-to/debug-visual-studio-code) ·
  [Playwright + WebView2](https://playwright.dev/docs/webview2) ·
  [WebView2 setup notes](https://rostacik.net/2026/05/03/things-you-might-consider-as-part-of-your-webview2-setup/) ·
  [live-share-sdk#14 (Widevine in WebView2)](https://github.com/microsoft/live-share-sdk/issues/14) ·
  [microsoft-ui-xaml#10918](https://github.com/microsoft/microsoft-ui-xaml/issues/10918) ·
  [msteams-docs#14456](https://github.com/MicrosoftDocs/msteams-docs/issues/14456) ·
  [WebView2Feedback#4828](https://github.com/MicrosoftEdge/WebView2Feedback/issues/4828) ·
  [WebView2Feedback#2021](https://github.com/MicrosoftEdge/WebView2Feedback/issues/2021)
- Why embedded engines fail: [CEF #3820](https://github.com/chromiumembedded/cef/issues/3820) ·
  [CefSharp v121.3.70](https://github.com/cefsharp/CefSharp/releases/tag/v121.3.70) ·
  [CefSharp #4253](https://github.com/cefsharp/CefSharp/discussions/4253) ·
  [Widevine licence](https://chromium.googlesource.com/chromium/src/+/refs/heads/main/third_party/widevine/LICENSE) ·
  [Electron Widevine tutorial (archived)](http://web.archive.org/web/20250108140503/https://www.electronjs.org/docs/latest/tutorial/testing-widevine-cdm) ·
  [castlabs electron-releases](https://github.com/castlabs/electron-releases) ·
  [castlabs #80](https://github.com/castlabs/electron-releases/issues/80) ·
  [spotify/web-playback-sdk#7](https://github.com/spotify/web-playback-sdk/issues/7)
- Chrome behaviour: [timer throttling](https://developer.chrome.com/blog/timer-throttling-in-chrome-88) ·
  [Memory Saver](https://support.google.com/chrome/answer/12929150) ·
  [Chrome 136 remote debugging](https://developer.chrome.com/blog/remote-debugging-port) ·
  [Spotify web player help](https://support.spotify.com/us/article/web-player-help/)
- Compose desktop and Windows integration: [ComposeMultiplatformWebview](https://github.com/saral-apps/ComposeMultiplatformWebview) ·
  [Nucleus ComposeNativeWebview](https://github.com/NucleusFramework/ComposeNativeWebview) ·
  [JavaMediaTransportControls](https://github.com/Selemba1000/JavaMediaTransportControls) ·
  [Nucleus media controls](https://nucleusframework.dev/en/docs/os/media-control/) ·
  [jpackage](https://docs.oracle.com/en/java/javase/25/jpackage/packaging-overview.html) ·
  [SmartScreen](https://learn.microsoft.com/en-us/windows/security/operating-system-security/virus-and-threat-protection/microsoft-defender-smartscreen/) ·
  [update4j](https://github.com/update4j/update4j/wiki/Documentation)
- Legal: [Spotify User Guidelines](https://www.spotify.com/us/legal/user-guidelines/) ·
  [Spotify Terms of Use](https://www.spotify.com/us/legal/end-user-agreement/) ·
  [Spotify developer terms](https://developer.spotify.com/terms) ·
  [17 U.S.C. §1201](https://www.copyright.gov/title17/92chap12.html) ·
  [DMCA 2026-11-12](https://github.com/github/dmca/blob/master/2026/11/2026-11-12-spotify.md) ·
  [DMCA 2025-09-11](https://github.com/github/dmca/blob/master/2025/09/2025-09-11-spotify.md) ·
  [ReVanced announcement](https://revanced.app/announcements?id=15-spotify-dmca-notice-seeking-legal-help) ·
  [Orpheon releases](https://github.com/kota-zo/Orpheon/releases) ·
  [GPL-3.0](https://www.gnu.org/licenses/gpl-3.0.html) ·
  [Spotify brand guidelines](https://developer.spotify.com/documentation/design)
- Prior art: [BitChord v1.8](https://github.com/kushagrasinghx/BitChord/releases/tag/v1.8) ·
  [BitChord #1648](https://github.com/kushagrasinghx/BitChord/issues/1648) ·
  [BitChord #1385](https://github.com/kushagrasinghx/BitChord/issues/1385)
