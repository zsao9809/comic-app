#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${1:-apk/app-debug.apk}"
OUT_DIR="${2:-screenshots}"
PKG="com.baimiao.reader"
ACT=".MainActivity"
ADB=(adb)
mkdir -p "$OUT_DIR"
rm -f "$OUT_DIR"/*.png

"${ADB[@]}" wait-for-device
until [ "$("${ADB[@]}" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = "1" ]; do
  sleep 2
done
"${ADB[@]}" shell settings put global window_animation_scale 0
"${ADB[@]}" shell settings put global transition_animation_scale 0
"${ADB[@]}" shell settings put global animator_duration_scale 0
"${ADB[@]}" shell settings put system font_scale 1.0
"${ADB[@]}" shell wm size 1080x2340
"${ADB[@]}" shell wm density 420
"${ADB[@]}" install -r -t "$APK_PATH" >/dev/null
"${ADB[@]}" shell pm clear "$PKG" >/dev/null 2>&1 || true
"${ADB[@]}" logcat -c

capture() {
  local name="$1"
  local file="$OUT_DIR/$name"
  "${ADB[@]}" exec-out screencap -p > "$file"
  if [ ! -s "$file" ] || [ "$(stat -c%s "$file")" -lt 10000 ]; then
    echo "empty or suspiciously small screenshot: $name" >&2
    return 1
  fi
  local magic
  magic=$(head -c 8 "$file" | od -An -tx1 | tr -d ' \n')
  if [ "$magic" != "89504e470d0a1a0a" ]; then
    echo "not a PNG: $name" >&2
    return 1
  fi
  echo "captured $name"
}

dump_ui() {
  "${ADB[@]}" shell uiautomator dump /sdcard/window_dump.xml >/dev/null 2>&1 || true
  "${ADB[@]}" exec-out cat /sdcard/window_dump.xml 2>/dev/null || true
}

tap_sel() {
  local pattern="$1"
  local xml bounds
  for _ in $(seq 1 24); do
    xml=$(dump_ui)
    bounds=$(printf '%s' "$xml" | tr '>' '\n' | grep -F "$pattern" \
      | sed -n 's/.*bounds="\[\([0-9-]*\),\([0-9-]*\)\]\[\([0-9-]*\),\([0-9-]*\)\]".*/\1 \2 \3 \4/p' \
      | head -1)
    if [ -n "$bounds" ]; then
      set -- $bounds
      "${ADB[@]}" shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
      return 0
    fi
    sleep 1
  done
  echo "UI node not found: $pattern" >&2
  return 1
}

tap_id() { tap_sel "resource-id=\"$1\""; }

