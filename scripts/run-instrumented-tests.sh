#!/usr/bin/env bash
set -euo pipefail

APP_APK="${1:-apk/app-debug.apk}"
TEST_APK="${2:-apk/app-debug-androidTest.apk}"
OUT_DIR="${3:-screenshots}"
PKG="com.baimiao.reader"
TEST_PKG="${PKG}.test"
mkdir -p "$OUT_DIR"

adb wait-for-device
until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
  sleep 2
done
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put system font_scale 1.0
adb install -r -t "$APP_APK"
adb install -r -t "$TEST_APK"
adb shell pm clear "$PKG" >/dev/null 2>&1 || true
adb logcat -c

set +e
adb shell am instrument -w -r \
  -e class com.baimiao.reader.BaimiaoUiTest \
  "${TEST_PKG}/androidx.test.runner.AndroidJUnitRunner" \
  2>&1 | tee "$OUT_DIR/instrumented-tests.txt"
STATUS=${PIPESTATUS[0]}
set -e

if [ "$STATUS" -ne 0 ] || grep -qE 'FAILURES!!!|INSTRUMENTATION_FAILED|Process crashed' "$OUT_DIR/instrumented-tests.txt"; then
  echo "Instrumented tests failed" >&2
  adb logcat -d -v threadtime > "$OUT_DIR/logcat-tests-failure.txt" 2>/dev/null || true
  exit 1
fi
echo "Instrumented tests passed"
