#!/usr/bin/env bash
# The emulator-runner executes each line of its `script` input in a separate shell, so the whole
# test + screenshot flow must live in one executable to guarantee screenshots run after test failures.
set -u

APK="${1:-apk/app-debug.apk}"
TEST_APK="${2:-apk/app-debug-androidTest.apk}"
OUT_DIR="${3:-screenshots}"

TESTS=0
SHOTS=0
bash scripts/run-instrumented-tests.sh "$APK" "$TEST_APK" "$OUT_DIR" || TESTS=$?
bash scripts/capture-screenshots.sh "$APK" "$OUT_DIR" || SHOTS=$?

if [ "$TESTS" -ne 0 ]; then
  echo "Instrumented tests failed with status $TESTS" >&2
  exit "$TESTS"
fi
exit "$SHOTS"
