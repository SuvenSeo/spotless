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
runner=$(adbq shell pm list instrumentation | tr -d '\r' | sed -n 's,^instrumentation:\([^ ]*\) (target=app\.spotless\.music\.dev)$,\1,p')
test -n "$runner"
# Use the documented platform Content command as the regular adb shell UID. No test activity,
# app permission grants, raw paths, forced index scans or injected ActivityResults are involved.
fixtureUid=$(adbq shell id -u | tr -d '\r')
test "$fixtureUid" = 2000
base=content://media/external_primary/downloads
seed=base/app/src/androidTest/assets/qa_originals
for media in QA16.flac QA24.flac QAALAC.m4a QAAAC.m4a QAWave.wav QABroken.flac; do
  case "$media" in *.flac) mime=audio/flac;; *.wav) mime=audio/wav;; *.m4a) mime=audio/mp4;; *) exit 1;; esac
  adbq shell content insert --uri "$base" --bind "_display_name:s:$media" --bind "mime_type:s:$mime" --bind relative_path:s:Download/ --bind is_pending:i:1
  # Older 'content insert' does not print the new URI. Resolve the one unique fixed QA row.
  rows=$(adbq shell content query --uri "$base?includePending=1" --projection _id:_display_name:is_pending:owner_package_name | tr -d '\r')
  id=$(printf '%s\n' "$rows" | awk -v name="$media" 'index($0,"_display_name=" name ",") && /is_pending=1/ && /owner_package_name=com.android.shell/ {if(match($0,/_id=[0-9]+/))print substr($0,RSTART+4,RLENGTH-4)}')
  [[ "$id" =~ ^[0-9]+$ ]] || { echo "Missing unique pending shell-owned synthetic row for $media"; printf '%s\n' "$rows" | grep -F "_display_name=$media," || true; exit 1; }
  u="$base/$id"
  adbq shell -T content write --uri "$u" < "$seed/$media"
  adbq shell content update --uri "$u" --bind is_pending:i:0
  expected=$(sha256sum "$seed/$media" | cut -d' ' -f1)
  actual=$(adbq exec-out content read --uri "$u" | sha256sum | cut -d' ' -f1)
  [[ "$actual" = "$expected" ]] || { echo "Synthetic row bytes mismatch for $media"; exit 1; }
  row=$(adbq shell content query --uri "$u" --projection _id:_display_name:is_pending:owner_package_name)
  [[ "$row" = *"is_pending=0"* && "$row" = *"owner_package_name=com.android.shell"* ]] || { echo "Not committed as shell for $media"; exit 1; }
  echo "Verified separate-UID, committed, byte-exact generated fixture $media"
  if [[ "$media" = QA16.flac ]]; then firstId=$id; fi
done
test -n "$firstId"
set +e
timeout 420 adb -s "$serial" shell am instrument -w -r -e firstId "$firstId" -e fixtureUid "$fixtureUid" -e class com.music.spotui.ui.layout.OriginalsPickerDeviceTest "$runner" | tr -d '\r' | tee "$RUNNER_TEMP/originals-instrumentation.log"
code=${PIPESTATUS[0]}
set -e
log="$RUNNER_TEMP/originals-instrumentation.log"
{
 echo '### Personal originals, API 35 emulator'
 echo 'Debug app only, no sign-in; fixture files synthesized for this run. Audio output disabled; this measures in-app decoding and playback position, not audible quality.'
 grep -F 'INSTRUMENTATION_STATUS: qa_case=' "$log" | sed 's/.*qa_case=/- /' || true
} >> "$GITHUB_STEP_SUMMARY"
test "$code" -eq 0
grep -F 'OK (2 tests)' "$log"
grep -F 'qa_case=PASS flac24_96000_selected_input_and_native_playback' "$log"
grep -F 'qa_case=PASS strict_AAC_rejected_without_queue_replacement' "$log"
