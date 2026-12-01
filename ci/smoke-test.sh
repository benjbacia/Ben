#!/usr/bin/env bash
# This Source Code Form is subject to the terms of the Mozilla Public
# License, v. 2.0. If a copy of the MPL was not distributed with this
# file, You can obtain one at http://mozilla.org/MPL/2.0/.
#
# Smoke test on an Android emulator: install Ben, open it, open a web page,
# open the tab drawer, and fail if the app crashes. Saves logcat and
# screenshots to ./smoke for the workflow to upload.

set -u
APK=${1:-Ben-arm64-debug.apk}
PKG=org.mozilla.fenix.debug
OUT=smoke
mkdir -p "$OUT"

shot() { adb exec-out screencap -p > "$OUT/$1.png" 2>/dev/null || true; }
alive() { [ -n "$(adb shell pidof "$PKG" | tr -d '\r')" ]; }
fail() {
  echo "SMOKE TEST FAILED: $1"
  adb logcat -d > "$OUT/logcat.txt"
  echo "---- crash lines ----"
  grep -nE "FATAL EXCEPTION|AndroidRuntime|Caused by|com\.benbrowser" "$OUT/logcat.txt" | head -80
  exit 1
}

adb wait-for-device
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0

echo "== Installing"
adb install -r -g "$APK" || fail "install failed"
adb logcat -c

echo "== Opening the app"
adb shell monkey -p "$PKG" -c android.intent.category.LAUNCHER 1 > /dev/null
sleep 40
shot 1-opened
alive || fail "app is not running 40 s after opening"
if adb logcat -d | grep -q "FATAL EXCEPTION"; then fail "crash after opening"; fi

echo "== Opening a web page"
adb shell am start -a android.intent.action.VIEW -d "https://example.com" "$PKG" > /dev/null
sleep 25
shot 2-page
alive || fail "app died after opening a page"
if adb logcat -d | grep -q "FATAL EXCEPTION"; then fail "crash after opening a page"; fi

echo "== Opening the tab drawer"
# The tab-counter button's id differs between Firefox versions, so open the
# drawer the way Fenix's own deep link does.
adb shell am start -a android.intent.action.VIEW -d "fenix-nightly://open_tabs_tray" "$PKG" > /dev/null 2>&1 || true
adb shell am start -a android.intent.action.VIEW -d "fenix://open_tabs_tray" "$PKG" > /dev/null 2>&1 || true
sleep 15
shot 3-drawer
alive || fail "app died after opening the tab drawer"
if adb logcat -d | grep -q "FATAL EXCEPTION"; then fail "crash after opening the tab drawer"; fi

adb logcat -d > "$OUT/logcat.txt"
echo "== Ben log lines"
grep -nE "Ben(Startup|Middleware|AdBlock|Storage)|BoostsFeature" "$OUT/logcat.txt" | head -40 || true
echo "SMOKE TEST PASSED"
