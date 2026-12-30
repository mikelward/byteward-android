#!/usr/bin/env python3
"""Drives delete-old-debug-releases.sh against a stubbed `gh`.

The script only runs on a push to main, and deletes for good, so what it picks
is checked here first. The stub runs the script's own --jq filter with jq, over
releases in the shape GitHub's API returns.

Standard library only. Run it directly:
python3 scripts/byteward/delete_old_debug_releases_test.py
"""

import json
import os
import subprocess
import tempfile
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "delete-old-debug-releases.sh"

GH_STUB = r"""#!/usr/bin/env bash
if [ "$1" = "api" ]; then
  [ -z "${STUB_LIST_FAILS:-}" ] || exit 1
  while [ "$1" != "--jq" ]; do shift; done
  exec jq -r "$2" "$STUB_RELEASES"
fi
printf '%s\n' "$*" >> "$STUB_LOG"
[ "$3" != "${STUB_DELETE_FAILS:-}" ]
"""


def release(tag, day, *, prerelease=True, draft=False):
    return {
        "tag_name": tag,
        "prerelease": prerelease,
        "draft": draft,
        "published_at": None if draft else f"2026-01-{day:02}T00:00:00Z",
    }


class DeleteOldDebugReleasesTest(unittest.TestCase):
    def run_script(self, releases, **env):
        """Returns the exit status and the tags it tried to delete, in order."""
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            gh = tmp / "gh"
            gh.write_text(GH_STUB, encoding="utf-8")
            gh.chmod(0o755)
            (tmp / "releases.json").write_text(json.dumps(releases), encoding="utf-8")
            log = tmp / "log"
            log.touch()
            result = subprocess.run(
                [str(SCRIPT)],
                env={
                    **os.environ,
                    "PATH": f"{tmp}{os.pathsep}{os.environ['PATH']}",
                    "GITHUB_REPOSITORY": "example/app",
                    "STUB_RELEASES": str(tmp / "releases.json"),
                    "STUB_LOG": str(log),
                    **env,
                },
                capture_output=True,
                text=True,
            )
            calls = log.read_text(encoding="utf-8").splitlines()
        for call in calls:
            self.assertRegex(
                call, r"^release delete \S+ --repo example/app --cleanup-tag --yes$"
            )
        return result.returncode, [call.split()[2] for call in calls]

    def test_deletes_all_but_the_ten_newest(self):
        releases = [release(f"debug-{100 + day}", day) for day in range(1, 13)]
        self.assertEqual(self.run_script(releases), (0, ["debug-102", "debug-101"]))

    def test_deletes_nothing_up_to_the_limit(self):
        releases = [release(f"debug-{100 + day}", day) for day in range(1, 11)]
        self.assertEqual(self.run_script(releases), (0, []))
        self.assertEqual(self.run_script([]), (0, []))

    def test_goes_by_date_not_version_code(self):
        releases = [release("debug-900", 1), release("debug-5", 2)]
        self.assertEqual(self.run_script(releases, KEEP="1"), (0, ["debug-900"]))

    def test_leaves_everything_but_published_debug_prereleases(self):
        releases = [
            release("debug-9", 20),
            release("v8", 1),
            release("debug-7", 1, prerelease=False),
            release("debug-6", 1, draft=True),
            release("debug-notes", 1),
            release("debug-4", 1),
        ]
        self.assertEqual(self.run_script(releases, KEEP="1"), (0, ["debug-4"]))

    def test_one_failure_does_not_stop_the_rest(self):
        releases = [release(f"debug-{day}", day) for day in range(1, 4)]
        self.assertEqual(
            self.run_script(releases, KEEP="1", STUB_DELETE_FAILS="debug-2"),
            (1, ["debug-2", "debug-1"]),
        )

    def test_deletes_nothing_when_the_list_cannot_be_read(self):
        releases = [release(f"debug-{day}", day) for day in range(1, 4)]
        status, deleted = self.run_script(releases, KEEP="1", STUB_LIST_FAILS="1")
        self.assertNotEqual(status, 0)
        self.assertEqual(deleted, [])

    def test_refuses_to_keep_none(self):
        releases = [release("debug-1", 1)]
        self.assertEqual(self.run_script(releases, KEEP="0"), (1, []))


if __name__ == "__main__":
    unittest.main()
