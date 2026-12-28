#!/usr/bin/env bash
set -euo pipefail
mkdir -p emulator-evidence
collect_evidence() {
  adb logcat -d -b crash > emulator-evidence/crash.txt 2>&1 || true
  adb logcat -d -s VVWeb VVBridge > emulator-evidence/web-console.txt 2>&1 || true
  adb exec-out screencap -p > emulator-evidence/final.png 2>/dev/null || true
  adb shell dumpsys activity activities > emulator-evidence/final-activity.txt 2>&1 || true
}
trap collect_evidence EXIT
step() { echo "$*" >> emulator-evidence/step.txt; echo "== $*"; }
# Android's first immersive-mode tutorial is a system overlay, not app content.
adb shell settings put secure immersive_mode_confirmations confirmed
# A boot-completed property can precede launcher/System UI readiness on hosted API 36 devices.
adb shell input keyevent KEYCODE_HOME
sleep 15
recover_system_overlay() {
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || return 0
  adb pull /sdcard/window.xml emulator-evidence/system-window.xml >/dev/null 2>&1 || return 0
  python3 - <<'PYSYSTEM' > emulator-evidence/system-tap.txt
import re, xml.etree.ElementTree as ET
nodes = list(ET.parse('emulator-evidence/system-window.xml').getroot().iter('node'))
title = next((n.get('text', '') for n in nodes if n.get('resource-id') == 'android:id/alertTitle'), '')
# Never dismiss an ANR from VVVion or an unknown app. Keep evidence of infrastructure failures.
if title in ("Quickstep isn't responding", "System UI isn't responding"):
    button = next((n for n in nodes if n.get('resource-id') == 'android:id/aerr_wait'), None)
    if button is not None:
        x1,y1,x2,y2 = map(int,re.findall(r'\d+',button.get('bounds')))
        print((x1+x2)//2, (y1+y2)//2)
PYSYSTEM
  if [[ -s emulator-evidence/system-tap.txt ]]; then
    cp emulator-evidence/system-window.xml "emulator-evidence/system-anr-${attempt:-boot}.xml"
    read -r SYSTEM_X SYSTEM_Y < emulator-evidence/system-tap.txt
    adb shell input tap "$SYSTEM_X" "$SYSTEM_Y"
    sleep 3
  fi
}
recover_system_overlay
adb install -r artifacts/*-debug.apk
# Pregrant this declared runtime permission in the disposable CI device so its first-run dialog does not cover the chat.
adb shell pm grant space.vvvion.app android.permission.POST_NOTIFICATIONS
# Capture the native shell independently of the current website handshake.
# It uses private fixture strings only; no WebView, account, or network.
capture_native_shell() {
  local name=$1 light=$2 attempt ready=false
  local xml="emulator-evidence/native-shell-${name}.xml"
  local png="emulator-evidence/native-shell-${name}.png"
  local raw
  adb shell am start -W -S -n space.vvvion.app/.NativeShellPreviewActivity \
    --ez light "$light" > "emulator-evidence/native-shell-${name}-launch.txt"
  for attempt in {1..10}; do
    adb shell uiautomator dump /sdcard/native-shell.xml >/dev/null 2>&1 || true
    adb pull /sdcard/native-shell.xml "$xml" >/dev/null 2>&1 || true
    if grep -q 'space.vvvion.app:id/ns_preview_badge' "$xml" 2>/dev/null \
      && grep -q 'space.vvvion.app:id/ns_preview_title' "$xml" \
      && grep -Eq 'class="android.widget.Button"[^>]*selected="true"' "$xml"; then
      ready=true
      break
    fi
    sleep 1
  done
  [[ "$ready" == true ]] || { echo "Native-shell fixture did not render for $name"; return 1; }
  adb exec-out screencap -p > "$png"
  raw="$(mktemp)"
  adb exec-out screencap > "$raw"
  if ! python3 - "$png" "$raw" "$light" <<'PYNATIVE'
import struct, sys
from pathlib import Path
png, raw, light = sys.argv[1:]
encoded = Path(png).read_bytes()
assert encoded.startswith(b'\x89PNG\r\n\x1a\n') and len(encoded) > 4096, "Empty shell screenshot"
data = Path(raw).read_bytes()
width, height, pixel_format = struct.unpack_from("<3I", data)
assert width > 100 and height > 100 and pixel_format in (1, 2, 5), "Unexpected screencap format"
# RGBA/RGBX/BGRA only; color channels are all near white/black in this background,
# so channel order does not change the check. The footer/header and sample card are above/below this pixel.
start = len(data) - width * height * 4
assert start >= 12, "Truncated screenshot"
pos = start + ((height * 2 // 3) * width + width // 2) * 4
r, g, b = data[pos:pos+3]
assert (min(r, g, b) > 185 if light == "true" else max(r, g, b) < 95), (r, g, b, light)
PYNATIVE
  then
    rm -f "$raw"
    return 1
  fi
  rm -f "$raw"
}
capture_native_shell dark false
capture_native_shell light true
adb shell am force-stop space.vvvion.app
adb logcat -c
adb shell am start -W -n space.vvvion.app/.MainActivity > emulator-evidence/launch.txt
# Wait for the native loader/site rather than capturing the initial system splash.
for attempt in {1..12}; do
  recover_system_overlay
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
  adb pull /sdcard/window.xml emulator-evidence/portrait.xml >/dev/null 2>&1 || true
  if [[ -f emulator-evidence/portrait.xml ]] && grep -q 'android.webkit.WebView' emulator-evidence/portrait.xml; then break; fi
  sleep 2
done
grep -q 'space.vvvion.app' emulator-evidence/portrait.xml
for attempt in {1..20}; do
  adb logcat -d -s VVBridge > emulator-evidence/bridge.txt
  if grep -Eq 'version.*[0-9]+\.[0-9]+\.[0-9]+.*forgedRejected.*true' emulator-evidence/bridge.txt; then break; fi
  sleep 2
done
grep -Eq 'version.*[0-9]+\.[0-9]+\.[0-9]+.*forgedRejected.*true' emulator-evidence/bridge.txt
adb shell uiautomator dump /sdcard/window.xml >/dev/null
adb pull /sdcard/window.xml emulator-evidence/portrait.xml >/dev/null
adb exec-out screencap -p > emulator-evidence/portrait.png
# Focus a real web input; exercise native IME resizing without sending a message.
adb shell settings put secure show_ime_with_hard_keyboard 1
# The composer opens for typing a moment after the page is drawn.
for attempt in {1..15}; do
  if grep -Eq 'class="android.widget.EditText"[^>]*enabled="true"' emulator-evidence/portrait.xml; then break; fi
  sleep 1
  adb shell uiautomator dump /sdcard/window.xml >/dev/null 2>&1 || true
  adb pull /sdcard/window.xml emulator-evidence/portrait.xml >/dev/null 2>&1 || true
done
python3 - <<'PYINPUT' > emulator-evidence/input-tap.txt
import re, xml.etree.ElementTree as ET
nodes = ET.parse('emulator-evidence/portrait.xml').getroot().iter('node')
field = next((n for n in nodes if n.get('class') == 'android.widget.EditText' and n.get('enabled') == 'true'), None)
if field is None:
    raise SystemExit('No enabled input in the rendered chat screen')
x1,y1,x2,y2 = map(int,re.findall(r'\d+',field.get('bounds')))
print((x1+x2)//2,(y1+y2)//2)
PYINPUT
read -r INPUT_X INPUT_Y < emulator-evidence/input-tap.txt
adb shell input tap "$INPUT_X" "$INPUT_Y"
for attempt in {1..20}; do
  adb shell dumpsys input_method > emulator-evidence/keyboard.txt
  if grep -Eq 'mIsInputViewShown=true' emulator-evidence/keyboard.txt; then break; fi
  sleep 1
done
grep -Eq 'mIsInputViewShown=true' emulator-evidence/keyboard.txt
# IME visibility can precede the app's completed inset/layout pass. Assert the composer too.
SCREEN_HEIGHT=$(adb shell wm size | tr -d '\r' | sed -n 's/.*: [0-9]*x\([0-9]*\).*/\1/p' | tail -n 1)
export SCREEN_HEIGHT
COMPOSER_VISIBLE=false
for attempt in {1..12}; do
  adb shell uiautomator dump /sdcard/keyboard.xml >/dev/null 2>&1 || true
  adb pull /sdcard/keyboard.xml emulator-evidence/keyboard.xml >/dev/null 2>&1 || true
  if python3 - <<'PYLAYOUT' > emulator-evidence/keyboard-layout.txt
import os, re, xml.etree.ElementTree as ET
nodes = ET.parse('emulator-evidence/keyboard.xml').getroot().iter('node')
fields = [n for n in nodes if n.get('package') == 'space.vvvion.app' and n.get('class') == 'android.widget.EditText' and n.get('focused') == 'true']
for field in fields:
    x1,y1,x2,y2 = map(int,re.findall(r'\d+',field.get('bounds')))
    # Pixel 6 portrait IME takes over a quarter of the display; a full-height stale composer fails.
    if x2 > x1 and 0 < y1 < y2 < int(os.environ['SCREEN_HEIGHT']) * 0.75:
        print('Focused composer visible above the portrait IME:', field.get('bounds'))
        break
else:
    raise SystemExit('Focused composer not visible above IME yet')
PYLAYOUT
  then
    COMPOSER_VISIBLE=true
    break
  fi
  sleep 1
done
[[ "$COMPOSER_VISIBLE" == true ]]
adb exec-out screencap -p > emulator-evidence/keyboard.png
adb shell input keyevent KEYCODE_BACK
adb shell settings put system accelerometer_rotation 0
adb shell settings put system user_rotation 1
sleep 2
adb shell dumpsys activity activities > emulator-evidence/landscape-activity.txt
grep -q 'space.vvvion.app/.MainActivity' emulator-evidence/landscape-activity.txt
adb exec-out screencap -p > emulator-evidence/landscape.png
# Home/relaunch must preserve the existing activity rather than crash the renderer.
adb shell input keyevent KEYCODE_HOME
adb shell am start -W -n space.vvvion.app/.MainActivity > emulator-evidence/relaunch.txt
sleep 2
adb shell dumpsys activity activities > emulator-evidence/relaunch-activity.txt
grep -q 'space.vvvion.app/.MainActivity' emulator-evidence/relaunch-activity.txt
adb shell settings put system user_rotation 0
sleep 2
# ---------- 4.0.5 ----------
ui_has() {   # text or description on the screen, up to ~20 s
  local attempt
  for attempt in {1..10}; do
    adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1 || true
    adb pull /sdcard/ui.xml emulator-evidence/ui.xml >/dev/null 2>&1 || true
    if grep -Eq "$1" emulator-evidence/ui.xml 2>/dev/null; then return 0; fi
    sleep 1
  done
  return 1
}
rm -f emulator-evidence/ui.xml
tap() {   # centre of the first node whose text or description matches
  python3 - "$1" <<'PYTAP' > emulator-evidence/tap.txt
import re, sys, xml.etree.ElementTree as ET
for n in ET.parse('emulator-evidence/ui.xml').getroot().iter('node'):
    if re.fullmatch(sys.argv[1], n.get('text') or '') or re.fullmatch(sys.argv[1], n.get('content-desc') or ''):
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds'))); print((x1 + x2) // 2, (y1 + y2) // 2); break
else: raise SystemExit('Not on the screen: ' + sys.argv[1])
PYTAP
  local x y; read -r x y < emulator-evidence/tap.txt; adb shell input tap "$x" "$y"
}
hook() { adb logcat -c; adb shell am start -W -n space.vvvion.app/.UiTestHook --es op "$1" >/dev/null; sleep 2; }
step 'panel without access to photos'
hook sheet
ui_has 'text="Camera"'
ui_has 'text="Show recent photos"'
adb exec-out screencap -p > emulator-evidence/sheet-empty.png
adb shell input keyevent KEYCODE_BACK
sleep 1
adb logcat -d -s VVAttach | grep -q cancelled
step 'panel with photos'
for n in 1 2 3 4 5 6; do adb push "$(ls android/app/src/main/res/mipmap-xxxhdpi/*.png android/app/src/main/assets/www/static/*.png 2>/dev/null | sed -n "$(( (n - 1) % 2 + 1 ))p")" "/sdcard/Pictures/vv-$n.png" >/dev/null; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/vv-$n.png" >/dev/null; done
adb shell content call --method scan_volume --uri content://media --arg external_primary >/dev/null 2>&1 || true
for right in READ_MEDIA_IMAGES READ_MEDIA_VIDEO CAMERA; do adb shell pm grant space.vvvion.app "android.permission.$right"; done
adb shell am start -W -n space.vvvion.app/.MainActivity >/dev/null
sleep 3
hook sheet
ui_has 'content-desc="Photo 1"'
tap 'Photo 1'; sleep 1; tap 'Photo 2'; sleep 1
ui_has 'text="Attach · 2"'
adb exec-out screencap -p > emulator-evidence/sheet-photos.png
tap 'Attach · 2'
sleep 1
adb logcat -d -s VVAttach | grep -q 'picked 2'
step 'camera'
adb shell am start -W -n space.vvvion.app/.MainActivity -a space.vvvion.app.action.CAMERA >/dev/null
ui_has 'content-desc="Take photo"'
sleep 4
adb exec-out screencap -p > emulator-evidence/camera.png
tap 'Take photo'
ui_has 'text="Retake"'
sleep 1
adb exec-out screencap -p > emulator-evidence/camera-review.png
tap 'Attach'
sleep 8
adb exec-out screencap -p > emulator-evidence/camera-in-chat.png
step 'text from another app'
adb shell am start -W -n space.vvvion.app/.ShareTarget -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT vvshared405 >/dev/null
ui_has 'vvshared405'
adb exec-out screencap -p > emulator-evidence/shared-text.png
step 'scanner frame'
hook frame
adb exec-out screencap -p > emulator-evidence/qr-frame.png
adb shell input keyevent KEYCODE_BACK
step 'answer in the notification'
adb shell settings put system notification_cooldown_enabled 0 || true

hook notice
adb logcat -d -s VVAttach | grep -q 'notice true'
adb shell cmd statusbar expand-notifications
adb exec-out screencap -p > emulator-evidence/notice.png
if ! ui_has 'text="(Reply|REPLY)"'; then tap 'Expand'; ui_has 'text="(Reply|REPLY)"'; fi
adb exec-out screencap -p > emulator-evidence/notice.png
adb shell cmd statusbar collapse
step 'fast first page'
adb shell am force-stop space.vvvion.app
adb logcat -c
adb shell am start -W -n space.vvvion.app/.MainActivity >/dev/null
sleep 12
adb logcat -d -s VVFirstPage > emulator-evidence/first-page.txt
adb logcat -d | grep -E 'Fully drawn space.vvvion.app|Displayed space.vvvion.app' >> emulator-evidence/first-page.txt || true
step 'offline'
# A fresh offline launch must reach the native recovery screen, without a blank browser error page.
adb shell svc wifi disable
adb shell svc data disable
adb shell am force-stop space.vvvion.app
adb shell am start -W -n space.vvvion.app/.MainActivity > emulator-evidence/offline-launch.txt
for attempt in {1..12}; do
  adb shell uiautomator dump /sdcard/offline.xml >/dev/null 2>&1 || true
  adb pull /sdcard/offline.xml emulator-evidence/offline.xml >/dev/null 2>&1 || true
  if [[ -f emulator-evidence/offline.xml ]] && grep -q 'space.vvvion.app:id/native_offline_screen' emulator-evidence/offline.xml; then break; fi
  sleep 2
done
grep -q 'space.vvvion.app:id/native_offline_screen' emulator-evidence/offline.xml
grep -q 'space.vvvion.app:id/native_offline_retry' emulator-evidence/offline.xml
adb exec-out screencap -p > emulator-evidence/offline.png
adb shell svc wifi enable
adb shell svc data enable
step 'connect'
# The VPN entry is native and available from its launcher shortcut without a profile.
adb shell cmd package query-services -a android.net.VpnService -p space.vvvion.app > emulator-evidence/vpn-service.txt
adb shell cmd package query-services -a android.service.quicksettings.action.QS_TILE -p space.vvvion.app > emulator-evidence/vpn-tile.txt
grep -q 'VvVpnService' emulator-evidence/vpn-service.txt
grep -q 'VpnTile' emulator-evidence/vpn-tile.txt
adb shell am start -W -n space.vvvion.app/.MainActivity -a space.vvvion.app.action.VPN > emulator-evidence/vpn-launch.txt
for attempt in {1..8}; do
  adb shell uiautomator dump /sdcard/vpn.xml >/dev/null 2>&1 || true
  adb pull /sdcard/vpn.xml emulator-evidence/vpn.xml >/dev/null 2>&1 || true
  if [[ -f emulator-evidence/vpn.xml ]] && grep -q 'VVVion Connect' emulator-evidence/vpn.xml; then break; fi
  sleep 2
done
grep -q 'VVVion Connect' emulator-evidence/vpn.xml
adb exec-out screencap -p > emulator-evidence/vpn.png
# Real connect -> disconnect through the service on the emulator. The debug-only hook stores a
# test profile with an unreachable TEST-NET server; the CI device pre-consents to VPN via appops.
vpn_hook() { adb shell am start -W -n space.vvvion.app/.vpn.VpnTestHook --es op "$1" >/dev/null; sleep 1; }
tun_up() { adb shell ls /sys/class/net | tr -d '\r' | grep -Eq '^tun[0-9]+$'; }
adb shell cmd appops set space.vvvion.app ACTIVATE_VPN allow
adb logcat -c
vpn_hook seed
# STOP without a running service must not crash and must not leave a foreground service.
vpn_hook disconnect
sleep 2
adb shell dumpsys activity services space.vvvion.app > emulator-evidence/vpn-idle-stop.txt
if grep -q 'isForeground=true' emulator-evidence/vpn-idle-stop.txt; then echo 'STOP started a foreground service'; exit 1; fi
# The native VVVion Connect screen with a saved profile; it stays open and follows the state.
adb shell am start -W -n space.vvvion.app/.MainActivity -a space.vvvion.app.action.VPN >/dev/null
sleep 4
adb exec-out screencap -p > emulator-evidence/vpn-screen-profile.png
# Connecting with the screen open: the screen and the service load the engine at the same moment.
vpn_hook connect
for attempt in {1..20}; do tun_up && break; sleep 1; done
adb shell ls /sys/class/net > emulator-evidence/vpn-net-connected.txt
adb shell dumpsys connectivity > emulator-evidence/vpn-connectivity-connected.txt
tun_up
adb exec-out screencap -p > emulator-evidence/vpn-connected.png
adb shell am start -W -n space.vvvion.app/.MainActivity -a space.vvvion.app.action.VPN >/dev/null
sleep 3
adb exec-out screencap -p > emulator-evidence/vpn-screen-connected.png
vpn_hook disconnect
for attempt in {1..15}; do tun_up || break; sleep 1; done
adb shell ls /sys/class/net > emulator-evidence/vpn-net-disconnected.txt
adb shell dumpsys connectivity > emulator-evidence/vpn-connectivity-disconnected.txt
if tun_up; then echo 'TUN is still up after Disconnect'; exit 1; fi
for attempt in {1..10}; do
  adb shell dumpsys activity services space.vvvion.app > emulator-evidence/vpn-services-after.txt
  grep -q 'VvVpnService' emulator-evidence/vpn-services-after.txt || break
  sleep 1
done
if grep -q 'VvVpnService' emulator-evidence/vpn-services-after.txt; then echo 'VPN service still running after Disconnect'; exit 1; fi
# Disconnect while the engine is still starting must not leave a tunnel behind.
adb shell am start -W -n space.vvvion.app/.vpn.VpnTestHook --es op connect >/dev/null
adb shell am start -W -n space.vvvion.app/.vpn.VpnTestHook --es op disconnect >/dev/null
sleep 6
adb shell ls /sys/class/net > emulator-evidence/vpn-net-stop-while-starting.txt
if tun_up; then echo 'TUN appeared after Disconnect during STARTING'; exit 1; fi
adb logcat -d -s VVVpnTest > emulator-evidence/vpn-lifecycle.txt
grep -q 'op=connect' emulator-evidence/vpn-lifecycle.txt
grep -q 'op=disconnect state=OFF' emulator-evidence/vpn-lifecycle.txt
echo 'VPN connect -> disconnect: TUN removed, service stopped'
# In-app path, as on VVVion Desktop: the vvvion://vpn deep link opens the native screen.
adb shell input keyevent 4 || true
adb shell am start -W -a android.intent.action.VIEW -d 'vvvion://vpn' >/dev/null
sleep 3
adb shell uiautomator dump /sdcard/vpn-deeplink.xml >/dev/null 2>&1 || true
adb pull /sdcard/vpn-deeplink.xml emulator-evidence/vpn-deeplink.xml >/dev/null 2>&1 || true
grep -q 'VVVion Connect' emulator-evidence/vpn-deeplink.xml
adb exec-out screencap -p > emulator-evidence/vpn-deeplink.png
cat emulator-evidence/vpn-lifecycle.txt
adb logcat -d -b crash > emulator-evidence/crash.txt
if grep -q 'Process: space.vvvion.app' emulator-evidence/crash.txt; then
  echo 'VVVion crashed during emulator smoke test'
  exit 1
fi
adb logcat -d -s VVWeb > emulator-evidence/web-console.txt
