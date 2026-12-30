# Spotless Android 16.0.0 release acceptance

Base: exact released eab2237b3a9e94396d75f0bfb215ebe24d3f45e7 / 15.0.15. Proposed package app.spotless.music, code 16000, stable version 16.0.0. Preserve signing certificate and ARM64, ARMv7, universal and TV asset routes. No Windows source changes. No aid for unofficial playback bypass.

This is the implementation map for all 48 distinct audit entries, not a claim that all gates passed. Record concrete evidence and remaining scope following integration. Priority describes the underlying finding, not current test status.

| ID | Priority | Work / evidence required |
|---|---|---|
| AU01 | P0 | Release owner: fault-scope-safe inventory and index writes, recoverable quarantine, account folder ownership, Retry in both settings looks. Mandatory compiled-app synthetic tests, repeat reopens, upgrade retention. |
| AU02 | P1 | Playback owner: durable in-session backup choice (Classic and Immersive), valid consent only for matching active request, resume/retry/next; reject stale action and strict FLAC fallback. Component and navigation action tests. |
| AU03 | P1 | Playback owner: retain per-occurrence positions/IDs for repeated recordings; play/shuffle/next including download, offline and Data Saver. |
| AU04 | P1 | Playback owner: device-file successor restorable, does not need Spotify identity; auto/manual transitions and inaccessible file behavior. |
| AU05 | P1 | Playback owner: retained queues before command acknowledgement; false/late acknowledgement and rapid conflicting edits preserve latest intent. |
| AU06 | P1 | **Physical verification**: no blank Samsung default expansion. Use owned fixture tones and controlled current S24 FE and S25 Edge route evidence; reference Spotify only through authorized listening. Not completed by source/JVM. |
| AU07 | P2 | Playback owner: show requested vs active compatibility state and apply through safe restart where required, including Classic. |
| AU08 | P2 | Playback owner: deterministic natural completion vs manual Pause/seek/repeat/next; no auto play after intentional user action. |
| AU09 | P2 | Playback owner: keep same source/recording/position on interrupted music and show reason plus recovery. Controlled interruption and retry, 50-track hardware/endurance separate. |
| AU10 | P2 | Release owner: retire v15 on-disk transient source answers; version/cache epoch and stale write tests, preserve same-session seeks; account switch clears. |
| AU11 | P2 | Release owner: exact-base plan, compressed/full estimates and space; consent before automatic fallback on metered connection; failure reasons, full signed fallback and reconstruction tests. |
| EN01 | P1 | Engineering: remove active/parked raw and derived history scoped to the account; ordinary switch preserves intended downloads and doesn't erase another profile. |
| EN02 | P1 | Engineering + UX: share track eligibility between looks and align visible list, counts and play scope; explicit and AI preferences must not silently disappear. |
| EN03 | P1 | Engineering: typed settings allowlist, include promised portable sound/visibility preferences, no identity/session state, deliberate exclusions. |
| EN04 | P1 | Engineering + playback: type-aware whole/fraction restoration; verify commits/rollback, safe upgrade read of legacy malformed AutoMix preference. |
| EN05 | P1 | Engineering + UX: preserve prior complete library state across partial mapping/unstable totals, resist false synced status, recover once complete. |
| EN06 | P2 | Engineering: a track played before metadata arrived becomes Played only once the index is ready, no double counts. |
| EN07 | P2 | Engineering: saved/not-saved/loading/retry state, scoped idempotent edits, stable controls on profile switch and read/intent races. |
| EN08 | P2 | Engineering: preserve unreadable and unknown local playlist format files; never silently replace with an empty document. |
| EN09 | P2 | UX: disambiguate identical album labels using real identity/metadata and screen-reader labels. |
| EN10 | P2 | Engineering: preserve album-derived date and source provenance through like/unlike; never invent a release year. |
| EN11 | P2 | Engineering: both looks consistent scoped and deliberate clear history, report only actual results. |
| EN12 | P2 | UX: off-main/cancellable facet matching and generation-bound playback results; correctness on large synthetic lists, real scrolling separate. |
| EN13 | P2 | Engineering: coalesced off-main playlist persistence, preserve full mutation order, failure remains visible/retriable. |
| EN14 | P2 | Engineering: preview diagnostics, minimize recording and account details; expire app-owned exports, preserve safe share grants and both looks. |
| EN15 | P2 | UX: Liked marquee follows actually decoded covers and has stable fallback, handles reduced motion and power state. |
| EN16 | P2 | QA + release owner: isolated JVM/debug vs signed install/upgrade; release-like Android verification, actual hardware proofs separate and explicitly recorded. |
| EN17 | P2 | QA + engineering: reject new severe lint baselines, quantify past and present scope, prune/plan missing translations and preserve native localization review as a separate gate. |
| EN18 | P3 | QA: reusable immutable-pinned release workflow, two independent dependency manifests, release fail-closed with exact candidate/approval evidence; historical workflows unchanged. |
| EN19 | P3 | UX + playback + engineering: shared collection state and typed queue ownership at the repaired boundaries. Retain both looks, avoid an app-wide rewrite. |
| EN20 | P2 | Correct English/en-GB coverage and retain targeted Tamil and Traditional Chinese resources. Existing language availability is unchanged. Native wording and on-device reading remain evidence gates, not implied by a classpath or translation-key check. Includes UX06. |
| UX01 | P1 | UX: no vanished Liked filter list in narrow or short windows, reflow header and adaptable footer; verify with large text/IME. |
| UX02 | P1 | UX: theme-correct field text, Clear and selected markers; verify measured contrast against actual backdrop. |
| UX03 | P1 | UX: account/query-bound apply and draft state, restore after rotation/recreation without mis-scoped Play. |
| UX04 | P2 | UX: show and announce applied filters and removable summary; reset/clear and multiple IDs stay distinct. |
| UX05 | P2 | UX: exact Settings row labels, aliases/availability; reveal intended destination after search; distinct locale and layout checks. |
| UX07 | P2 | UX: keep core landscape footer visible and reachable without losing artwork or ability to scroll. |
| UX08 | P3 | UX: differentiate truly empty, partial, offline, zero results; meaningful action, no misleading enabled/selected state. |
| UX09 | P1 | UX: visible Play labels/icons in Light/Dark across Liked, albums and playlists. |
| UX10 | P1 | UX: source labels stay visible under live appearance switches and cold starts; both directions. |
| UX11 | P2 | UX: named semantic Close button in each player mode and no unnamed idle artwork; real accessibility service follow-up. |
| UX12 | P2 | UX: consistent time/seek axis and labels in RTL, no reversal ambiguity or stale drag result. |
| UX13 | P2 | UX: sign-in controls on first view for short/large text and title scrim follows actual position over light covers. |
| UX14 | P2 | UX: Aperture portrait full bleed retained; title + Play on short landscape first view while honoring header styles. |
| UX15 | P3 | UX: Prism readable, naturally wrapping/ellipsized title under narrow text, full accessible name. |
| UX16 | P3 | UX: expected Liked icon fallback through unresolved art + no disruptive layout jump. |
| UX17 | P2 | UX + QA: contrast tests require visible nonblank controls, deterministic local playlist fixture; no hidden skips treated green. |
| UX18 | P3 | UX: Local Files rationale and action fit first view at large text when space permits; permission denial and Settings return are separate. |


### Localization scope and lint

English and UK English use the complete base language. The targeted copy ships on the existing Tamil, Traditional Chinese (Hong Kong/Taiwan), and other existing language routes only. The unfinished Sinhala draft is not an Android resource and does not add a locale; Spotless 15 did not offer Sinhala and its prior English fallback is unchanged.

The initial resource check briefly registered that draft globally and changed many historical missing-locale messages. Moving it outside the application restores the established scope. The lint baseline stays byte-for-byte identical to 15.0.15. A focused resource comparison is compatibility evidence, not a substitute for the hosted full lint gate or native-language review.

Release blocks until the exact candidate has passed the tracked source, unit, lint, screenshot, signed device and candidate-bound acceptance gates. Local fixture render is not real audio, haptics or a 120 Hz measurement. If a check needs real equipment, authorized account access or human localization review, explicitly say which and do not publish on assumed proof.
