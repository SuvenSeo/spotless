# Changelog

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
