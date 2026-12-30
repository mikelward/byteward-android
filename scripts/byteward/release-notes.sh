#!/usr/bin/env bash
#
# Writes the "What's new" text for a release build of HEAD to stdout: one
# bullet per user-visible Byteward commit since the last Play upload, oldest
# first, within Google Play's 500 characters. Prints nothing when there is
# nothing to release.
#
# Unlike the fleet's other apps, this is a fork whose main is rebased onto
# upstream, so "everything since the last tag" would list every upstream
# commit, and every Byteward commit again under its new hash. Upstream's
# commits become one bullet, and a commit whose change was already in the last
# upload is left out whatever its hash.
#
# Expects a full checkout with tags, and upstream's main at UPSTREAM_REF.
set -euo pipefail
export LC_ALL=C.UTF-8

UPSTREAM_REF=${UPSTREAM_REF:-refs/remotes/upstream/main}
MAX=500

# release.yml tags each build Google Play accepts as play-<version code>. The
# GitHub release's own tag won't do: if the upload after it failed, the next
# release has to include those changes. The last upload is the highest code
# below this build's own, so that a re-run doesn't find itself.
code=$(git rev-list --count HEAD)
last=$(git tag --list 'play-*' | sed -nE 's/^play-([0-9]+)$/\1/p' \
  | awk -v code="$code" '$1 + 0 < code + 0 && $1 + 0 > max { max = $1 + 0 } END { if (max) print max }')

if [ -n "$last" ]; then
  shas=$(git rev-list --reverse --no-merges --right-only --cherry-pick \
    "play-$last...HEAD" "^$UPSTREAM_REF")
  old_base=$(git merge-base "play-$last" "$UPSTREAM_REF")
else
  shas=$(git rev-list --reverse --no-merges HEAD "^$UPSTREAM_REF")
  old_base=
fi

subjects=()
add() {
  local s
  for s in ${subjects[@]+"${subjects[@]}"}; do
    [ "$s" != "$1" ] || return 0
  done
  subjects+=("$1")
}

while IFS= read -r sha; do
  [ -n "$sha" ] || continue
  subject=$(git log -1 --format=%s "$sha")
  case "$subject" in
    ci:* | docs:* | internal:* | refactor:* | test:* | tests:* | todo:*) continue ;;
  esac
  # Documentation and dotfiles alone never change the app.
  files=$(git diff-tree --no-commit-id --name-only -r "$sha")
  if grep -qvE '^\.|\.md$' <<< "$files"; then
    add "$subject"
  fi
done <<< "$shas"

if [ -n "$old_base" ] && [ "$old_base" != "$(git merge-base HEAD "$UPSTREAM_REF")" ]; then
  add "Include Bitwarden's latest changes"
fi

if [ "${#subjects[@]}" -eq 0 ]; then
  # Someone asked for this build, so it needs some text.
  [ "${FORCE:-}" != true ] || echo "• Internal test build"
  exit 0
fi

# Drops whole bullets from the end until the rest fits, leaving room for "…".
notes=
for s in "${subjects[@]}"; do
  next="${notes:+$notes$'\n'}• ${s:0:$((MAX - 4))}"
  if [ "${#next}" -gt $((MAX - 2)) ]; then
    notes+=$'\n…'
    break
  fi
  notes=$next
done
printf '%s\n' "$notes"
