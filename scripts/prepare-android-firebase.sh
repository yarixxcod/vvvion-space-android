#!/usr/bin/env bash
# The client file of Firebase: which project the app belongs to. It holds no private key and travels inside every APK, so it is not a secret;
# still it is kept out of this repository. The secret of the workflow comes first, otherwise the public file of the site is taken and checked.
set -euo pipefail
out=android/app/google-services.json
commit=e5dadc5be7cf869302908a3b6b12371c6d85ce6e want=f6cdedc37dcf665d5a372d02446565d675d7d57a7dc7bde31e1c382944f775e9
if [ -n "${VV_FIREBASE_JSON:-}" ]; then printf '%s' "$VV_FIREBASE_JSON" > "$out"
else
  curl -fsSL --retry 4 "https://raw.githubusercontent.com/yarixxcod/vvvion-space/$commit/attachments/google-services.json" -o "$out"
  echo "$want  $out" | sha256sum --check --strict --quiet
fi
jq -e '.client[] | select(.client_info.android_client_info.package_name == "space.vvvion.app")' "$out" >/dev/null
echo '::notice title=Firebase::yes'
