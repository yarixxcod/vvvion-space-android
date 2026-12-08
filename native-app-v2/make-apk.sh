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
  cp app/build/outputs/apk/preview/app-preview.apk out/VVVionNative-2.0.1-preview.apk
  apk=out/VVVionNative-2.0.1-preview.apk
else
  : "${VV_NATIVE_KEYSTORE:?Use the original Native 1.0 keystore path outside Git}"
  : "${VV_NATIVE_STORE_PASSWORD:?Provide using your local secret store}"
  : "${VV_NATIVE_ALIAS:?Provide the original alias}"
  : "${VV_NATIVE_KEY_PASSWORD:?Provide using your local secret store}"
  : "${VV_NATIVE_SIGNER_SHA256:?Verify against the currently installed Native 1.0 APK}"
  [[ -f "$VV_NATIVE_KEYSTORE" && "$VV_NATIVE_SIGNER_SHA256" =~ ^[a-fA-F0-9]{64}$ ]]
  "$gradle" --no-daemon :app:testDebugUnitTest :app:lintRelease :app:assembleRelease
  original=app/build/outputs/apk/release/app-release.apk
  output=$("$sdk/build-tools/37.0.0/apksigner" verify --print-certs "$original")
  [[ "$(awk -F': ' '/Signer #1 certificate SHA-256 digest:/ {print $2}' <<<"$output")" == "${VV_NATIVE_SIGNER_SHA256,,}" ]] || {
    echo 'Original APK signer does not match; release not copied.' >&2; exit 1;
  }
  cp "$original" out/VVVionNative-2.0.1.apk
  apk=out/VVVionNative-2.0.1.apk
fi
"$sdk/build-tools/37.0.0/apksigner" verify --verbose --print-certs "$apk"
wc -c "$apk"
sha256sum "$apk"
