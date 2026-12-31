# Changelog

## 1.3.0

- Enable parallel zero-config racing for standard `requireFlac` foreground plays (when `parallelFlac` is true).
- Fix GDStudio `br=999` Hi-Res FLAC false rejections by replacing upper-bound `estSec` checks on FLAC sentinels with a 200 kbps preview floor check.
- Replace the hidden ±4–8 s non-ISRC studio duration cap with configurable `match_length_tolerance_sec` (default 10 s), fix NFD accent folding, add Greek/Hebrew/Arabic/Thai to `differentScripts`, fix slash-band (`AC/DC`) and secondary artist matching, and add a 3rd search query variant.
- Try top 4 NetEase candidates and top 2 Monochrome candidates, skip Monochrome's extra `308` hop when `http.maxRedirects` is supported, fall back to GDStudio search on NetEase denial/error, add `queries[1]` on QQ Music, and use `flacStreamInfoBytes` on Deezer.
- Avoid writing persistent cooldowns during background prefetch, use progressive foreground backoff (15 s → 45 s → 120 s), pass bounded `maxRedirects: 3` on stream probes, detect `dfLa` MP4-FLAC, add `*.dzcdn.net`, `*.akamaized.net`, `*.cloudfront.net`, and `*.vercel.app` hosts, and correct Control Center copy.

## 1.2.8

- Parse raw FLAC STREAMINFO bytes via `http.bodyBase64` when supported by the host, with legacy fallback kept for older hosts.
- Preserve Latin Extended, Greek, Hebrew, Arabic and Thai scripts when normalizing track titles for matching.
- Verify Amazon candidate metadata when ISRC did not match, accept `audio/x-flac` in parallel races, add MPEG/WebM header checks, degrade `HI_RES_LOSSLESS` on Tidal `403`, cool down failed Tidal token refreshes, and delegate `randomHex` to host `SecureRandom` when available.

## 1.2.7

- Correlate foreground provider outcomes and match rejections with the initiating playback attempt. No recording checks or fallback rules changed.

## 1.2.6

- Check versions, native title aliases and contradictory metadata before selecting a recording.
- Avoid expired links and empty provider configurations; preserve uncertainty when playback cannot be confirmed.
- Update track information for parallel wins and reject invalid format probes.

## 1.2.4

- Patient FLAC playback gives the catalog longer to answer while keeping background lookups short.
- Strict playback no longer spends time on known lossy-only lanes. Logs separate catalog matching, media-probe failures, timeouts and HTTP refusals without recording request details.
- Spotless 14.0.7 can test a small audio prefix even when a server ignores the Range header. Source availability is not guaranteed.

## 1.2.3

- Add opt-in parallel foreground FLAC resolution and diagnostics for the providers tried. No new network permissions.

## 1.2.2

- Use the default provider’s moved catalog address and accept its exact media migration redirect only.
- A foreground FLAC-only request waits longer, does not honor a conflicting lossy quality setting, and keeps uncertain outcomes distinct from confirmed misses.

## 1.2.1

- Ordinary repeated playback lookups are no longer treated as open failures.
- A lookup that times out or cannot verify a result no longer claims there is no match.
- Unknown audio formats are not labeled FLAC.

## 1.2.0

- **Sources published.** `src/*.js` are the nine files `main.js` is made of; `python3 scripts/build.py`
  writes it and `--check` fails when the two disagree. The published bundle is that output byte for
  byte.
- **No `"*"` in the network permission.** 26 named hosts; user-configured instances must live on one
  of them.
- **Tidal credentials are the user's.** The borrowed client id and secret are gone; the account path
  stays off until a client id and secret are set, and every keyless source works without them.
- **English interface**, the original Italian kept as a translation.
- **`replaces: codeberg.kotazi_dev.lossless`** — installing offers to turn the dead Mornye
  integration off.

## 1.1.0

- Matching fix for live songs and similar titles by the same artist (edition tags, keyword overlap,
  live album check, no blind fallback).

## 1.0.0

- First release: Hi-Res/CD FLAC and 320k from NetEase, Tidal, Qobuz, Deezer, JioSaavn, QQ Music,
  YouTube Music and Amazon Music, with Tidal OAuth2 PKCE and an optional Cloud Pool.
