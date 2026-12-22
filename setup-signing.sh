#!/usr/bin/env bash
# Run once on Andrey's trusted Ubuntu computer; repeat with the same local key only.
set -euo pipefail
umask 077
repo="oddsouls/dasha"
dir="${XDG_DATA_HOME:-$HOME/.local/share}/dasha-signing"
key="$dir/dasha-signing.p12"
passfile="$dir/password"
alias="dasha"
for cmd in gh keytool openssl base64; do command -v "$cmd" >/dev/null || { echo "Missing required command: $cmd" >&2; exit 1; }; done
gh auth status >/dev/null 2>&1 || { echo "Sign in to GitHub first: gh auth login" >&2; exit 1; }
secrets="$(gh secret list --repo "$repo" --json name --jq '.[].name')"
install -d -m 700 "$dir"
if [[ ! -f "$key" && ! -f "$passfile" ]]; then
  if grep -qx DASHA_DEBUG_KEYSTORE_B64 <<< "$secrets"; then
    echo "A signing secret already exists but the local key is missing. Restore your original backup instead of rotating the key." >&2
    exit 1
  fi
  openssl rand -hex 32 > "$passfile"
  export DASHA_LOCAL_PASS="$(cat "$passfile")"
  keytool -genkeypair -storetype PKCS12 -keystore "$key" -storepass:env DASHA_LOCAL_PASS -keypass:env DASHA_LOCAL_PASS -alias "$alias" -keyalg RSA -keysize 3072 -validity 10000 -dname "CN=Dasha Android Signing" >/dev/null
elif [[ ! -f "$key" || ! -f "$passfile" ]]; then
  echo "Incomplete signing backup. Restore both files; do not generate a replacement." >&2
  exit 1
fi
chmod 600 "$key" "$passfile"
export DASHA_LOCAL_PASS="$(cat "$passfile")"
fingerprint="$(keytool -exportcert -storetype PKCS12 -keystore "$key" -storepass:env DASHA_LOCAL_PASS -alias "$alias" | openssl dgst -sha256 -r | awk '{print $1}')"
[[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]] || { echo "Invalid certificate fingerprint." >&2; exit 1; }
base64 -w 0 "$key" | gh secret set DASHA_DEBUG_KEYSTORE_B64 --repo "$repo"
printf '%s' "$DASHA_LOCAL_PASS" | gh secret set DASHA_KEYSTORE_PASSWORD --repo "$repo"
printf '%s' "$alias" | gh secret set DASHA_KEY_ALIAS --repo "$repo"
printf '%s' "$DASHA_LOCAL_PASS" | gh secret set DASHA_KEY_PASSWORD --repo "$repo"
printf '%s' "$fingerprint" | gh secret set DASHA_SIGNER_SHA256 --repo "$repo"
unset DASHA_LOCAL_PASS
echo "Signing configured. Certificate SHA-256: $fingerprint"
echo "Keep a secure offline backup of BOTH files in $dir. Never commit or share the private key or password."
gh workflow run build-apk.yml --repo "$repo" --ref main
echo "Build requested. Install this signed APK once after removing the incompatible old app."
