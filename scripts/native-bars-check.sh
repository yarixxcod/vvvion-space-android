#!/usr/bin/env bash
# The real app with a tiny page in place of the site: the header and the menus over it, the way to the native chats and back.
set -uo pipefail
bad=0; step=0
dump() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb exec-out cat /sdcard/w.xml > shots/w.xml 2>/dev/null; }
snap() { step=$((step+1)); adb exec-out screencap -p > "shots/e2e${TABLET:+t}-$step-$1.png"; }
see() { # what, name of the picture
  for n in {1..8}; do dump; grep -q "$1" shots/w.xml && { snap "$2"; echo "ok $2"; return 0; }; sleep 1; done
  snap "$2-FAILED"; cp shots/w.xml "shots/e2e-$step.xml.txt"; echo "No \"$1\" at $2"; bad=1; return 1
}
tap() { # text or description, exactly
  dump
  at=$(python3 - "$1" <<'P'
import re,sys
s=open('shots/w.xml',encoding='utf-8',errors='replace').read()
hits=[m for n in re.findall(r'<node [^>]*>',s) for m in [re.search(r'(?:text|content-desc)="%s"'%re.escape(sys.argv[1]),n)] if m for m in [re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)]]
if hits: a=[int(x) for x in hits[-1].groups()]; print((a[0]+a[2])//2,(a[1]+a[3])//2)
P
)
  [ -n "$at" ] || { echo "Nothing to tap: $1"; bad=1; snap "tap-FAILED"; return 1; }
  adb shell input tap $at; sleep 1.5
}
# The settings are a screen of the app when the server knows the account API, and a panel of the page when it does not.
shut() { dump; if grep -q "Close panel" shots/w.xml; then tap "Close panel"; else tap "Close"; fi; }
adb shell pm grant space.vvvion.app android.permission.POST_NOTIFICATIONS || true
adb shell am start -W -S -n space.vvvion.app/.MainActivity >/dev/null; sleep 18
adb shell am start -W -n space.vvvion.app/.UiTestHook --es op stub >/dev/null; sleep 9
if [ -n "${TABLET:-}" ]; then
  see "Search or #tag" tablet-native-feed
  tap "Leisure"; see "Title play" tablet-leisure
  if grep -q 'text="More"\|content-desc="To chat"' shots/w.xml; then echo "A phone menu on the tablet"; bad=1; fi
  tap "Wallet"; see "Title bank" tablet-bank
  tap "Projects"; see "Page projects\|Finished in the chat\|did not load\|Find a project" tablet-projects
  tap "Storage"; see "Megadisk" tablet-storage
  tap "Chats"; see "Choose a chat\|Chats, messages, people" tablet-people
  exit $bad
fi
see "Search or #tag" native-feed
tap "Leisure"; see "Title play" leisure
tap "Touch me"; see "Touched" page-keeps-touch
tap "More"; see "Wallet" more; tap "Wallet"; see "Title bank" bank
tap "Profile and settings"; see "Open my profile" account
tap "Settings"; see "Panel settings\|Appearance and language" panel-over-page
if grep -q "Title bank" shots/w.xml; then echo "The bars stay over the panel"; bad=1; fi
shut; see "Title bank" panel-closed
tap "Chats"; see "Messages" people
tap "Profile and settings"; tap "Settings"; see "Panel settings\|Appearance and language" panel-over-chats
shut; sleep 1; see "Chats, messages, people" chats-again
tap "Leisure"; see "Title play" leisure-again
tap "To chat"; see "Write a message" ai
tap "Projects"; see "Page projects\|Finished in the chat\|did not load\|Find a project" projects
tap "Storage"; see "Megadisk" native-storage
tap "Chat"; see "Write a message" ai-again
# With a new server the search is a screen of the app, with an old one it is the panel of the page.
tap "Search"; see "Panel search\|People, chats, files" search-over-ai
if grep -q "Close the search" shots/w.xml; then tap "Close the search"; else shut; fi; see "Write a message" ai-after-search
tap "Circle"; tap "Services"; see "Title services\|Everyday essentials\|did not load" services
# From section to section, page to page: no frame may show the old section under the new header.
tap "Leisure"; see "Title play" leisure-from-services
adb shell settings put global animator_duration_scale 1
adb shell screenrecord --time-limit 14 --bit-rate 8000000 --size 540x1200 /sdcard/moves.mp4 & film=$!
sleep 1; for name in Feed Leisure Chats Leisure Services Feed; do dump; tap "$name"; done
wait $film || true; sleep 1; adb pull /sdcard/moves.mp4 "shots/moves.mp4" >/dev/null 2>&1 || true
adb shell settings put global animator_duration_scale 0
tap "Chats"; see "Chats, messages, people" people-after-moves
tap "To chat"; see "Write a message" ai-after-moves
# The player of the app: from the small bar to the whole screen and back, also with a finger.
tap "Circle"; see "Северный ветер" small-player
tap "Северный ветер"; see "Now playing" whole-player
adb shell input keyevent KEYCODE_BACK; sleep 1.5; see "Chats, messages, people" player-folded
if grep -q "Now playing" shots/w.xml; then echo "Back did not fold the player"; bad=1; fi
adb shell input swipe 400 1960 400 700 250; sleep 1.5; dump; if ! grep -q "Now playing" shots/w.xml; then adb shell input swipe 400 1960 400 600 500; sleep 1.5; fi; see "Now playing" player-pulled-up
adb shell input swipe 540 800 540 1800 400; sleep 1.5; dump; if grep -q "Now playing" shots/w.xml; then adb shell input swipe 540 800 540 1900 600; sleep 1.5; fi; see "Chats, messages, people" player-pulled-down
tap "VVVion Agent"; see "News of the service" agent
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell am start -W -n space.vvvion.app/.UiTestHook --es op banner >/dev/null; sleep 1.6; snap banner
adb shell dumpsys window windows | grep -q "VVVion notice" || { echo "No notice over the app"; bad=1; }
adb shell dumpsys activity services space.vvvion.app | grep -q NoticeService || { echo "No line for notifications"; bad=1; }
exit $bad
