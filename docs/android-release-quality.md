# Spotless Android stable release quality

## 16.0.0: what this lane will and will not prove

The release branch never publishes by itself. Only the reviewed list of changed paths may reach the existing protected release runner. Before signing, every named offline-storage regression must pass exactly once, not skip, and the whole host/screenshot suite plus lint and installed release notes must pass. Existing lint baselines are historical; a non-baselined severe finding is still a failure, and a structurally valid locale file is not native-language approval.

The candidate job uses the same reviewed commit and protected stable signing key. It checks all four APKs against the expected certificate, package, application label, version code and ABI independently; confirms the exact public 15.0.15 files from remembered SHA-256 digests; and requires the existing updater test to reconstruct a byte-identical signed package. Its two runner dependency receipts record exact Maven artifacts on the Android release compile and runtime classpaths, reject dynamic/changing dependencies, and must match. These receipts are not a project-wide Gradle lockfile, a vendor SBOM, or a claim that two APKs were reproducibly built byte for byte. The wrapper and selected Android/Java runtime inputs remain hash-pinned and every third-party action is pinned to the commit observed in the verified 15.0.15 run.

The same signed candidate is installed over the official ARMv8 15.0.15 APK in an API 30 emulator. The gate checks the previously installed version, first install time, current installed code, launch, Welcome/About/Done, and restart. It runs the original real pointer Liked Songs filter case on a distinct debug package using offline synthetic data. This is not a seeded signed-player upgrade, hardware audio, live Spotify, or real-device scroll and haptics test. Logs retain case counts, build variant, and tested input type, and the uploaded evidence excludes signing materials, installable candidate APKs, and customer data.

## Fitness for publication

1. Review every changed path against the 15.0.15 tree, including test files and approved app scope. Add the reviewed list to `tools/android-release/16.0.0-approved-paths.txt`, including the file itself. Update the mandatory case list if tests change; test pass cannot become a claim of coverage for skipped or unnamed cases. Keep historical workflows/releases unchanged.
2. Only after review, the release owner updates `release/spotless-16.0.0` to the exact reviewed commit. Its GitHub job verifies baseline and current target, performs all automatic checks, then uses the existing release environment to stage a **draft**, not a release. There are no tags or public binaries at this step. An existing conflicting draft is not overwritten; reconcile it deliberately, not by broad cleanup. Confirm the protected environment still requires the intended reviewer before signing.
3. Recover the sealed candidate only through an authorized draft collaborator. Compare the Verification.json SHA-256, exact commit and ARM64 APK digest. No physical testing is inferred from an emulator or host screenshot. Use the audit cross-screen ledger and authorized disposable devices, data and audio only. Record case IDs, pass/fail, APK hash, device/OS, mode, measured result, trace reference, tested locale and precise limitations. Required real sign-off areas are defined in the version contract:
   - A01: supported minimum and latest Android install/upgrade on a disposable target, with fixture settings and downloads kept on upgrade;
   - A07/A08/A10: approved visuals and interactions, safe layout and contrast, predictive Back, glass/reduced motion and geometry without black sections or touch blockers;
   - A09/A11: actual 60/120 Hz where supported, frame percentiles plus jank and haptics on physical hardware, not controlled fixture-clock frame rate;
   - A19/A20: controlled queue endurance, pause/next/reconnect without silent substitution, expected 6 s test tones at 1× and measured fidelity across speaker/Bluetooth routes; separate authorized Spotify control if applicable; do not set a new model default without reproducing the fault;
   - A24: native language review for changed copy and a TalkBack/accessibility check, including Tamil, Arabic RTL, and long labels independently of translation-key coverage;
   - Audit register: all 48 findings mapped to the exact candidate's observed acceptance tests or a verified no-change decision. An unresolved issue is not a passing scope sign-off.
4. Only after verified real evidence is reviewed, an authorized owner may publish. For a non-default branch, GitHub may not enable workflow dispatch for a new workflow file. The branch-based route uses `approve/spotless-16.0.0` with exactly one new commit on top of the still-current exact release commit. The only diff must be the addition of `tools/android-release/16.0.0-publish.json`. The following is its format, not evidence. Each check must have a passing, reviewable reference to observations from the exact candidate; "pending", omitted keys or different APK bytes block publication. In a public repository, use sanitized references only.
   ```json
   {
     "schema": 1,
     "candidate_commit": "<git commit>",
     "verification_sha256": "<hash of Spotless-16.0.0-Verification.json>",
     "device_review": {
       "schema": 1,
       "candidate_commit": "<same commit>",
       "verification_sha256": "<same verification hash>",
       "arm64_apk_sha256": "<hash of tested ARMv8 APK>",
       "checks": {
         "<exact manual gate ID>": {"result": "<pass only when observed>", "evidence": "<sanitized test evidence reference>"}
       }
     }
   }
   ```
   The optional manual workflow dispatch verifies the same proof when available. GitHub collaborator authorization is required; an unauthenticated CLI does not gain release rights.
5. Publication verifies the remote draft notes, tag target and all asset names, sizes and server-side SHA-256 digests again before the public switch. It then confirms the public latest record, exact tag commit and unchanged assets. Report "live" only after those public checks pass. If the release or device assumptions cannot be proven, keep the previous stable live and report the specific missing test instead of writing a sign-off.

The versioned caller maps only the four existing stable-signer credentials when it starts a signing run. The reusable workflow does not inherit other secrets. Approval and read-only modes do not receive signing material; the signing runner still removes its temporary key and verifies the established certificate. No key needs to be exported or replaced for this setup.

Different signing certificate, unsupported emulator ABI/API, missing runtime dependency receipt, missing P0 test, lost remote asset, prior release drift, hardware or localization gaps and wrong approval digest are blockers, not warnings.

## Marking physical checks not run

When no authorized compatible physical device is available, schema 2 of the
publish file lets the authenticated repository owner mark only the
`REAL_PHONE_` manual gates as `not_run` for one exact signed release. This
is a record that the checks did not happen, never a pass and never evidence
of rotation, refresh-rate, touch, playback or audio-route behaviour. The
approval must name the exact draft ID, tag, candidate commit, verification
manifest SHA-256 and ARM64 APK SHA-256, list exactly the physical gates
marked `not_run`, and be pushed by that maintainer; the workflow checks the
authenticated actor against the repository owner. Native visual reviews
must still pass against exact-candidate evidence, and signing, artifact
integrity, automated tests and updater reconstruction remain mandatory and
unwaivable. Any other gate marked `not_run`, a different draft, or a
different actor blocks publication.

This policy is changed only in its own separately reviewed commit. It is
never added inside a release approval commit, which still adds exactly one
publish file. For a draft sealed before this policy existed, the reviewed
policy commit may sit between the unchanged candidate and the approval
commit, changing only `tools/android_release_quality.py`,
`tools/android_release_quality_test.py` and this document. The release
branch, sealed draft and APKs stay unchanged, and the transition applies
only when the schema 2 approval explicitly binds that existing draft as
above. Independent review of the policy commit must finish before it is
placed on an approval branch.
