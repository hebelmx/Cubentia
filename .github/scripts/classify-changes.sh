#!/usr/bin/env bash
# Classify changed files into Cubentia's 3-tier CI pipeline.
# Safe by default: any unrecognized path, missing range, or empty diff falls back to Tier 3 (full build).
#
# Usage:
#   classify-changes.sh --stdin            (reads newline-separated repo-relative paths from stdin)
#   classify-changes.sh <base> <head>      (runs git diff --name-only <base> <head>)
# Output (stdout):
#   tier2=true|false
#   tier3=true|false
set -euo pipefail

tier2=false
tier3=false

classify_file() {
  local path="$1"
  [[ -z "$path" ]] && return

  # Contract / compliance doc verified by :app:checkPrivacyFacts (Tier 2).
  if [[ "$path" == "docs/privacy-facts.json" ]]; then
    tier2=true
    return
  fi

  # Tracked test input under docs/ (read by app/build.gradle.kts testDebugUnitTest -> Tier 3).
  if [[ "$path" == docs/evidence/quick-scan-2026-11-22/bursts/* ]]; then
    tier2=true
    tier3=true
    return
  fi

  # Pure documentation & agent-context allowlist (Tier 1 only).
  case "$path" in
    README.md | AGENTS.md | CLAUDE.md | .github/copilot-instructions.md)
      return
      ;;
    _bmad-output/* | .agents/* | .claude/* | .codex/*)
      return
      ;;
    docs/*.md | docs/*/*.md | docs/*/*/*.md | docs/*/*/*/*.md | docs/*.odg | docs/*/*.odg)
      return
      ;;
    docs/evidence/*)
      return
      ;;
  esac

  # Anything else (code, build-logic, workflows, scripts, Fixtures/, tools/, unknown files) -> Tier 3.
  tier2=true
  tier3=true
}

if [[ "${1:-}" == "--stdin" ]]; then
  seen=0
  while IFS= read -r file; do
    [[ -z "$file" ]] && continue
    seen=1
    classify_file "$file"
  done
  if [[ "$seen" -eq 0 ]]; then
    tier2=true
    tier3=true
  fi
else
  base="${1:-}"
  head="${2:-HEAD}"
  if [[ -z "$base" || "$base" =~ ^0+$ ]]; then
    tier2=true
    tier3=true
  elif ! files="$(git diff --name-only "$base" "$head" 2>/dev/null)"; then
    tier2=true
    tier3=true
  elif [[ -z "$files" ]]; then
    tier2=true
    tier3=true
  else
    while IFS= read -r file; do
      classify_file "$file"
    done <<<"$files"
  fi
fi

echo "tier2=$tier2"
echo "tier3=$tier3"
