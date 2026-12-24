#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}"
export ANDROID_HOME="$sdk"
if ! command -v gradle >/dev/null; then
  cache="${XDG_CACHE_HOME:-$HOME/.cache}/dasha-gradle"
  mkdir -p "$cache"
  if [[ ! -x "$cache/gradle-8.13/bin/gradle" ]]; then
    curl -fL https://services.gradle.org/distributions/gradle-8.13-bin.zip -o "$cache/gradle.zip"
    unzip -qo "$cache/gradle.zip" -d "$cache"
  fi
  export PATH="$cache/gradle-8.13/bin:$PATH"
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
mkdir -p build
exec 9>build/dasha-release.lock
flock -n 9 || { echo "Another release build is running" >&2; exit 1; }
previous=build/previous-release.apk
if [[ "${GITHUB_ACTIONS:-}" != true ]]; then
  export APK_VPS_HOST=195.58.56.194 APK_VPS_PORT=22 APK_VPS_USER=root
  export APK_VPS_SSH_KEY_FILE="$HOME/.ssh/id_ed25519" APK_VPS_DIR=/var/www/oddsouls/download
  /home/osa/u/myapk/scripts/check-vps-access.sh
  scp -q -i "$APK_VPS_SSH_KEY_FILE" -o IdentitiesOnly=yes -o BatchMode=yes -o StrictHostKeyChecking=yes \
    "$APK_VPS_USER@$APK_VPS_HOST:$APK_VPS_DIR/Dasha/Dasha.apk" "$previous"
fi
tools="$sdk/build-tools/35.0.0"
report="$("$tools/apksigner" verify --print-certs "$previous")"
grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<<"$report"
badging="$("$tools/aapt" dump badging "$previous")"
published="$(sed -n "s/^package: name='com.oddsouls.dasha' versionCode='\([0-9]*\)'.*/\1/p" <<<"$badging")"
last="$(awk '$1 == "versionCode" {print $2}' app/build.gradle)"
[[ "$last" =~ ^[1-9][0-9]*$ && "$published" =~ ^[1-9][0-9]*$ ]]
if (( published > last )); then last=$published; fi
for file in app/build/outputs/apk/release/Dasha-v*.apk; do
  if [[ "$file" =~ /Dasha-v([1-9][0-9]*)\.apk$ ]] && (( BASH_REMATCH[1] > last )); then
    last=${BASH_REMATCH[1]}
  fi
done
code=$((last + 1))
if [[ "${GITHUB_ACTIONS:-}" == true && "$code" != "$CHECKED_VERSION" ]]; then
  echo "Expected next version $code, received $CHECKED_VERSION" >&2
  exit 1
fi
out="app/build/outputs/apk/release/Dasha-v$code.apk"
[[ ! -e "$out" ]] || { echo "Release already built: $out" >&2; exit 1; }
# Reserve the number even if Gradle fails. Upload retries only run build-and-publish.sh.
sed -i -E "s/^([[:space:]]*versionCode[[:space:]]+)[0-9]+$/\1$code/" app/build.gradle
[[ "$(awk '$1 == "versionCode" {print $2}' app/build.gradle)" == "$code" ]]
echo "Reserved Dasha version $code"
gradle --no-daemon --project-cache-dir "$PWD/build/gradle-cache" :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
apk=app/build/outputs/apk/release/app-release.apk
badging="$("$tools/aapt" dump badging "$apk")"
[[ "$badging" == "package: name='com.oddsouls.dasha' versionCode='$code' versionName='$code' "* ]]
report="$("$sdk/build-tools/35.0.0/apksigner" verify --print-certs "$apk")"
grep -Fxq "Signer #1 certificate SHA-256 digest: $expected" <<<"$report"
cp "$apk" "$out"
echo "APK ready: $out"
