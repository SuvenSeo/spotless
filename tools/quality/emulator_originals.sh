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
# A real user would browse these local originals via the system's built-in device-storage root.
# Seed only the disposable emulator; no media scanner or third-party provider is needed.
seed=base/app/src/androidTest/assets/qa_originals
test -d "$seed"
adbq shell mkdir -p /sdcard/Download/SpotlessQASynthetic
for media in QA16.flac QA24.flac QAALAC.m4a QAAAC.m4a QAWave.wav QABroken.flac; do
  adbq push "$seed/$media" "/sdcard/Download/SpotlessQASynthetic/$media" >/dev/null
done
runner=$(adbq shell pm list instrumentation | tr -d '\r' | sed -n 's,^instrumentation:\([^ ]*\) (target=app\.spotless\.music\.dev)$,\1,p')
test -n "$runner"
set +e
timeout 420 adb -s "$serial" shell am instrument -w -r -e class com.music.spotui.ui.layout.OriginalsPickerDeviceTest "$runner" | tr -d '\r' | tee "$RUNNER_TEMP/originals-instrumentation.log"
code=${PIPESTATUS[0]}
set -e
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
