#!/usr/bin/env bash
# Runs the on-device tests on an already booted emulator, feeding it a fixed synthetic position.
set -uo pipefail
( while true; do adb emu geo fix -5.700000 34.200000 >/dev/null 2>&1; sleep 1; done ) &
FEED=$!
adb logcat -c
./gradlew :app:connectedDebugAndroidTest --no-daemon --stacktrace
STATUS=$?
kill $FEED
adb logcat -d -s SHOT:I | sed -n 's/.*SHOT *: //p' > shots.txt
echo "=== SHOTS ==="; cat shots.txt; echo "=== END SHOTS ==="
exit $STATUS
