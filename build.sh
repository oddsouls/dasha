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
if [[ -z "${DASHA_KEYSTORE:-}" ]]; then
  keydir="$HOME/.local/share/dasha-signing"
  export DASHA_KEYSTORE="$keydir/dasha-signing.p12" DASHA_KEY_ALIAS=dasha
  DASHA_KEYSTORE_PASSWORD="$(cat "$keydir/password")"
  export DASHA_KEYSTORE_PASSWORD DASHA_KEY_PASSWORD="$DASHA_KEYSTORE_PASSWORD"
fi
expected=158ebf79c46a674bd83f298c12e8d69952a12b1d1f94e7c6a74800e53edb4658
actual="$(keytool -exportcert -alias "$DASHA_KEY_ALIAS" -keystore "$DASHA_KEYSTORE" -storepass:env DASHA_KEYSTORE_PASSWORD | sha256sum | cut -d' ' -f1)"
[[ "$actual" == "$expected" ]] || { echo "Unexpected signing key" >&2; exit 1; }
code="$(awk '/versionCode / {print $2}' app/build.gradle)"
out="app/build/outputs/apk/release/Dasha-v$code.apk"
[[ ! -e "$out" ]] || { echo "Release already built: $out" >&2; exit 1; }
gradle --no-daemon --project-cache-dir "$PWD/build/gradle-cache" :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
apk=app/build/outputs/apk/release/app-release.apk
report="$("$sdk/build-tools/35.0.0/apksigner" verify --print-certs "$apk")"
grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<<"$report"
cp "$apk" "$out"
echo "APK ready: $out"
