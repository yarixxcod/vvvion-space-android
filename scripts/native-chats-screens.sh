#!/usr/bin/env bash
# Pictures of the native chats with sample data: no account and no network. A crash or a missing word fails the check.
set -euo pipefail
mkdir -p shots
bad=0
trap 'adb logcat -d -b crash > shots/crash.txt 2>&1 || true' EXIT
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell settings put system screen_off_timeout 1800000
sleep 10
adb install -r device-apk/app-debug.apk >/dev/null
look() { # name, screen, light, word that must be on the screen
  adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen "$2" --ez light "$3" >/dev/null
  for n in {1..12}; do
    sleep 1.5
    adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true
    adb exec-out cat /sdcard/w.xml > shots/w.xml 2>/dev/null || true
    if grep -q "isn't responding\|не отвечает" shots/w.xml; then adb shell input keyevent KEYCODE_ENTER; fi
    if grep -q "$4" shots/w.xml; then break; fi
  done
  adb exec-out screencap -p > "shots/$1.png"
  grep -q "$4" shots/w.xml || { echo "No \"$4\" on $1"; cp shots/w.xml "shots/$1.xml.txt"; bad=1; }
}
tap() { adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen "$2" --ez light "$3" >/dev/null; sleep 4; adb shell input tap $4; sleep 4; adb exec-out screencap -p > "shots/$1.png"; }
hit() { adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; local at; at=$(adb exec-out cat /sdcard/w.xml | python3 -c 'import re,sys; t=sys.stdin.read(); m=re.search(r"<node[^>]*(?:text|content-desc)=\"[^\"]*(?:"+sys.argv[1]+r")[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", t); print((int(m[1])+int(m[3]))//2, (int(m[2])+int(m[4]))//2) if m else ""' "$1"); [ -n "$at" ] || { echo "Nothing to tap: $1"; bad=1; return; }; adb shell input tap $at; sleep 3; }
# Every part stands alone, so that CI gives each its own emulator at the same time. Without PART all of them go one after another.
part() { [ -z "${PART:-}" ] || [ "$PART" = "$1" ]; }
if part screens-1; then
look list list false "Felmochka"
look room room false "ssh-fix-commands.txt"
look room-light room true "Felmochka"
look digest digest false "hh.kz"
look ai ai false "martinfowler"
hit "AI limits|Лимиты ИИ"; adb exec-out screencap -p > shots/ai-limits.png
look ai-light ai true "martinfowler"
look drawer drawer false "New chat\|Новый чат"
look ask ask false "11:00"
look welcome none true "VVVion"
look account account false "Магазин\|Shop"
look more more true "Хранилище\|Storage"
look storage storage false "Договор аренды"
look storage-light storage true "Договор аренды"
look storage-tiles storage-tiles false "Обложка"
look storage-mega storage-mega false "вублей\|vubles"
look files files false "отпуск\|Felmochka"
hit "circle-12.mp4"; adb exec-out screencap -p > shots/files-round.png
look ai-voice voice false "Аа"
look card card false "Откликов"
look card-light card true "Откликов"
look cards cards false "Файлы готовы"
look agent agent false "Обращение"
look connect connect false "Отключено\|Disconnected"
look connect-on connect-on true "Амстердам\|осталось\|left"
adb shell input swipe 540 1800 540 700 400; adb shell input swipe 540 1800 540 500 400; adb shell input swipe 540 1800 540 1000 400; sleep 1; adb exec-out screencap -p > shots/connect-on-down.png
look music music false "Северный ветер"
look music-queue music-queue false "Lavender"
look music-sound music-sound false "Басы\|Bass"
look mini mini true "Северный ветер"
look notice notice false "Макеты готовы"
look sounds sounds false "ибрац\|ibration"
look me me false "Алматы"
look me-light me true "Алматы"
look edit edit false "Публичн\|ПУБЛИЧН\|PUBLIC"
look away away false "18 мес\|18 months"
look away-kept away-kept false "хранится всегда\|kept forever"
look dj dj false "ИИ-диджей\|AI DJ"; hit "В дорогу|For the road"; sleep 2; adb exec-out screencap -p > shots/dj-mix.png
look dj-light dj true "ИИ-диджей\|AI DJ"
look music-far music-far false "Слушать здесь\|Listen here"
# The new look opens from under the finger; with animations on, as on a real phone.
adb shell settings put global animator_duration_scale 1; adb shell am force-stop space.vvvion.app; sleep 1
adb shell screenrecord --time-limit 9 --bit-rate 6000000 --size 540x1200 /sdcard/theme.mp4 & film=$!
sleep 1; adb shell am start -W -n space.vvvion.app/.ChatPreviewActivity --es screen theme --ez light false >/dev/null
wait $film || true; sleep 1; adb pull /sdcard/theme.mp4 shots/theme.mp4 >/dev/null 2>&1 || true
adb exec-out screencap -p > shots/theme.png; adb shell settings put global animator_duration_scale 0
# The photo of the profile moves here.
adb shell settings put global animator_duration_scale 1; look me-moving me false "Алматы"; sleep 2; adb exec-out screencap -p > shots/me-moving.png; adb shell settings put global animator_duration_scale 0
look app app false "WebView"
look app-light app true "WebView"
look about about false "ЧАСТЫЕ\|QUESTIONS"
look gift gift false "Космокот"
look settings settings false "ОСНОВНОЕ\|GENERAL"
look settings-light settings true "ОСНОВНОЕ\|GENERAL"
look link link false "Остаться\|Stay"
look link-light link true "Остаться\|Stay"
look guest guest false "Sign in\|Войти"
look guest-chats guest-chats true "Sign in or sign up\|Войти или создать"
look login login false "Forgot\|Забыли"
look login-light login true "Forgot\|Забыли"
look code code false "Посмотреть\|View"
look photo photo false "Готово\|Done"
look call-in call-in false "Felmochka"
look call-talk call-talk false "Felmochka"
fi
if part screens-2; then
look media media false "эфир"
look media-light media true "эфир"
look room-cards room-cards false "Как мы перенесли"
adb shell input swipe 540 600 540 1700 300; sleep 1; adb exec-out screencap -p > shots/room-cards-top.png
look room-cards-light room-cards true "Как мы перенесли"
look rich rich false "Второй шаг"
look rich-light rich true "Второй шаг"
adb shell input swipe 540 500 540 1700 300; sleep 1; adb exec-out screencap -p > shots/rich-top.png
look attach-none attach false "галерея\|gallery"
for name in media media-light rich room-cards; do adb push "shots/$name.png" "/sdcard/Pictures/$name.png" >/dev/null; adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/$name.png" >/dev/null; done; sleep 3
for right in READ_MEDIA_IMAGES READ_MEDIA_VIDEO READ_EXTERNAL_STORAGE; do adb shell pm grant space.vvvion.app android.permission.$right >/dev/null 2>&1 || true; done
look attach attach false "Недавние\|Recent"
hit "Выбрать|Select"; adb exec-out screencap -p > shots/attach-chosen.png
look attach-light attach true "Недавние\|Recent"
look attach-file attach-file false "Смета 2027"
look attach-money attach-money false "Сколько вублей\|How many"
look attach-place attach-place false "это место\|this place"
look attach-post attach-post false "Вышла версия"
look attach-contact attach-contact true "Felmochka"
look send send false "Смотри"
hit "Отправить позже|Send later"; adb exec-out screencap -p > shots/send-later.png
look question question false "Игривый"
look task task true "Сравнить"
look drawing drawing false "VVVion"
look stories stories false "Aigerim\|Айгерим"
look circle circle true "0:04"
look feed feed false "Как пользоваться"
look feed-light feed true "Айгерим"
look feed-ink-light feed-ink true "Проекты и Studio"
look feed-ink-dark feed-ink false "Проекты и Studio"
look profile-light account true "Настройки\|Settings"
look profile-dark account false "Настройки\|Settings"
# The phone really loses its network here and finds it again.
adb shell svc wifi disable; adb shell svc data disable; sleep 4
look net-off net true "Нет сети\|No network"
adb shell svc wifi enable; adb shell svc data enable
step=1; for state in "обновляем\|updating" "восстановлено\|Connected again"; do
  for n in {1..20}; do adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml > shots/w.xml; if grep -q "$state" shots/w.xml; then break; fi; sleep .5; done
  adb exec-out screencap -p > "shots/net-$step.png"; step=$((step + 1)); grep -q "$state" shots/w.xml || { echo "The line about the network does not say: $state"; bad=1; }
