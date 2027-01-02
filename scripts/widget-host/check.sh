#!/usr/bin/env bash
# check.sh <app.apk> <host.apk> [earlier.apk]: the widgets of the app inside another app, on a running emulator.
# With an earlier version they are placed first and the app is updated under the running launcher, as it happens on a phone.
set -uo pipefail
mkdir -p shots
adb install -r -g "${3:-$1}" || exit 1
adb install -r "$2" || exit 1
adb shell appwidget grantbind --package space.vvvion.widgethost --user 0
adb logcat -G 8M; adb logcat -c
shot() { adb shell am force-stop space.vvvion.widgethost; adb shell am start -W -n space.vvvion.widgethost/.Host "${@:2}" >/dev/null; sleep "${WAIT:-9}"; adb exec-out screencap -p > "shots/$1.png"; }
if [ -n "${3:-}" ]; then
  adb shell cmd uimode night yes; WAIT=20 shot before
  adb install -r -g "$1" || exit 1
  again() { adb shell am start -W -n space.vvvion.widgethost/.Host --ez again true "${@:2}" >/dev/null; sleep "${WAIT:-6}"; adb exec-out screencap -p > "shots/$1.png"; }
  WAIT=3 again after-at-once; WAIT=20 again after-1 --ei to 5; again after-2 --ei from 5; again after-previews-1 --ez previews true --ei to 5; again after-previews-2 --ez previews true --ei from 5
fi
adb shell cmd uimode night yes; WAIT=25 shot dark-1 --ei from 0 --ei to 5; shot dark-2 --ei from 5
shot dark-tall-1 --ei from 0 --ei to 4 --ei grow 80; shot dark-tall-2 --ei from 4 --ei grow 80
shot previews-1 --ez previews true --ei from 0 --ei to 5; shot previews-2 --ez previews true --ei from 5
adb shell cmd uimode night no; shot light-1 --ei from 0 --ei to 5; shot light-2 --ei from 5
adb logcat -d > shots/all.txt
grep -E "WHOST|AppWidgetHostView|RemoteViews|InflateException|AndroidRuntime" shots/all.txt | cut -c1-400 > shots/widgets.txt
head -c 60000 shots/widgets.txt > shots/w && mv shots/w shots/widgets.txt; rm -f shots/all.txt
cut -c34- shots/widgets.txt | grep -E "bad |Error|Exception|Caused" | sort | uniq -c | sort -rn | head -40
! grep -q "WHOST.*bad " shots/widgets.txt && grep -q "WHOST.*ok all" shots/widgets.txt
