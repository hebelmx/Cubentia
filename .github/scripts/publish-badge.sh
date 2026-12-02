#!/usr/bin/env bash
# Publish the coverage badge JSON to the `badges` branch (the README badge reads it through shields.io).
# Run from a checkout with push credentials, on a push to main only (never on pull requests).
#
#   publish-badge.sh <coverage.json>
set -euo pipefail

json="$(realpath "${1:?usage: publish-badge.sh <coverage.json>}")"
git config user.name "github-actions[bot]"
git config user.email "41898282+github-actions[bot]@users.noreply.github.com"

work="$(mktemp -d)"
trap 'git worktree remove --force "$work" >/dev/null 2>&1 || true' EXIT
if git ls-remote --exit-code --heads origin badges >/dev/null 2>&1; then
  git fetch --depth=1 origin badges
  git worktree add --detach "$work" FETCH_HEAD
else
  git worktree add --detach "$work"
  (cd "$work" && git checkout -q --orphan badges && git rm -rfq . )
fi

cp "$json" "$work/coverage.json"
cd "$work"
git add coverage.json
if git diff --cached --quiet; then
  echo "publish-badge: the badge is unchanged"
  exit 0
fi
git commit -q -m "chore: update the coverage badge"
git push origin HEAD:badges || { git pull --rebase origin badges && git push origin HEAD:badges; }
