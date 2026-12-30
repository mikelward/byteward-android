#!/usr/bin/env bash
#
# Deletes all but the newest debug prereleases, and their tags. ci.yml's
# `publish` job adds one for each code push to main.
#
# Only published `debug-<version code>` prereleases are candidates, never
# release.yml's `v<version code>` ones. Newest means published last, not the
# highest version code: the first debug build had an older, higher numbering.
#
# Reads GH_TOKEN, GITHUB_REPOSITORY and, optionally, KEEP (default 10).

set -euo pipefail

keep=${KEEP:-10}
case "$keep" in
  '' | *[!0-9]* | 0)
    echo "::error::KEEP must be a whole number above 0, not '$keep'." >&2
    exit 1
    ;;
esac

# Assigned on its own, so a list that can't be read stops here.
releases=$(gh api --paginate "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq '
  .[] | select(.prerelease and (.draft | not))
      | select(.tag_name | test("^debug-[0-9]+$"))
      | "\(.published_at) \(.tag_name)"')

old=$(sort -r <<< "$releases" | awk -v keep="$keep" 'NF && NR > keep { print $2 }')
if [ -z "$old" ]; then
  echo "No more than $keep debug prereleases; nothing to delete."
  exit 0
fi

failed=0
for tag in $old; do
  if gh release delete "$tag" --repo "$GITHUB_REPOSITORY" --cleanup-tag --yes; then
    echo "Deleted $tag"
  else
    # The next push tries again.
    echo "::error::Couldn't delete $tag." >&2
    failed=1
  fi
done
exit "$failed"
