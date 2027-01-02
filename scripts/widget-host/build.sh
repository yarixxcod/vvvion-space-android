#!/usr/bin/env bash
# Builds the small launcher without Gradle: build.sh <out.apk>
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd); out=$1; work=$(mktemp -d)
tools=$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1); jar=$(ls -d "$ANDROID_HOME"/platforms/android-3[4-9]/android.jar | sort -V | tail -1)
"$tools/aapt2" link -o "$work/base.apk" --manifest "$here/AndroidManifest.xml" -I "$jar"
javac -nowarn -source 11 -target 11 -classpath "$jar" -d "$work/classes" "$here/Host.java" 2>/dev/null || javac -classpath "$jar" -d "$work/classes" "$here/Host.java"
"$tools/d8" --lib "$jar" --min-api 26 --output "$work" $(find "$work/classes" -name '*.class')
(cd "$work" && zip -q base.apk classes.dex)
"$tools/zipalign" -f 4 "$work/base.apk" "$work/aligned.apk"
[ -f "$work/k" ] || keytool -genkeypair -keystore "$work/k" -storepass android -keypass android -alias a -keyalg RSA -dname CN=check -validity 30 >/dev/null 2>&1
"$tools/apksigner" sign --ks "$work/k" --ks-pass pass:android --out "$out" "$work/aligned.apk"
