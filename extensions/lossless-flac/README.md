# Lossless FLAC for Spotless

A source extension for [Spotless](https://github.com/SuvenSeo/spotless).
Availability depends on the recording, region and your access to each source.
Use only sources and recordings you are authorized to play or download.

## 1.2.7 (code 10)

Adds bounded playback evidence from each provider lane without including URLs, credential values or candidate metadata.

## 1.2.6 (code 9)

- Check contradictory recording metadata and version labels even on a matching recording ID. Use exact native title aliases rather than guessing a transliteration.
- Ignore sources without configuration when counting confirmed misses. A denial, failed probe or empty parallel result remains unverified.
- Do not reuse expired responses. Report the latest successful foreground lookup, not a prefetch or a prior parallel winner.
- No new sources or access permissions. Matching and availability are separate from decoder and output quality.

## 1.2.5 (code 8)

- Preserve South Asian titles and artist names, including Tamil, Hindi and Sinhala.
- Report an ISRC match only for the requested recording code returned by a source.
- Do not infer FLAC bit depth or sample rate from bitrate, file size or the requested tier.
  A format probe is not a full decode or confirmation of bit-perfect output.
- Distinguish explicit empty catalog results from a failed or incomplete lookup.
  A parallel race without a winner is still inconclusive.

This is a maintained copy of [`solidsnakeater/lossless-flac-myspoti`](https://gitlab.com/solidsnakeater/lossless-flac-myspoti)
(1.1.0). The extension is the original author's work; this copy publishes its sources, drops two
things that should not be shipped in a package, and speaks English. GPL-3.0, as the original.

## Sources it can play from

| Source | Account | What it gives |
| --- | --- | --- |
| NetEase | none | Hi-Res 24-bit / CD 16-bit FLAC, MP3 320 |
| Monochrome v2.10 | none | FLAC through `tracks.monochrome.st` |
| JioSaavn | none | AAC 320 (decrypted `encrypted_media_url`) |
| QQ Music | optional UIN/keyst | FLAC F000, MP3 320, AAC |
| YouTube Music | none | InnerTube `ANDROID_VR`/`VISIONOS`/`IOS`, or Piped |
| Tidal | your account, **your own client id** | Hi-Res/FLAC through the account, HiFi instances or Monochrome |
| Qobuz | optional app id + token | 24/192, 24/96, CD FLAC |
| Deezer | none | ISRC catalogue + instances that decrypt `stream/?isrc=` |
| Amazon Music | none | proxy instances that answer with a direct stream |

The order they are asked in is a setting (`audio_priority`), and `strict_match` keeps a source from
answering with a live take, a remix or a song of the wrong length.

## What changed in 1.2.0

- **The sources are published.** `src/*.js` are the files the bundle is made of;
  `python3 scripts/build.py` writes `main.js`, and `--check` fails when the two disagree.
  `main.js` in this repository is byte for byte that output, so what you install can be rebuilt
  and diffed.
- **No `"*"` in the network permission.** The manifest names the hosts it contacts. Instances you
  configure yourself must live on one of them — a `monochrome.st`, `kouzu.in`, `tidal.com`,
  `qobuz.com`, `deezer.com` or `saavncdn.com` address — which is what the shipped defaults use.
- **Tidal credentials are yours.** The borrowed client id and secret are gone: the account path
  stays off until you paste a client id and secret of your own (Settings), and every keyless
  source keeps working without them.
- **English interface**, with the original Italian kept as a translation.
- **`replaces`**: installing this offers to turn the old Mornye integration off, which no longer
  plays anything.

## Install

In Spotless 14.1.1, open **Settings → Playback → Sources → Lossless FLAC**.
Select **Install** or **Update**, then review the prompt. Updating the app alone
does not install this separate extension. Opening the page or updating an installed
extension leaves your saved source order intact.

## Build and check

```bash
python3 scripts/build.py --package
python3 scripts/build.py --package --check
node --test test/*.cjs
```

## Privacy and limits

- Per play the extension asks the sources in your order, so the song's title/artist/ISRC reaches
  those services. A certain amount of what you listen to is visible to them; that is the cost of a
  keyless lossless source.
- The only credentials it ever sends anywhere are a Tidal token to `api.tidal.com` and, if you
  configure one, your own Cloud Pool key to your own server.
- **Cloud Pool is off by default** and is account sharing if you enable it with someone else's
  pool: it decrypts shared accounts with a key you give it. Use your own server or leave it off.
- The catalogues are unofficial. A source can break or start answering with a preview; the
  extension refuses Tidal previews, probes a direct stream's first bytes for `fLaC` before calling
  it lossless, and cools a failing source down instead of asking it again for every song.

## License

GPL-3.0. Original work © the author of `solidsnakeater/lossless-flac-myspoti`; this copy keeps the
same license, credits that origin, and publishes its complete source.
