#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
if [[ ! -d "$sdk/platforms" ]]; then echo "Android SDK not found at $sdk" >&2; exit 1; fi
if [[ -f "$sdk/platforms/android-35/android.jar" ]]; then api=35
elif [[ -f "$sdk/platforms/android-34/android.jar" ]]; then api=34
else echo 'Install Android SDK platform 34 or 35.' >&2; exit 1; fi
jarfile="$sdk/platforms/android-$api/android.jar"
tools="$(find "$sdk/build-tools" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)"
for exe in aapt2 d8 zipalign apksigner; do [[ -x "$tools/$exe" ]] || { echo "Missing $exe" >&2; exit 1; }; done
for exe in javac jar zip keytool; do command -v "$exe" >/dev/null || { echo "Missing $exe" >&2; exit 1; }; done
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
mkdir -p "$work/classes" "$work/dex" assets
"$tools/aapt2" compile --dir app/src/main/res -o "$work/resources.zip"
"$tools/aapt2" link -I "$jarfile" --manifest app/src/main/AndroidManifest.xml --min-sdk-version 23 --target-sdk-version "$api" --version-code 5 --version-name 0.1.4 -o "$work/base.apk" "$work/resources.zip"
javac -source 8 -target 8 -bootclasspath "$jarfile" -d "$work/classes" app/src/main/java/com/oddsouls/dasha/*.java
jar cf "$work/classes.jar" -C "$work/classes" .
"$tools/d8" --min-api 23 --lib "$jarfile" --lib "$JAVA_HOME" --output "$work/dex" "$work/classes.jar"
zip -j -q "$work/base.apk" "$work/dex/classes.dex"
"$tools/zipalign" -f -p 4 "$work/base.apk" "$work/aligned.apk"
key="${DASHA_KEYSTORE:-$HOME/.android/debug.keystore}"
if [[ ! -f "$key" ]]; then
  mkdir -p "$(dirname "$key")"
  keytool -genkeypair -keystore "$key" -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname 'CN=Android Debug,O=Android,C=US'
fi
"$tools/apksigner" sign --ks "$key" --ks-pass pass:android --key-pass pass:android --ks-key-alias androiddebugkey --out "$work/Dasha.apk" "$work/aligned.apk"
"$tools/apksigner" verify --verbose "$work/Dasha.apk"
cp "$work/Dasha.apk" assets/Dasha.apk
echo "APK ready: $(pwd)/assets/Dasha.apk"
