#!/usr/bin/env bash
# The measuring emulator: Android 14 with root, the size of a current phone.
set -euo pipefail
test "$RUNNER_ENVIRONMENT" = github-hosted && test -e /dev/kvm
image='system-images;android-34;google_apis;x86_64'
sdkmanager 'emulator' "$image"
printf 'no\n' | avdmanager create avd -n spotless-perf -k "$image" --force
config="$(find "$HOME" -path '*/spotless-perf.avd/config.ini' -print -quit 2>/dev/null || true)"
test -n "$config"
sed -i -E '/^(hw\.lcd\.(width|height|density)|hw\.ramSize|hw\.keyboard)[ =]/d' "$config"
printf '%s\n' hw.lcd.width=1080 hw.lcd.height=2340 hw.lcd.density=440 hw.ramSize=4096 hw.keyboard=yes >> "$config"
