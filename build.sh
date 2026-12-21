#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export ANDROID_HOME="$sdk"
if ! command -v gradle >/dev/null; then
  cache="${XDG_CACHE_HOME:-$HOME/.cache}/dasha-gradle"
  mkdir -p "$cache"
  if [[ ! -x "$cache/gradle-8.9/bin/gradle" ]]; then
    curl -fL https://services.gradle.org/distributions/gradle-8.9-bin.zip -o "$cache/gradle.zip"
    unzip -qo "$cache/gradle.zip" -d "$cache"
  fi
  export PATH="$cache/gradle-8.9/bin:$PATH"
fi
gradle --no-daemon :app:assembleDebug
mkdir -p assets
cp app/build/outputs/apk/debug/app-debug.apk assets/Dasha.apk
"$sdk/build-tools/35.0.0/apksigner" verify --verbose assets/Dasha.apk
echo "APK ready: $(pwd)/assets/Dasha.apk"
