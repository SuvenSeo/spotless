# Smaller Android update downloads

The APK stays unchanged. After the normal signing and install gates, create optional
wire assets next to the normal APKs in the same draft GitHub release. Keep the original
APK and its checksum. Existing releases and updater versions that don't know this wire
format still use the ordinary APK. In particular, `15.0.13` and earlier need the
ordinary APK for their first update to a version with this feature.

The dedicated 15.0.14 release workflow performs this automatically, requires a
successful reconstruction of the freshly signed ARMv8 candidate through the
updater, and uses the same signed emulator upgrade and draft verification gates.
For subsequent versioned release workflows, keep those transport and upgrade gates.

To prepare the optional assets manually, use the signed target APK and version
checks for each variant:

```sh
# With an exact, same-variant signed predecessor already verified against GitHub:
python3 tools/prepare_android_update_transports.py "$TARGET_APK" --out "$TRANSPORT_DIR" \
    --base "$PREVIOUS_APK" --base-sha256 "$PREVIOUS_DIGEST"

# Without a verified predecessor:
python3 tools/prepare_android_update_transports.py "$TARGET_APK" --out "$TRANSPORT_DIR"
```

Upload each generated file to the same draft used for the APK (not instead of the
APK). Before publishing, confirm the draft reports each file as uploaded and its
GitHub SHA-256 matches the local file, just as for the APKs. An alternate is only
produced if it saves bandwidth; no alternate is required. You should never replace a
published APK or reuse its signing process just to generate wire assets.

The updater selects only alternate assets bound to the chosen Android APK name,
matching that release's GitHub URL, size and hash. It prefers the smallest eligible
one. A delta is eligible only when the installed, non-split base APK matches the exact
SHA-256 in `.apk.from-<sha256>.spdelta.xz`. The base is read-only. `.apk.xz` does not
need a previous APK. The transfer has normal download/pause/resume behavior and uses
the full APK once if the alternate is missing, stale or can't be rebuilt. The restored
APK must match the original release asset's size and SHA-256, and still goes through
the same package, version, installed signer and Android confirmation checks.

Both formats contain one CRC-checked XZ stream using preset 6, with no trailing data.
The delta stream starts with eight ASCII bytes `SPTDIF1\n`. Records are: byte `1`,
then 4-byte big-endian base offset and length; byte `2`, then 4-byte big-endian length
and literal bytes; byte `0` to end. At most 8,192 records, and no negative/zero ranges,
out-of-bounds copy or target output beyond the declared APK size. The installed APK
is never modified. The Android decoder uses a 12 MiB memory limit, 64 KiB data
buffers, and a private staging file. These assets save download bytes, not installed
storage; decoding also needs local scratch space.

To verify the complete reconstruction through the app's downloader on a host, use the
two unchanged public ARMv8 APKs for 15.0.12 and 15.0.13 and generate the 15.0.13 assets
in a `wire` directory beside them. Point `SPOTLESS_UPDATE_SIGNED_FIXTURES` at their
parent directory and run `:app:testDebugUnitTest --tests "*.UpdateTransfer*Test"`.
The fixture checks the exact released hashes and compares every rebuilt byte. It does
not install an APK or replace the Android signing and upgrade checks.
