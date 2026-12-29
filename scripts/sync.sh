#!/usr/bin/env bash
# Merge the original Freya KTV into this private copy.
# Clean merge: committed here, built, then pushed.
# Clash: nothing is guessed. The original's update goes onto the branch
# "sync-incoming" with a pull request, so GitHub's own conflict editor can be used.
set -euo pipefail
ORIGINAL="${ORIGINAL_URL:-https://github.com/UK-BreadEnjoyer/freya-ktv}"
OUT="${GITHUB_OUTPUT:-/dev/null}"
git config user.name "ktv-sync"
git config user.email "ktv-sync@users.noreply.github.com"
OURS=$(git rev-parse HEAD)
git fetch -q "$ORIGINAL" main
if git merge-base --is-ancestor FETCH_HEAD HEAD; then
  echo "Nothing new."
  if [ "${EVENT:-}" != "push" ]; then echo "build=no" >> "$OUT"; exit 0; fi
else
  git merge --no-commit --no-ff FETCH_HEAD || true
  # Keep our own workflow files; the job token may not change them.
  git rm -rqf --ignore-unmatch .github
  git checkout HEAD -- .github
  # web/index.html is only a copy of the app page; it is recopied before every build.
  if git ls-files -u | grep -q 'web/index.html'; then
    git checkout "$OURS" -- web/index.html
  fi
  if [ -n "$(git ls-files -u)" ]; then
    echo "The original changed the same lines as the downloader. Opening a pull request."
    git merge --abort
    git checkout -q -B sync-incoming FETCH_HEAD
    git checkout "$OURS" -- web/index.html
    # The job token may not push workflow changes, so the branch keeps our .github exactly.
    git rm -rqf --ignore-unmatch .github
    git checkout "$OURS" -- .github
    git commit -qm "Keep the downloader's web/index.html and .github (recopied or kept at build)" || true
    git push -f origin sync-incoming
    gh pr create --base main --head sync-incoming \
      --title "Merge the original's update" \
      --body "The original changed lines the downloader also changed. Tap Resolve conflicts, choose what to keep, then Merge. The app builds it automatically." \
      || echo "A pull request is already open, or this repository does not allow Actions to create one."
    echo "conflict=yes" >> "$OUT"; echo "build=no" >> "$OUT"
    exit 0
  fi
  git commit -qm "Merge original Freya KTV"
  echo "merged=yes" >> "$OUT"
fi
# A merge that silently dropped the downloader must never ship.
test -f android/app/src/main/java/com/cameron/ktvhost/VideoDownloader.java
grep -q 'youtubedl-android' android/app/build.gradle
grep -q 'downloadVideo' android/app/src/main/assets/index.html
test -f android/app/src/main/assets/ytdl-update.js
grep -q 'PrivateUpdater' android/app/src/main/java/com/cameron/ktvhost/MainActivity.java
# Recopy the page for the original's tests.
cp android/app/src/main/assets/index.html web/index.html
if ! git diff --quiet -- web/index.html; then git add web/index.html; git commit -qm "Copy page to web/"; fi
echo "build=yes" >> "$OUT"
