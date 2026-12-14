#!/usr/bin/env bash
# Runs the on-device tests on an already booted emulator, feeding it a fixed synthetic position.
set -uo pipefail
( while true; do adb emu geo fix -7.618900 33.589900 >/dev/null 2>&1; sleep 1; done ) &
FEED=$!
adb logcat -c
./gradlew :app:connectedDebugAndroidTest --no-daemon --stacktrace
STATUS=$?
kill $FEED
adb logcat -d -s SHOT:I | sed -n 's/.*SHOT *: //p' > shots.txt
echo "=== SHOTS ==="; cat shots.txt; echo "=== END SHOTS ==="
echo "=== RESULTS ==="
find app/build/outputs/androidTest-results -name '*.xml' -exec cat {} + | grep -v '^\s*$' | head -150
if [ "$STATUS" -ne 0 ]; then adb logcat -d -s TestRunner:* AndroidRuntime:E AminExport:W | grep -m60 -A25 AminExport; adb logcat -d -s TestRunner:* AndroidRuntime:E | tail -80; fi
exit $STATUS
