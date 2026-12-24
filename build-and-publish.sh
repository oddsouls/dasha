#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Android/Sdk}}/build-tools/35.0.0"
code="$(awk '/versionCode / {print $2}' app/build.gradle)"
[[ "$code" =~ ^[1-9][0-9]*$ ]]
name="Dasha-v$code.apk"
apk="app/build/outputs/apk/release/$name"
badging="$("$sdk/aapt" dump badging "$apk")"
[[ "$badging" == "package: name='com.oddsouls.dasha' versionCode='$code' "* && "$badging" != *application-debuggable* ]]
report="$("$sdk/apksigner" verify --print-certs "$apk")"
grep -Fxq "Signer #1 certificate SHA-256 digest: 158ebf79c46a674bd83f298c12e8d69952a12b1d1f94e7c6a74800e53edb4658" <<<"$report"
export APK_VPS_HOST=195.58.56.194 APK_VPS_PORT=22 APK_VPS_USER=root
export APK_VPS_SSH_KEY_FILE="$HOME/.ssh/id_ed25519" APK_VPS_DIR=/var/www/oddsouls/download
/home/osa/u/myapk/scripts/check-vps-access.sh
host="$APK_VPS_USER@$APK_VPS_HOST"
opts=(-i "$APK_VPS_SSH_KEY_FILE" -o IdentitiesOnly=yes -o BatchMode=yes -o StrictHostKeyChecking=yes -o HostKeyAlgorithms=ssh-ed25519)
dir="$APK_VPS_DIR/Dasha"
size="$(stat -c %s "$apk")"
hash="$(sha256sum "$apk" | cut -d' ' -f1)"
tmp=".$name.$(date +%s).$$"
remote() { ssh "${opts[@]}" "$host" "$@"; }
state="$(remote "set -e; mkdir -p '$dir'; cd '$dir'; test ! -L '$name'; if test -e '$name'; then sha256sum '$name'; else echo new; fi")"
if [[ "$state" == new ]]; then
    scp -q "${opts[@]}" "$apk" "$host:$dir/$tmp"
elif [[ "$state" != "$hash  $name" ]]; then
    echo "Version conflict: $name" >&2
    exit 1
fi
remote bash -s -- "$dir" "$name" "$tmp" "$size" "$hash" "$code" <<'REMOTE'
set -euo pipefail
cd "$1"
exec 9>.publish.lock
flock 9
trap 'rm -f -- "$3" "$3.alias"' EXIT
verify() {
    [[ -f "$1" && ! -L "$1" && "$(stat -c %s "$1")" == "$size" && "$(sha256sum "$1" | cut -d' ' -f1)" == "$hash" ]]
}
size=$4 hash=$5
for file in Dasha-v*.apk; do
    if [[ "$file" =~ ^Dasha-v([0-9]+)\.apk$ ]] && (( 10#${BASH_REMATCH[1]} > $6 )); then
        echo "Newer release exists" >&2
        exit 1
    fi
done
if [[ -f "$3" ]]; then
    verify "$3"
    chmod 644 "$3"
    mv -nT "$3" "$2"
fi
verify "$2"
ln "$2" "$3.alias"
if [[ ! Dasha.apk -ef "$2" || -L Dasha.apk ]]; then mv -Tf "$3.alias" Dasha.apk; fi
verify "$2"
verify Dasha.apk
stat -c '%n %s' "$2" Dasha.apk
sha256sum "$2" Dasha.apk
for file in Dasha-v*.apk; do
    if [[ "$file" =~ ^Dasha-v([0-9]+)\.apk$ ]] && (( 10#${BASH_REMATCH[1]} < $6 )); then
        rm -- "$file"
    fi
done
REMOTE