# Tap a row that may be below the fold: try once, then reveal lower rows with swipe-up.
scroll_tap_id_down() {
  local id="$1" xml bounds
  for _ in 1 2 3 4 5 6; do
    xml=$(dump_ui)
    bounds=$(printf '%s' "$xml" | tr '>' '\n' | grep -F "resource-id=\"$id\"" \
      | sed -n 's/.*bounds="\(\[[0-9-]*\),\([0-9-]*\)\]\(\[[0-9-]*\),\([0-9-]*\)\]\".*/\1 \2 \3 \4/p' \
      | head -1)
    if [ -n "$bounds" ]; then
      set -- $bounds
      "${ADB[@]}" shell input tap $(( (${1#\[} + ${3#\[}) / 2 )) $(( ($2 + $4) / 2 ))
      return 0
    fi
    "${ADB[@]}" shell input swipe 540 1700 540 900 280
    sleep 1
  done
  echo "UI node not found after scrolling down: $id" >&2
  return 1
}

# Tap a row that may be above the fold: try once, then scroll back toward the top.
scroll_tap_id_up() {
  local id="$1" xml bounds
  for _ in 1 2 3 4 5 6; do
    xml=$(dump_ui)
    bounds=$(printf '%s' "$xml" | tr '>' '\n' | grep -F "resource-id=\"$id\"" \
      | sed -n 's/.*bounds="\(\[[0-9-]*\),\([0-9-]*\)\]\(\[[0-9-]*\),\([0-9-]*\)\]\".*/\1 \2 \3 \4/p' \
      | head -1)
    if [ -n "$bounds" ]; then
      set -- $bounds
      "${ADB[@]}" shell input tap $(( (${1#\[} + ${3#\[}) / 2 )) $(( ($2 + $4) / 2 ))
      return 0
    fi
    "${ADB[@]}" shell input swipe 540 900 540 1700 280
    sleep 1
  done
  echo "UI node not found after scrolling up: $id" >&2
  return 1
}
tap_id_contains() { tap_sel "resource-id=\"$1\""; }
tap_text() { tap_sel "text=\"$1\""; }
tap_desc() { tap_sel "content-desc=\"$1\""; }

wait_for_id() {
  local id="$1"
  for _ in $(seq 1 30); do
    if dump_ui | grep -Fq "resource-id=\"$id\""; then return 0; fi
    sleep 1
  done
  return 1
}

wait_for_text() {
  local text="$1"
  for _ in $(seq 1 30); do
    if dump_ui | grep -Fq "$text"; then return 0; fi
    sleep 1
  done
  return 1
}

start_app() {
  local demo="$1"
  "${ADB[@]}" shell am force-stop "$PKG"
  if [ "$demo" = "true" ]; then
    "${ADB[@]}" shell am start -W -n "$PKG/$ACT" --ez demo true >/dev/null
  else
    "${ADB[@]}" shell am start -W -n "$PKG/$ACT" >/dev/null
  fi
  sleep 2
}

# ---- Onboarding (fresh install, no demo seed) ---------------------------------
start_app false
wait_for_text "从一条线开始" || true
sleep 1
capture "01-onboarding-welcome.png" || true
tap_text "翻到下一页" || true
sleep 1
wait_for_text "把阅读" || true
capture "02-onboarding-setup.png" || true

# ---- Main flow in demo mode ---------------------------------------------------
"${ADB[@]}" shell pm clear "$PKG" >/dev/null 2>&1 || true
start_app true
wait_for_id "home_screen" || true
wait_for_id "continue_reading" || true
capture "03-home-light.png" || true

tap_id "tab_explore" || true
wait_for_id "explore_screen" || true
wait_for_id "tag_fantasy" || true
capture "04-explore-light.png" || true
tap_id "filter_button" || true
wait_for_text "连载状态" || true
capture "05-filter-sheet.png" || true
"${ADB[@]}" shell input keyevent 4
sleep 1
tap_id "tag_fantasy" || true
sleep 2
capture "06-search-results.png" || true

tap_id "tab_library" || true
wait_for_id "library_screen" || true
capture "07-library-light.png" || true
tap_id "manga_demo-yamatsuki" || true
wait_for_id "details_screen" || true
wait_for_id "details_read" || true
capture "08-details-light.png" || true
tap_id "details_read" || true
wait_for_id "reader_screen" || true
sleep 4
"${ADB[@]}" shell input tap 540 1170
sleep 1
capture "09-reader-light.png" || true
# Chrome auto-hides after ~3s, and a uiautomator dump takes too long. Tap the known
# settings glyph directly, then verify the sheet before accepting the screenshot.
"${ADB[@]}" shell input tap 980 118
if ! wait_for_text "阅读方式"; then
  "${ADB[@]}" shell input tap 540 1170
  sleep 1
  "${ADB[@]}" shell input tap 980 118
  wait_for_text "阅读方式"
fi
sleep 1
capture "10-reader-settings.png"
"${ADB[@]}" shell input keyevent 4
sleep 1
"${ADB[@]}" shell input keyevent 4
wait_for_id "details_read" || true
"${ADB[@]}" shell input keyevent 4
wait_for_id "library_screen" || true
tap_id "tab_profile" || true
wait_for_id "profile_screen" || true
capture "11-profile-light.png" || true
scroll_tap_id_down "profile_settings" || true
wait_for_id "settings_screen" || true
capture "12-settings-light.png" || true
# Profile is the hub for content/about/privacy; open About and its privacy entry.
"${ADB[@]}" shell input keyevent 4
wait_for_id "profile_screen" || true
scroll_tap_id_down "profile_about" || true
wait_for_id "about_screen" || true
sleep 1
tap_id "about_privacy" || true
wait_for_id "privacy_screen"
wait_for_text "留在本机"
sleep 1
capture "12b-privacy.png"
"${ADB[@]}" shell input keyevent 4
wait_for_id "about_screen" || true
"${ADB[@]}" shell input keyevent 4
wait_for_id "profile_screen" || true
scroll_tap_id_up "profile_history" || true
wait_for_id "history_screen" || true
capture "13-history-light.png" || true
"${ADB[@]}" shell input keyevent 4
wait_for_id "profile_screen" || true
scroll_tap_id_up "profile_downloads" || true
wait_for_id "downloads_screen" || true
capture "14-downloads-light.png" || true
"${ADB[@]}" shell input keyevent 4

# ---- Dark mode ---------------------------------------------------------------
"${ADB[@]}" shell cmd uimode night yes >/dev/null 2>&1 || true
sleep 3
tap_id "tab_home" || true
wait_for_id "home_screen" || true
capture "15-home-dark.png" || true
tap_id "tab_library" || true
wait_for_id "library_screen" || true
tap_id "manga_demo-yamatsuki" || true
wait_for_id "details_screen" || true
capture "16-details-dark.png" || true
tap_id "details_read" || true
wait_for_id "reader_screen" || true
sleep 4
"${ADB[@]}" shell input tap 540 1170
sleep 1
capture "17-reader-dark.png" || true
"${ADB[@]}" shell input keyevent 4
"${ADB[@]}" shell input keyevent 4
"${ADB[@]}" shell cmd uimode night no >/dev/null 2>&1 || true

if "${ADB[@]}" logcat -d -v brief | grep -q 'FATAL EXCEPTION'; then
  echo "FATAL EXCEPTION detected" >&2
  "${ADB[@]}" logcat -d -v threadtime | grep -A 80 'FATAL EXCEPTION' | head -120 || true
  exit 1
fi

COUNT=$(find "$OUT_DIR" -maxdepth 1 -name '*.png' | wc -l)
echo "Captured $COUNT screenshots"
[ "$COUNT" -eq 18 ]
