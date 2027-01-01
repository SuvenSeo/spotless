#!/usr/bin/env bash
# Puts the installed app past onboarding with made-up flags, so it opens on Home. Needs adb root.
# Usage: onboarded.sh <package>
set -euo pipefail
pkg=$1
prefs=/data/data/$pkg/shared_prefs
work=$(mktemp -d)
cat > "$work/myspoti_prefs.xml" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="LoggedIn" value="true" />
    <boolean name="SetupDone" value="true" />
    <boolean name="SetupExtensionsSeen" value="true" />
</map>
XML
cat > "$work/settings_prefs.xml" <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="look">IMMERSIVE</string>
    <boolean name="look_chosen" value="true" />
    <boolean name="look_offered" value="true" />
    <int name="look_decided" value="2" />
    <boolean name="quality_chosen" value="true" />
</map>
XML
uid=$(adb shell stat -c %u /data/data/$pkg | tr -d '\r')
adb shell mkdir -p $prefs
adb push "$work/myspoti_prefs.xml" $prefs/ > /dev/null
adb push "$work/settings_prefs.xml" $prefs/ > /dev/null
adb shell chown -R "$uid:$uid" $prefs
adb shell restorecon -R $prefs > /dev/null