done
sleep 8; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml > shots/w.xml
! grep -q "восстановлено\|Connected again" shots/w.xml || { echo "The line about the network does not leave"; bad=1; }
look post post false "сохранил"
look projects projects false "Магазин пластинок"
hit "Create|Создать"; adb exec-out screencap -p > shots/projects-new.png
look projects-light projects true "Игра с птицей"
look services services false "Projects\|Проекты"
look services-light services true "Voice Studio"
look wallet bank false "YARO26"
look wallet-light bank true "Top up\|Пополнить"
look shop shop false "Premium"
look shop-light shop true "Premium"
adb shell input swipe 540 1700 540 500 300; sleep 1; adb exec-out screencap -p > shots/shop-down.png
look shop-food shop-food false "Пончик\|Donut"
adb shell input swipe 540 1700 540 700 300; sleep 1; adb exec-out screencap -p > shots/shop-food-down.png
look topup topup false "CryptoBot"
look topup-light topup true "CryptoBot"
look widgets widgets false "Felmochka"
look widgets-light widgets true "Felmochka"
look widgets-more widgets-more false "12"
look widgets-more-light widgets-more true "12"
look widgets-looks widgets-looks false "VVVion Connect"
look widgets-looks-light widgets-looks true "VVVion Connect"
look leisure-read leisure-read false "Маяк на краю карты"
look leisure-read-light leisure-read true "Маяк на краю карты"
look reader reader false "Лестница"
look reader-light reader true "Лестница"
adb shell input tap 540 1200; sleep 1; adb exec-out screencap -p > shots/reader-clean.png
look leisure-watch leisure-watch false "Как устроен маяк"
look leisure-listen leisure-listen false "Северный ветер"
look leisure-listen-light leisure-listen true "Северный ветер"
look leisure-online leisure-online false "Ночной поезд"
hit "Песня, исполнитель|A song, an artist"; adb shell input text "Leya"; sleep 3; adb exec-out screencap -p > shots/leisure-online-find.png; adb shell input keyevent 4
adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml > shots/w.xml; grep -q "Artist\|Исполнитель" shots/w.xml || { echo "The big catalogue finds nothing"; bad=1; }
look leisure-online leisure-online false "Ночной поезд"
adb shell input swipe 540 1500 540 800 300; sleep 1; adb exec-out screencap -p > shots/leisure-online-down.png
look leisure-online-light leisure-online true "Ночной поезд"
look leisure-music leisure-music false "Ночной поезд"
for n in 1 2 3; do adb shell input swipe 540 1700 540 500 300; sleep 1; adb exec-out screencap -p > shots/leisure-music-$n.png; done
look leisure-mine leisure-mine false "Offline\|Без сети"
adb shell input swipe 540 1700 540 700 300; sleep 1; adb exec-out screencap -p > shots/leisure-mine-down.png
adb shell input swipe 540 1700 540 500 300; sleep 1; adb exec-out screencap -p > shots/leisure-listen-down.png
look leisure-play leisure-play false "Звёздный сад\|Star Garden"
look leisure-play-light leisure-play true "Звёздный сад\|Star Garden"
adb shell input swipe 540 1700 540 300 300; sleep 1; adb exec-out screencap -p > shots/leisure-play-down.png
for game in snake tiles garden blocks mine slide; do look game-$game-ready game-$game false "Начать\|Start"; hit "Начать|Start"; sleep 1; adb exec-out screencap -p > shots/game-$game.png; done
look leisure-big leisure-big false "Белая ночь\|White Night"
look novella novella false "Начать\|Begin"
hit "Начать|Begin"; sleep 1; adb exec-out screencap -p > shots/novella-adult.png
hit "Мне есть 18|I am 18 or older"; sleep 2; adb exec-out screencap -p > shots/novella-look.png
hit "Войти в историю|Enter the story"; sleep 3; adb exec-out screencap -p > shots/novella-first.png
for page in say duo kirill ask wear finish walk; do look novella-$page-door novella-$page false "Продолжить\|Continue\|Открыть финал\|Open the ending"; hit "Продолжить|Continue|Открыть финал|Open the ending"; sleep 6; adb exec-out screencap -p > shots/novella-$page.png; done
hit "Меню истории|Story menu"; sleep 1; adb exec-out screencap -p > shots/novella-menu.png
hit "Концовки и награды|Endings and prizes"; sleep 1; adb exec-out screencap -p > shots/novella-prizes.png
look game-career-meet game-career-meet false "Взяться за дело\|Get to work"
look game-career game-career false "Улучшения\|Upgrades"
for n in 1 2 3; do adb shell input tap 540 900; done; adb exec-out screencap -p > shots/game-career-tap.png
hit "Гардероб|Wardrobe"; adb exec-out screencap -p > shots/game-career-wear.png
hit "Книга|Book"; adb exec-out screencap -p > shots/game-career-story.png
look game-career-up game-career-up false "Повышение\|Promotion"; hit "Повышение|Promotion"; adb exec-out screencap -p > shots/game-career-card.png
look game-stall game-stall false "Мешок\|Bag"
hit "Мешок, взять|The bag, take"; adb exec-out screencap -p > shots/game-stall-bag.png
look game-memory game-memory true "Пары\|Pairs"
look game-lights game-lights false "горит\|lit"
look game-quiz game-quiz false "Вопрос\|Question"
look studio studio false "Video Studio"
hit "Storyboard|Раскадровка"; adb exec-out screencap -p > shots/studio-board.png
look studio-light studio true "Video Studio"
look studio-next clip false "Продолжение\|Continues"
look voice-studio voice-studio false "Voice Studio"
fi
if part screens-3; then
look weather weather false "Алматы"
look weather-light weather true "Алматы"
look rates fx false "USD"
look speed speed false "Мбит\|Mbps"
look calendar calendar false "Стоматолог"
hit "Event|Событие"; sleep 1; adb exec-out screencap -p > shots/calendar-new.png
look calendar-light calendar true "Стоматолог"
hit "Free time|Свободное время"; sleep 2; adb exec-out screencap -p > shots/calendar-free.png
look calendar-event calendar-event false "Абая 52"
look alarm alarm false "На работу"
hit "Add|Добавить"; adb exec-out screencap -p > shots/alarm-new.png
look alarm-light alarm true "На работу"
hit "Timer|Таймер"; adb exec-out screencap -p > shots/alarm-timers.png
hit "Stopwatch|Секундомер"; hit "Start|Старт"; adb exec-out screencap -p > shots/alarm-watch.png
look alarm-ring alarm-ring false "На работу"
look alarm-over alarm-timer false "Паста"
# A timer for real: the phone sleeps, Android wakes the app, and the screen comes over everything with its sound.
adb shell pm grant space.vvvion.app android.permission.POST_NOTIFICATIONS || true
adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen alarm-real >/dev/null
sleep 2; adb shell dumpsys alarm > shots/alarm-set.txt; grep -q "space.vvvion.app.ALARM" shots/alarm-set.txt || { echo "Android has no alarm of ours"; bad=1; }
adb shell input keyevent KEYCODE_SLEEP; sleep 18
adb shell dumpsys activity services space.vvvion.app > shots/alarm-service.txt; grep -q "AlarmService" shots/alarm-service.txt || { echo "The alarm does not ring"; bad=1; adb logcat -d -t 400 > shots/alarm-log.txt || true; }
adb shell dumpsys audio | grep -q "USAGE_ALARM" || { echo "No sound of an alarm"; bad=1; }
adb exec-out screencap -p > shots/alarm-real.png
hit "Turn off|Выключить"
adb shell dumpsys activity services space.vvvion.app | grep -q "AlarmService" && { echo "The alarm goes on after it was turned off"; bad=1; } || true
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 1
look lock lock false "Make up a code\|Придумать код"
hit "Make up a code|Придумать код"; sleep 1; adb exec-out screencap -p > shots/lock-new.png
look lock-on lock-on true "Turn the lock off\|Выключить защиту"
look lock-screen lock-screen false "Enter the code\|Введите код"
look lock-screen-light lock-screen true "Enter the code\|Введите код"
look deck deck false "Слайд первый"
# The lock for real: a code is set, the app starts anew, asks for it, refuses a wrong one and opens with the right one.
adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen lock-set >/dev/null; sleep 5
look lock-live list false "Enter the code\|Введите код"
if grep -q "Felmochka" shots/w.xml; then echo "The chats are read under the lock"; bad=1; fi
for digit in 1 3 7 9; do hit "$digit"; done; sleep 1; adb exec-out screencap -p > shots/lock-wrong.png
for digit in 2 5 8 0; do hit "$digit"; done; sleep 2; adb exec-out screencap -p > shots/lock-open.png
adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml | grep -q "Felmochka" || { echo "The right code did not open the app"; bad=1; }
# The app itself: closed with the code, and its picture is not among the open apps.
adb shell am start -W -S -n space.vvvion.app/.MainActivity >/dev/null; sleep 8; adb exec-out screencap -p > shots/lock-main.png
adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell input keyevent KEYCODE_APP_SWITCH; sleep 2; adb exec-out screencap -p > shots/lock-recents.png; adb shell input keyevent KEYCODE_HOME
# Left and opened again at once: the code is asked for without any pause.
adb shell am start -W -n space.vvvion.app/.MainActivity >/dev/null; sleep 3; for digit in 2 5 8 0; do hit "$digit"; done; sleep 3; adb exec-out screencap -p > shots/lock-inside.png
adb shell input keyevent KEYCODE_HOME; sleep 1; adb shell am start -W -n space.vvvion.app/.MainActivity >/dev/null; sleep 2
adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml > shots/w.xml; adb exec-out screencap -p > shots/lock-again.png
grep -q "Enter the code\|Введите код" shots/w.xml || { echo "The app opened without the code"; cp shots/w.xml shots/lock-again.xml.txt; bad=1; }
# The app itself goes to the files of the phone: coming back asks nothing, even when Android has taken the app out of memory meanwhile.
for way in stay killed; do
  adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen lock-errand >/dev/null; sleep 4
  for digit in 2 5 8 0; do hit "$digit"; done; sleep 7; adb exec-out screencap -p > "shots/lock-picker-$way.png"
  if [ "$way" = killed ]; then adb shell am kill space.vvvion.app; sleep 2; echo "Process under the picker: $(adb shell pidof space.vvvion.app || echo gone)"; fi
  adb shell input keyevent KEYCODE_BACK; sleep 6
  adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml > shots/w.xml; adb exec-out screencap -p > "shots/lock-errand-$way.png"
  grep -q "Felmochka" shots/w.xml || { echo "The code was asked for after the app's own file picker: $way"; cp shots/w.xml "shots/lock-errand-$way.xml.txt"; bad=1; }
