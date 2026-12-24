# VVVion Space — Android

> **Текущая база Android: `android-4` (4.0.6).** Новые ветки и PR направляйте сюда. [Правила Android 4.x](AGENTS.md).

Самостоятельный Gradle-проект приложения `space.vvvion.app`. Рабочая ветка: **`uiux-polish-3.0.1`**. Исходники находятся в [`android/`](android/).

Android 7+ · compile/target SDK 36 · Java 17 · Gradle 8.13 · AGP 8.11.1 · версия 4.0.6 (33).

## Сборка и установка

Откройте папку `android/` в Android Studio либо выполните:

```sh
cd android
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Перед Gradle подготовьте ядро и наборы правил по [инструкции VVVion Connect](android/docs/BUILD-LIBBOX-RU.md).

Результат: `android/app/build/outputs/apk/debug/app-debug.apk`.

[GitHub Actions](https://github.com/yarixxcod/vvvion-space-android/actions/workflows/android-hybrid.yml) автоматически собирает Debug APK после изменений Android-кода в рабочей ветке, проверяет release/R8 и запускает тест установленного APK на Android 16. В завершённом запуске скачайте Artifact `vvvion-space-android-N`: внутри APK с версией в имени и `SHA256SUMS.txt`. Отдельные Artifacts содержат lint/test reports и снимки эмулятора. Повторить существующий запуск можно через **Re-run jobs**. Пока default branch репозитория — `main` с начальным README, открывайте исходники по ссылке на `uiux-polish-3.0.1`; основной `main` при переносе не изменялся.

Сборка не требует Node.js, веб-репозитория, Vercel, доступа к Neon или ключей серверных API.

## Как связан с сайтом

Приложение — онлайн-гибрид: нативные Android-модули и существующий React-интерфейс по HTTPS с `vvvion.space`. Аккаунты, покупки, Вубли и API общие с сайтом. Этот репозиторий не содержит сервер, миграции базы или команды деплоя сайта.

В APK входят статические ресурсы `assets/www` для работы APK. Сайт отдаёт актуальные данные и интерфейс через WebView, приложение также сохраняет нативный кеш. Первое открытие чата требует интернета; при отсутствии сети доступен встроенный экран восстановления. Нативные bridge/loader, иконки, темы и остальные Android-ресурсы включены в APK.

## Подпись и push

В новом репозитории нужно отдельно настроить Actions Secrets — секреты исходного репозитория автоматически не переносятся:

| Secret | Назначение |
| --- | --- |
| `VV_FIREBASE_JSON` | Firebase Android client JSON для `space.vvvion.app` |
| `VV_KEYSTORE_B64` | Прежний release keystore в Base64 |
| `VV_STORE_PASS` | Пароль keystore |
| `VV_KEY_ALIAS` | Alias прежнего ключа |
| `VV_KEY_PASS` | Пароль ключа |

Без Firebase JSON собирается вариант без удалённого FCM push. Без полного набора подписи CI выдаёт Debug APK и проверяет unsigned Release, но не публикует unsigned файл как устанавливаемый Release. С настроенной подписью CI добавит Release APK и AAB.

**Сохраняйте прежний release-сертификат:** новый ключ или Debug-подпись не обновят установленное приложение с другой подписью. Не удаляйте приложение с несинхронизированными локальными чатами ради обхода ошибки подписи. Для verified App Links необходим отпечаток итогового сертификата в `assetlinks.json` на сайте; этот перенос сайт не меняет.

Ключи, Firebase JSON, SDK-пути и результаты сборок исключены из Git. Не добавляйте серверные ключи и пароли в исходники.

Подробности модулей и границ проверки: [`android/README.md`](android/README.md). Происхождение импорта: [`SOURCE.md`](SOURCE.md).

## Лицензия Android-приложения

[GPL-3.0-or-later](LICENSE). Сайт и сервер — отдельные программы. Сторонние компоненты, исходники ядра и товарные знаки перечислены в [NOTICE](NOTICE.md).
