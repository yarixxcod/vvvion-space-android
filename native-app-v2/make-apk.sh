#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
[[ -n "$sdk" && -x "$sdk/build-tools/37.0.0/apksigner" ]] || { echo 'Set ANDROID_HOME and install Android build-tools 37.0.0' >&2; exit 1; }
gradle="./gradlew"
[[ -x "$gradle" ]] || gradle=gradle
mkdir -p out
if [[ "${1:-}" == "--preview" ]]; then
  "$gradle" --no-daemon :app:testDebugUnitTest :app:lintPreview :app:assemblePreview
  cp app/build/outputs/apk/preview/app-preview.apk out/VVVionSpaceNative-4.0.0-preview.apk
  apk=out/VVVionSpaceNative-4.0.0-preview.apk
else
  : "${VV_NATIVE_KEYSTORE:?Use the existing Android release keystore path outside Git}"
  : "${VV_NATIVE_STORE_PASSWORD:?Provide using your local secret store}"
  : "${VV_NATIVE_ALIAS:?Provide the original alias}"
  : "${VV_NATIVE_KEY_PASSWORD:?Provide using your local secret store}"
  : "${VV_NATIVE_SIGNER_SHA256:?Verify against the existing Android release certificate}"
  [[ -f "$VV_NATIVE_KEYSTORE" && "$VV_NATIVE_SIGNER_SHA256" =~ ^[a-fA-F0-9]{64}$ ]]
  "$gradle" --no-daemon :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
  original=app/build/outputs/apk/release/app-release.apk
  output=$("$sdk/build-tools/37.0.0/apksigner" verify --print-certs "$original")
  [[ "$(awk -F': ' '/Signer #1 certificate SHA-256 digest:/ {print $2}' <<<"$output")" == "${VV_NATIVE_SIGNER_SHA256,,}" ]] || {
    echo 'Original APK signer does not match; release not copied.' >&2; exit 1;
  }
  cp "$original" out/VVVionSpaceNative-4.0.0.apk
  apk=out/VVVionSpaceNative-4.0.0.apk
fi
# Verify the delivered APK itself, not just the intermediate native library.
entries="$(unzip -Z -1 "$apk")"
for path in lib/arm64-v8a/libbox.so lib/armeabi-v7a/libbox.so \
  assets/vpn-rules/geoip-kz.srs assets/vpn-rules/geoip-ru-blocked.srs \
  assets/vpn-rules/geoip-ru.srs assets/vpn-rules/geosite-category-ru.srs \
  assets/vpn-rules/geosite-ru-blocked.srs; do
  grep -Fxq "$path" <<<"$entries" || { echo "Connect packaging is incomplete: $path" >&2; exit 1; }
done
badging="$("$sdk/build-tools/37.0.0/aapt2" dump badging "$apk")"
if grep -q '^application-debuggable' <<<"$badging"; then
  echo 'A debuggable APK is not a distributable preview or release.' >&2
  exit 1
fi
printf '%s\n' "$badging" | grep -E '^package:|^minSdkVersion:|^targetSdkVersion:|^native-code:'
"$sdk/build-tools/37.0.0/apksigner" verify --verbose --print-certs "$apk"
"$sdk/build-tools/37.0.0/zipalign" -c -P 16 4 "$apk"
wc -c "$apk"
sha256sum "$apk"