done
# And what the person leaves by themselves still closes.
adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell am start -W -n space.vvvion.app/.ChatPreviewActivity --es screen lock-errand >/dev/null; sleep 2
adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml > shots/w.xml
grep -q "Enter the code\|Введите код" shots/w.xml || { echo "Left after an errand, the app did not ask for the code"; adb exec-out screencap -p > shots/lock-after.png; bad=1; }
adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen lock-clear >/dev/null; sleep 2
look speed-done speed-done false "Готово\|Done"
look speed-light speed-done true "Готово\|Done"
look news news false "Tengrinews"
look article article false "Жибек"
look article-light article true "Жибек"
look grab grab false "SoundCloud"
look grab-found grab-found false "1080p"
look grab-done grab-done true "Поделиться\|Share"
look api api false "Cursor"
look api-light api true "Cursor"
look ai-settings ai-settings false "Искорка"
look ai-settings-light ai-settings true "Искорка"
look pet pet false "Радость\|Joy"
hit "Яблоко, 12|Apple, 12"
adb exec-out screencap -p > shots/pet-fed.png
look pet-again pet false "Радость\|Joy"; hit "День 6|Day 6"; adb exec-out screencap -p > shots/pet-way.png
# With animations on, as on a real phone: the piece flies, is bitten and the pet is glad.
adb shell settings put global animator_duration_scale 1; look pet-live pet-gift false "Рыжик"
at=$(python3 -c 'import re; m=re.search(r"content-desc=\"(?:Яблоко|Apple), 12\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", open("shots/w.xml").read()); print((int(m[1])+int(m[3]))//2, (int(m[2])+int(m[4]))//2)') || { echo "No apple to give"; bad=1; }
adb shell screenrecord --time-limit 7 --bit-rate 6000000 --size 540x1200 /sdcard/pet.mp4 & film=$!
sleep 2; adb shell input tap $at; wait $film || true; sleep 1; adb pull /sdcard/pet.mp4 shots/pet.mp4 >/dev/null 2>&1 || true
adb exec-out screencap -p > shots/pet-gift.png
adb shell settings put global animator_duration_scale 0
# The look of the pet: worn, the panel, and a drawing part by part.
look pet-look pet-look false "Внешность\|Look"; hit "Внешность|Look"; sleep 1; adb exec-out screencap -p > shots/pet-look-panel.png
adb shell settings put global animator_duration_scale 1
hit "Каким он должен быть|What it should be like"; sleep 1; adb shell input text "dragon"; adb shell input keyevent 4; sleep 1; hit "Преобразить|Transform"; sleep 4; adb exec-out screencap -p > shots/pet-look-drawing.png; sleep 9; adb exec-out screencap -p > shots/pet-look-ready.png
adb shell settings put global animator_duration_scale 0
look pet-more pet-gift false "Рыжик"; adb shell input swipe 1000 1800 100 1800 200; sleep 1; adb shell input swipe 1000 1800 100 1800 200; sleep 1; hit "Пицца, |Pizza, "; adb exec-out screencap -p > shots/pet-buy.png
look face-stage face-stage false "Искра\|Spark"
look face-look face-look false "Кот учёный"; sleep 3; adb exec-out screencap -p > shots/face-look.png
look ai-look ai-look false "martinfowler"; adb shell input swipe 540 500 540 1500 300; sleep 2; adb exec-out screencap -p > shots/ai-look.png
look ai-settings-look ai-settings-look true "Кот учёный"
look news-light news true "Tengrinews"
look voice-clone voice-clone false "Образец\|sample"
look voice-talk voice-talk true "Ещё реплика\|One more line"
look second second false "Резервные\|Spare codes"
look second-light second true "Резервные\|Spare codes"
look login-second login-second false "Второй шаг\|Second step"
look roles roles false "Мои персонажи\|My characters"
look rates-light fx true "KZT"
look search search false "Слушальня"
look search-found search-found false "Северина Ли"
look search-found-light search-found true "Северный ветер"
look artist artist false "Слушать\|Play"
look artist-light artist true "Слушать\|Play"
look doc-md notes.md false "Слайд 1"
look doc-long long.txt true "строка 1:"
adb shell input swipe 540 1900 540 400 120; adb shell input swipe 540 1900 540 400 120; sleep 1; adb exec-out screencap -p > shots/doc-long-scrolled.png
# The answer in motion: the text grows from picture to picture and ends whole.
# With animations on, as on a real phone: the film shows whether the text goes evenly.
adb shell settings put global animator_duration_scale 1; adb shell am force-stop space.vvvion.app; sleep 1
adb shell screenrecord --time-limit 12 --bit-rate 6000000 --size 540x1200 /sdcard/stream.mp4 & film=$!
sleep 1; adb shell am start -W -n space.vvvion.app/.ChatPreviewActivity --es screen stream --ez light false >/dev/null
wait $film || true; sleep 1; adb pull /sdcard/stream.mp4 shots/stream.mp4 >/dev/null 2>&1 || true
adb shell dumpsys gfxinfo space.vvvion.app > shots/stream-frames.txt 2>&1 || true
sleep 1; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; adb exec-out cat /sdcard/w.xml > shots/w.xml; adb exec-out screencap -p > shots/stream-end.png
grep -q "Конец потока" shots/w.xml || { echo "The answer did not end"; bad=1; }
adb shell settings put global animator_duration_scale 0
look doc-word plan.docx false "План запуска"
look doc-excel budget.xlsx true "1250.5"
look doc-slides deck.pptx false "Второй слайд"
look doc-site site.zip false "Скрипт работает, сеть закрыта"
look doc-pdf report.pdf true "1 / 3"
fi
if part touch; then
# What another device did comes by itself: new words, a removed answer, a removed talk.
look sync-before sync false "удалят в браузере"
sleep 14; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb exec-out cat /sdcard/w.xml > shots/w.xml; adb exec-out screencap -p > shots/sync-after.png
grep -q "Вопрос из браузера" shots/w.xml && grep -q "пришёл сам" shots/w.xml && ! grep -q "удалят в браузере" shots/w.xml || { echo "The talk did not follow the other device"; bad=1; }
look gone-before gone false "удалят в браузере"
sleep 14; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb exec-out cat /sdcard/w.xml > shots/w.xml; adb exec-out screencap -p > shots/gone-after.png
! grep -q "Сколько ехать" shots/w.xml || { echo "A deleted talk stays on the screen"; bad=1; }
# The model and the roles: a face for each role, a way back to none, and a list that scrolls.
look model-before ai false "martinfowler"
hit "GPT-5"; adb exec-out screencap -p > shots/model.png
hit "Спокойный|Calm"; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1; adb exec-out cat /sdcard/w.xml > shots/w.xml; adb exec-out screencap -p > shots/roles.png
grep -q "Без роли\|No role" shots/w.xml || { echo "No way back to no role"; bad=1; }
# A hold on a thing shows what can be done with it.
press() { # name, screen, light, what to hold, a word of the menu, a tap before
  adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen "$2" --ez light "$3" >/dev/null; sleep 5
  [ -z "${6:-}" ] || { adb shell input tap $6; sleep 3; }
  adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true
  # What is below the screen is brought into it first.
  adb exec-out cat /sdcard/w.xml | grep -qE "$4" || { adb shell input swipe 540 1700 540 700 500; sleep 2; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; }
  local at; at=$(adb exec-out cat /sdcard/w.xml | python3 -c 'import re,sys; t=sys.stdin.read(); m=re.search(r"<node[^>]*(?:text|content-desc)=\"[^\"]*(?:"+sys.argv[1]+r")[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", t); print((int(m[1])+int(m[3]))//2, (int(m[2])+int(m[4]))//2) if m else None' "$4")
  # Under the menu of the app a hold would open the menu of a tab.
  if [ -n "$at" ] && [ "$1" != hold-menu ] && [ "$1" != hold-mini ] && [ "${at#* }" -gt 1850 ]; then adb shell input swipe 540 1500 540 900 500; sleep 2; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; at=$(adb exec-out cat /sdcard/w.xml | python3 -c 'import re,sys; t=sys.stdin.read(); m=re.search(r"<node[^>]*(?:text|content-desc)=\"[^\"]*(?:"+sys.argv[1]+r")[^\"]*\"[^>]*bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", t); print((int(m[1])+int(m[3]))//2, (int(m[2])+int(m[4]))//2) if m else None' "$4"); fi
  if [ -z "$at" ]; then echo "Nothing to hold on $1"; bad=1; return; fi
  adb shell input swipe $at $at 900; sleep 3
  adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true
  adb exec-out cat /sdcard/w.xml > shots/w.xml; adb exec-out screencap -p > "shots/$1.png"
  grep -q "$5" shots/w.xml || { echo "No \"$5\" on $1"; bad=1; }
}
press hold-chat list false "Наброски нового" "Без звука\|Mute"
press hold-group list true "Разработка Core" "Покинуть группу\|Leave the group"
press hold-ai ai false "Рецепт на вечер" "Удалить диалог\|Delete the chat" "85 170"
press hold-service services false "Voice Studio" "Поделиться ссылкой\|Share the link"
press hold-song music-queue false "Lavender" "Убрать из очереди\|Remove from the queue"
press hold-mini mini true "Северный ветер" "Открыть очередь\|Open the queue"
press hold-found search-found false "Северный ветер" "Открыть\|Open"
press hold-story stories false "Felmochka" "Смотреть\|Watch"
press hold-menu list false "Сервисы|Services" "Хранилище\|Storage"
press hold-file files true "отпуск" "Показать в чате\|Show in the chat"
adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen list --ez light false >/dev/null; sleep 5
adb shell input swipe 540 1500 540 900 500; sleep 2; adb shell uiautomator dump /sdcard/w.xml >/dev/null 2>&1 || true; row=$(adb exec-out cat /sdcard/w.xml | grep -o 'text="Разработка Core"[^>]*bounds="\[[0-9]*,[0-9]*' | grep -o '[0-9]*$' | head -1 || true)
[ -n "$row" ] || { echo "No talk to slide"; bad=1; }
if [ -n "$row" ]; then adb shell input motionevent DOWN 300 $((row + 20)); for x in 360 440 540 640; do adb shell input motionevent MOVE $x $((row + 20)); done; sleep 1; adb exec-out screencap -p > shots/slide-chat.png; adb shell input motionevent UP 640 $((row + 20)); fi
tap story stories false "520 680"
tap circle-loud circle false "300 700"
tap editor editor true "1005 370"
for permission in CAMERA RECORD_AUDIO; do adb shell pm grant space.vvvion.app android.permission.$permission || true; done
hold() { # name, whether the mode is changed first, the end of the finger
  adb shell am start -W -S -n space.vvvion.app/.ChatPreviewActivity --es screen room --ez light false >/dev/null; sleep 4
  if [ "$2" = switch ]; then adb shell input tap 1005 2198; sleep 1; fi
  adb shell input motionevent DOWN 1005 2198; sleep ${4:-3}
  adb exec-out screencap -p > "shots/$1.png"
  if [ -n "$3" ]; then adb shell input motionevent MOVE $3; sleep 1; adb exec-out screencap -p > "shots/$1-locked.png"; adb shell input motionevent UP $3; [ -z "${5:-}" ] || adb shell input tap $5; else adb shell input motionevent UP 1005 2198; fi
  sleep 3; adb exec-out screencap -p > "shots/$1-after.png"
}
hold voice keep ""
hold voice-lock keep "1005 1950"
adb logcat -c || true
hold film switch "" 14
hold film-lock keep "1005 1950" 9 "858 2190"
hold film-cancel keep "700 2198" 9
adb logcat -d | grep -iE "VVRound|CameraX|Recorder|VideoCapture|Camera2|CameraService" | tail -400 > shots/camera.txt || true
look ai-call ai-call false "VVVion"
tap room-about room false "1010 170"
tap room-attach room true "74 2198"
tap room-emoji room false "860 2198"
tap ai-add ai false "104 2010"
tap ai-model ai false "640 2010"
tap ai-more ai false "1005 170"
tap ai-list ai false "85 170"
fi
if part way; then WALK=sections bash scripts/native-bars-check.sh || bad=1; fi
if part player; then
# The song that the player of the app is found with: the samples leave it there.
look seed-music music false "Северный ветер"
look seed-queue music-queue false "Lavender"
look seed-mini mini true "Северный ветер"
WALK=player bash scripts/native-bars-check.sh || bad=1
fi
if part tablet; then
# The same app on a tablet: one menu at the left edge, chats beside the talk, nothing of the page doubled.
adb shell wm size 1600x2560; adb shell wm density 320; sleep 4
look tablet-room room false "Services\|Сервисы"
look tablet-chats list true "Choose a chat\|Выберите чат"
look tablet-ai ai false "martinfowler"
look tablet-feed feed true "Как пользоваться"
look tablet-services services false "Storage\|Хранилище"
look tablet-login login false "Forgot\|Забыли"
look tablet-settings settings false "AI writes\|ИИ печатает"
TABLET=1 bash scripts/native-bars-check.sh || bad=1
adb shell wm size 2560x1600; sleep 4
look tablet-wide room false "Services\|Сервисы"
look tablet-wide-welcome welcome false "Voice Studio"
look tablet-wide-ai ai true "martinfowler"
look tablet-wide-services services false "Storage\|Хранилище"
look tablet-wide-profile account false "Магазин\|Shop"
look tablet-wide-shop shop true "Premium"
look tablet-wide-wallet bank false "YARO26"
look tablet-wide-feed feed false "Как пользоваться"
look tablet-wide-games leisure-big false "Fusion Catering"
look tablet-wide-mini leisure-play false "Звёздный сад\|Star Garden"
look tablet-wide-career game-career false "Улучшения\|Upgrades"
look tablet-wide-novella novella-duo false "Продолжить\|Continue"; hit "Продолжить|Continue"; sleep 6; adb exec-out screencap -p > shots/tablet-wide-novella.png
look tablet-wide-pet pet false "Радость\|Joy"
adb shell wm size reset; adb shell wm density reset; sleep 3
fi
rm -f shots/w.xml
adb logcat -d -b crash > shots/crash.txt 2>&1 || true
if grep -q 'space.vvvion.app' shots/crash.txt; then head -c 3000 shots/crash.txt; exit 1; fi
[[ $bad == 0 ]]
