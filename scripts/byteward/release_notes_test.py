#!/usr/bin/env python3
"""Runs release-notes.sh against throwaway repositories shaped like the fork."""

import os
import pathlib
import subprocess
import tempfile
import unittest

SCRIPT = pathlib.Path(__file__).with_name("release-notes.sh")
UPSTREAM = "• Include Bitwarden's latest changes"
ENV = {
    **os.environ,
    "GIT_CONFIG_GLOBAL": os.devnull,
    "GIT_CONFIG_SYSTEM": os.devnull,
    "GIT_AUTHOR_NAME": "Example",
    "GIT_AUTHOR_EMAIL": "example@example.com",
    "GIT_COMMITTER_NAME": "Example",
    "GIT_COMMITTER_EMAIL": "example@example.com",
}


class ReleaseNotesTest(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.repo = pathlib.Path(tmp.name)
        self.git("init", "-q", "-b", "main")
        self.commit("Upstream one", "up1")
        self.git("update-ref", "refs/remotes/upstream/main", "HEAD")

    def git(self, *args):
        return subprocess.run(
            ["git", *args], cwd=self.repo, env=ENV, check=True, text=True, capture_output=True
        ).stdout.strip()

    def commit(self, subject, path):
        target = self.repo / path
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(subject)
        self.git("add", "-A")
        self.git("commit", "-q", "-m", subject)

    def upload(self):
        self.git("tag", "play-" + self.git("rev-list", "--count", "HEAD"))

    def sync(self):
        """Rebases main onto two new upstream commits, as an upstream sync does."""
        self.git("checkout", "-q", "-b", "up", "refs/remotes/upstream/main")
        self.commit("Upstream two", "up2")
        self.commit("Upstream three", "up3")
        self.git("update-ref", "refs/remotes/upstream/main", "HEAD")
        self.git("checkout", "-q", "main")
        self.git("rebase", "-q", "up")

    def notes(self, **env):
        return subprocess.run(
            ["bash", str(SCRIPT)],
            cwd=self.repo, env={**ENV, **env}, check=True, text=True, capture_output=True,
        ).stdout.rstrip("\n")

    def test_first_release_lists_byteward_commits_only(self):
        self.commit("Add one", "a")
        self.commit("Add two", "b")
        self.assertEqual(self.notes(), "• Add one\n• Add two")

    def test_only_commits_since_the_last_upload(self):
        self.commit("Add one", "a")
        self.upload()
        self.commit("Add two", "b")
        self.assertEqual(self.notes(), "• Add two")

    def test_sync_adds_one_bullet_and_repeats_nothing(self):
        self.commit("Add one", "a")
        self.upload()
        self.sync()
        self.assertEqual(self.notes(), UPSTREAM)
        self.commit("Add two", "b")
        self.assertEqual(self.notes(), "• Add two\n" + UPSTREAM)

    def test_rerun_after_tagging_finds_the_same_notes(self):
        self.commit("Add one", "a")
        self.upload()
        self.commit("Add two", "b")
        self.upload()
        self.assertEqual(self.notes(), "• Add two")

    def test_a_release_google_play_never_got_stays_in_the_notes(self):
        self.commit("Add one", "a")
        self.git("tag", "v2")
        self.commit("ci: Change a workflow", "b")
        self.assertEqual(self.notes(), "• Add one")

    def test_nothing_to_release(self):
        self.commit("Add one", "a")
        self.upload()
        self.commit("ci: Change a workflow", "b")
        self.commit("Explain something", "docs/x.md")
        self.commit("Change a dotfile", ".github/x.yml")
        self.assertEqual(self.notes(), "")
        self.assertEqual(self.notes(FORCE="true"), "• Internal test build")

    def test_repeated_subject_appears_once(self):
        self.commit("Update dependencies", "a")
        self.commit("Update dependencies", "b")
        self.assertEqual(self.notes(), "• Update dependencies")

    def test_long_notes_fit_google_play(self):
        for i in range(12):
            self.commit(f"Add {i} " + "é" * 60, f"f{i}")
        notes = self.notes()
        self.assertLessEqual(len(notes), 500)
        self.assertTrue(notes.startswith("• Add 0 "))
        self.assertTrue(notes.endswith("\n…"))

    def test_one_huge_subject_fits_google_play(self):
        self.commit("A" * 700, "a")
        self.assertLessEqual(len(self.notes()), 500)
        self.commit("Add two", "b")
        self.assertLessEqual(len(self.notes()), 500)


if __name__ == "__main__":
    unittest.main()
