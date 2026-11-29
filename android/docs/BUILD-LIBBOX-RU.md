# Сборка Android-ядра VVVion Connect

Установите Java 17, Android SDK с платформой 36 и Build Tools 35.0.0, версии Go и NDK из `android/libbox.lock.json`, а также Git, jq, curl и Python 3. Переменная `ANDROID_HOME` должна указывать на Android SDK.

```bash
sdkmanager "ndk;$(jq -r .ndk android/libbox.lock.json)"
bash scripts/build-android-libbox.sh
bash scripts/prepare-android-vpn-rules.sh
cd android
./gradlew --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Скрипт проверяет Git SHA до сборки. Он отключает сохранение снимков конфигурации и перенаправление stderr ядра в файл отчёта. `android/app/build/vpn/libbox.sha256` фиксирует хеш конкретной сборки, а файл lock фиксирует её исходники и инструменты. AAR остаётся артефактом сборки.
