#!/usr/bin/env bash
# A disposable offline emulator and synthesized tones. No device owned by a person, network service or release.
set -euo pipefail
if [ "${1:-}" = --generate-fixtures ]; then
  fixture=base/app/src/androidTest/assets/qa_originals
  mkdir -p "$fixture"
encode(){
  ffmpeg -hide_banner -loglevel error -nostdin -f lavfi -i "aevalsrc=0.317123*sin(2*PI*997*t):s=$1:d=$2" -ac 2 -sample_fmt "$3" -c:a "$4" "$fixture/$5"
}
encode 44100 180 s16 flac QA16.flac
encode 96000 150 s32 flac QA24.flac
encode 44100 90 s16p alac QAALAC.m4a
encode 44100 90 s16 pcm_s16le QAWave.wav
encode 44100 5 fltp aac QAAAC.m4a
head -c 18 "$fixture/QA16.flac" > "$fixture/QABroken.flac"

  exit 0
fi

if [ "${1:-}" = --build-picker-fixture ]; then
  # Independently installed Java-only APK: no AndroidTest/Spotless application classes or Kotlin runtime.
  # Build from the exact committed fixture source and this run's generated tones. Never uploaded.
  : "${ANDROID_HOME:?}" "${RUNNER_TEMP:?}"
  root=tools/quality/fixtures/originals
  assets=base/app/src/androidTest/assets/qa_originals
  bt="$ANDROID_HOME/build-tools/36.0.0"
  jar=$(find "$ANDROID_HOME/platforms" -name android.jar | sort -V | tail -n 1)
  test -s "$jar"
  q="$RUNNER_TEMP/standalone-originals-fixture"; mkdir -p "$q/classes" "$q/dex"
  java -m jdk.compiler/com.sun.tools.javac.Main -source 8 -target 8 -classpath "$jar" -d "$q/classes" "$root/Seeder.java" "$root/OriginalsProvider.java"
  mapfile -t classes < <(find "$q/classes" -name '*.class' | sort)
  test "${#classes[@]}" -ge 2
  "$bt/d8" --min-api 29 --lib "$jar" --output "$q/dex" "${classes[@]}"
  "$bt/aapt2" link -o "$q/fixture-unsigned.apk" --manifest "$root/AndroidManifest.xml" -I "$jar" -A "$assets"
  (cd "$q/dex" && zip -q -0 "$q/fixture-unsigned.apk" classes.dex)
  "$bt/zipalign" -f 4 "$q/fixture-unsigned.apk" "$q/fixture-aligned.apk"
  keytool -genkeypair -noprompt -keystore "$q/temporary-fixture-key.p12" -storetype PKCS12 -storepass android -keypass android \
    -alias fixture -keyalg RSA -keysize 2048 -validity 2 -dname 'CN=Ephemeral generated test fixture' >/dev/null 2>&1
  "$bt/apksigner" sign --ks "$q/temporary-fixture-key.p12" --ks-pass pass:android --out "$q/fixture.apk" "$q/fixture-aligned.apk"
  "$bt/apksigner" verify "$q/fixture.apk"
  unzip -Z1 "$q/fixture.apk" | grep -Fx assets/QA16.flac
  "$bt/aapt2" dump badging "$q/fixture.apk" | grep -F "package: name='org.spotless.qa.origseed'"
  exit 0
fi

serial=emulator-5554
adbq() { adb -s "$serial" "$@"; }
test "$(adbq shell getprop ro.kernel.qemu | tr -d '\r')" = 1
adbq shell svc wifi disable
adbq shell svc data disable
adbq shell settings put global window_animation_scale 0
adbq shell settings put global transition_animation_scale 0
adbq shell settings put global animator_duration_scale 0
cleanup() { adbq shell am force-stop app.spotless.music.dev >/dev/null 2>&1 || true; }
trap cleanup EXIT
mapfile -t apps < <(find base/app/build/outputs/apk/debug -type f -name '*.apk')
mapfile -t tests < <(find base/app/build/outputs/apk/androidTest/debug -type f -name '*.apk')
test "${#apps[@]}" -eq 1; test "${#tests[@]}" -eq 1
adbq install -t "${apps[0]}" >/dev/null
adbq install -t "${tests[0]}" >/dev/null
runner=$(adbq shell pm list instrumentation | tr -d '\r' | sed -n 's,^instrumentation:\([^ ]*\) (target=app\.spotless\.music\.dev)$,\1,p')
test -n "$runner"
# A normal Java-only Android application, separate UID and certificate; never any permission on Spotless.
bash tools/quality/emulator_originals.sh --build-picker-fixture
pkg=org.spotless.qa.origseed
adbq install -t "$RUNNER_TEMP/standalone-originals-fixture/fixture.apk"
adbq shell am start -W -n "$pkg/.Seeder"
report=
for i in $(seq 1 80); do
  report=$(adbq shell run-as "$pkg" cat files/seed-status 2>/dev/null | tr -d '\r' || true)
  [[ "$report" == published=* || "$report" == seed_failure=* ]] && break
  sleep 1
done
echo "Separate normal fixture: $report"
[[ "$report" =~ ^published=6\ firstId=([0-9]+)\ fixtureUid=([0-9]+)$ ]] || { adbq logcat -b crash -d -t 65 | grep -E 'origseed|FATAL|Exception:' | cut -c1-200 || true; exit 1; }
firstId=${BASH_REMATCH[1]};fixtureUid=${BASH_REMATCH[2]}
test "$fixtureUid" != 2000 && test "$fixtureUid" != 0
set +e
timeout 420 adb -s "$serial" shell am instrument -w -r -e firstId "$firstId" -e fixtureUid "$fixtureUid" -e class com.music.spotui.ui.layout.OriginalsPickerDeviceTest "$runner" | tr -d '\r' | tee "$RUNNER_TEMP/originals-instrumentation.log"
code=${PIPESTATUS[0]}
set -e
if [ "$code" -eq 0 ] && ! grep -Fq 'OK (2 tests)' "$RUNNER_TEMP/originals-instrumentation.log"; then code=1; fi
if [ "$code" -ne 0 ]; then
  diag="${RUNNER_TEMP:-$PWD}/originals-diagnostics"; mkdir -p "$diag"; echo "Picker diagnostics in $diag"
  adbq exec-out screencap -p > "$diag/picker.png" 2>/dev/null || true
  adbq shell uiautomator dump /sdcard/originals-window.xml >/dev/null 2>&1 || true
  adbq pull /sdcard/originals-window.xml "$diag/window.xml" >/dev/null 2>&1 || true
  adbq shell dumpsys activity top > "$diag/activity-top.txt" 2>/dev/null || true
  adbq logcat -d -t 3000 > "$diag/logcat.txt" 2>/dev/null || true
  grep -i -E "documentsui|origseed|AndroidRuntime|FATAL" "$diag/logcat.txt" | tail -80 || true
fi
log="$RUNNER_TEMP/originals-instrumentation.log"
{
 echo '### Personal originals, API 30 emulator'
 echo 'Debug app only, no sign-in; fixture files synthesized for this run. Audio output disabled; this measures in-app decoding and playback position, not audible quality.'
 grep -F 'INSTRUMENTATION_STATUS: qa_case=' "$log" | sed 's/.*qa_case=/- /' || true
} >> "$GITHUB_STEP_SUMMARY"
test "$code" -eq 0
grep -F 'OK (2 tests)' "$log"
grep -F 'qa_case=PASS flac24_96000_selected_input_and_native_playback' "$log"
grep -F 'qa_case=PASS strict_AAC_rejected_without_queue_replacement' "$log"
