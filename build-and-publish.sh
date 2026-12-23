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
size="$(stat -c %s "$apk")"
hash="$(sha256sum "$apk" | cut -d' ' -f1)"
tmp=".$name.$(date +%s).$$"
check=/home/osa/u/myapk/scripts/check-vps-access.sh

hosts=(195.58.56.194 45.91.202.152)
roots=(/var/www/oddsouls/download /var/www/download)
keys=("$HOME/.ssh/id_ed25519" "$HOME/.ssh/id_ed25519_zcode")
labels=(VDSina Zomro)
ok=(0 0)
choose() {
    local i=$1
    export APK_VPS_HOST="${hosts[i]}" APK_VPS_PORT=22 APK_VPS_USER=root
    export APK_VPS_SSH_KEY_FILE="${keys[i]}" APK_VPS_DIR="${roots[i]}"
    host="$APK_VPS_USER@$APK_VPS_HOST"
    dir="$APK_VPS_DIR/Dasha"
    opts=(-i "$APK_VPS_SSH_KEY_FILE" -o IdentitiesOnly=yes -o BatchMode=yes -o StrictHostKeyChecking=yes -o HostKeyAlgorithms=ssh-ed25519)
}
remote() { ssh "${opts[@]}" "$host" "$@"; }

payload() (
    set -euo pipefail
    choose "$1"
    "$check" || exit 1
    state="$(remote "set -e; mkdir -p '$dir'; cd '$dir'; test ! -L '$name'; if test -e '$name'; then sha256sum '$name'; else echo new; fi")" || exit 1
    if [[ "$state" == new ]]; then
        scp -q "${opts[@]}" "$apk" "$host:$dir/$tmp" || exit 1
    elif [[ "$state" != "$hash  $name" ]]; then
        echo "Version conflict: $host/$name" >&2
        exit 1
    fi
    remote bash -s -- "$dir" "$name" "$tmp" "$size" "$hash" "$code" <<'REMOTE' || exit 1
set -euo pipefail
cd "$1"
exec 9>.publish.lock
flock 9
trap 'rm -f -- "$3"' EXIT
size=$4 hash=$5
verify() {
    [[ -f "$1" && ! -L "$1" && "$(stat -c %s "$1")" == "$size" && "$(sha256sum "$1" | cut -d' ' -f1)" == "$hash" ]]
}
for file in Dasha-v*.apk; do
    if [[ "$file" =~ ^Dasha-v([0-9]+)\.apk$ ]] && (( 10#${BASH_REMATCH[1]} > $6 )); then
        echo "Newer release exists" >&2; exit 1
    fi
done
if [[ -f "$3" ]]; then
    verify "$3"
    chmod 644 "$3"
    mv -nT "$3" "$2"
fi
verify "$2"
stat -c '%n %s' "$2"
sha256sum "$2"
REMOTE
)

alias_update() (
    set -euo pipefail
    choose "$1"
    remote bash -s -- "$dir" "$name" "$tmp" "$size" "$hash" "$code" <<'REMOTE' || exit 1
set -euo pipefail
cd "$1"
exec 9>.publish.lock
flock 9
trap 'rm -f -- "$3.alias"' EXIT
size=$4 hash=$5
verify() {
    [[ -f "$1" && ! -L "$1" && "$(stat -c %s "$1")" == "$size" && "$(sha256sum "$1" | cut -d' ' -f1)" == "$hash" ]]
}
for file in Dasha-v*.apk; do
    if [[ "$file" =~ ^Dasha-v([0-9]+)\.apk$ ]] && (( 10#${BASH_REMATCH[1]} > $6 )); then
        echo "Newer release exists" >&2; exit 1
    fi
done
verify "$2"
if [[ ! Dasha.apk -ef "$2" || -L Dasha.apk ]]; then
    ln "$2" "$3.alias"
    mv -Tf "$3.alias" Dasha.apk
fi
verify Dasha.apk
stat -c '%n %s' "$2" Dasha.apk
sha256sum "$2" Dasha.apk
REMOTE
)

for i in 0 1; do
    echo "Verifying versioned APK on ${labels[i]}"
    if payload "$i"; then ok[i]=1; else echo "${labels[i]}: payload failed" >&2; fi
done
if (( ok[0] != 1 || ok[1] != 1 )); then
    echo "Mirroring incomplete: VDSina=${ok[0]} Zomro=${ok[1]}; aliases unchanged. Retry this same APK." >&2
    exit 1
fi
aliases=(0 0)
for i in 0 1; do
    if alias_update "$i"; then aliases[i]=1; else echo "${labels[i]}: alias update failed" >&2; fi
done
if (( aliases[0] != 1 || aliases[1] != 1 )); then
    echo "Both versioned APKs verified, alias update incomplete; retry the same APK." >&2
    exit 1
fi
echo "Published and verified on both VPS: $name ($size bytes, SHA-256 $hash)"
