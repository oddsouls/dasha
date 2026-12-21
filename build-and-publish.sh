#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "$0")"
repo="$(git rev-parse --show-toplevel)"
cd "$repo"
if [[ "$(git branch --show-current)" != main ]]; then
  echo "Error: switch to the main branch before building." >&2
  exit 1
fi
origin="$(git remote get-url origin)"
case "$origin" in
  https://github.com/oddsouls/dasha|https://github.com/oddsouls/dasha.git|git@github.com:oddsouls/dasha.git|ssh://git@github.com/oddsouls/dasha.git) ;;
  *) echo "Error: unexpected repository: $origin" >&2; exit 1 ;;
esac
if [[ -n "$(git status --porcelain)" ]]; then
  echo "Error: working tree has changes. Commit or preserve them first." >&2
  exit 1
fi
git pull --ff-only origin main
bash build.sh
test -s assets/Dasha.apk
git add -- assets/Dasha.apk
if ! git diff --cached --quiet -- assets/Dasha.apk; then
  git commit --only -m "Build Dasha APK" -- assets/Dasha.apk
fi
git push origin main
printf '\nAPK published: https://github.com/oddsouls/dasha/blob/main/assets/Dasha.apk\n'
