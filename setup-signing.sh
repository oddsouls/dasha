#!/usr/bin/env bash
# Run once on Andrey's trusted Ubuntu computer; repeat with the same local key only.
set -euo pipefail
umask 077
repo="oddsouls/dasha"
dir="${XDG_DATA_HOME:-$HOME/.local/share}/dasha-signing"
key="$dir/dasha-signing.p12"
passfile="$dir/password"
alias="dasha"
report="$dir/ubuntu-last-run.txt"
remote_report="diagnostics/ubuntu-last-run.txt"
stage="preflight"
reason="none"
install -d -m 700 "$dir"
publish_report() {
  local rc=$?
  trap - EXIT
  set +e
  printf 'utc=%s\nstage=%s\nexit_code=%s\nresult=%s\nreason=%s\n' "$(date -u +%FT%TZ)" "$stage" "$rc" "$([[ "$rc" == 0 ]] && echo success || echo failed)" "$reason" > "$report"
  if command -v gh >/dev/null && gh auth status >/dev/null 2>&1; then
    local sha content
    sha="$(gh api "repos/$repo/contents/$remote_report?ref=main" --jq .sha 2>/dev/null)"
    content="$(base64 -w 0 "$report")"
    if [[ -n "$sha" ]]; then
      gh api --method PUT "repos/$repo/contents/$remote_report" -f message="Update Ubuntu signing diagnostic" -f branch=main -f content="$content" -f sha="$sha" >/dev/null 2>&1
    else
      gh api --method PUT "repos/$repo/contents/$remote_report" -f message="Create Ubuntu signing diagnostic" -f branch=main -f content="$content" >/dev/null 2>&1
    fi
    if [[ $? == 0 ]]; then
      echo "Diagnostic published: https://github.com/$repo/blob/main/$remote_report"
    else
      echo "Could not publish diagnostic. Local report: $report" >&2
    fi
  else
    echo "GitHub unavailable or not authenticated. Local report: $report" >&2
  fi
  exit "$rc"
}
trap publish_report EXIT
for cmd in gh keytool openssl base64; do command -v "$cmd" >/dev/null || { echo "Missing required command: $cmd" >&2; exit 1; }; done
stage="github_authentication"
gh auth status >/dev/null 2>&1 || { echo "Sign in to GitHub first: gh auth login" >&2; exit 1; }
stage="github_secret_access"
errfile="$(mktemp "$dir/gh-error.XXXXXXXX")"
if secrets="$(gh api --paginate "repos/$repo/actions/secrets?per_page=100" --jq '.secrets[].name' 2>"$errfile")"; then
  rm -f -- "$errfile"
else
  if grep -Eq 'HTTP 403|Resource not accessible|[Ff]orbidden' "$errfile"; then reason="github_secrets_permission_denied";
  elif grep -Eq 'HTTP 404|Not Found' "$errfile"; then reason="github_secrets_not_found_or_hidden";
  elif grep -Eq 'HTTP 401|Bad credentials' "$errfile"; then reason="github_authentication_invalid";
  elif grep -Eqi 'unknown flag|unknown command|unknown shorthand' "$errfile"; then reason="github_cli_incompatible";
  elif grep -Eqi 'scope|SSO' "$errfile"; then reason="github_scope_or_sso_required";
  else reason="github_secret_api_failed"; fi
  rm -f -- "$errfile"
  echo "Secret access failed: $reason" >&2
  exit 1
fi
install -d -m 700 "$dir"
stage="local_key_setup"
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
stage="certificate_fingerprint"
fingerprint="$(keytool -exportcert -storetype PKCS12 -keystore "$key" -storepass:env DASHA_LOCAL_PASS -alias "$alias" | openssl dgst -sha256 -r | awk '{print $1}')"
[[ "$fingerprint" =~ ^[0-9a-f]{64}$ ]] || { echo "Invalid certificate fingerprint." >&2; exit 1; }
stage="upload_signing_key"
base64 -w 0 "$key" | gh secret set DASHA_DEBUG_KEYSTORE_B64 --repo "$repo"
stage="upload_store_password"
printf '%s' "$DASHA_LOCAL_PASS" | gh secret set DASHA_KEYSTORE_PASSWORD --repo "$repo"
stage="upload_key_alias"
printf '%s' "$alias" | gh secret set DASHA_KEY_ALIAS --repo "$repo"
stage="upload_key_password"
printf '%s' "$DASHA_LOCAL_PASS" | gh secret set DASHA_KEY_PASSWORD --repo "$repo"
stage="upload_certificate_fingerprint"
printf '%s' "$fingerprint" | gh secret set DASHA_SIGNER_SHA256 --repo "$repo"
unset DASHA_LOCAL_PASS
echo "Signing configured. Certificate SHA-256: $fingerprint"
echo "Keep a secure offline backup of BOTH files in $dir. Never commit or share the private key or password."
stage="dispatch_build"
gh workflow run build-apk.yml --repo "$repo" --ref main
stage="build_dispatched"
echo "Build requested. Install this signed APK once after removing the incompatible old app."
