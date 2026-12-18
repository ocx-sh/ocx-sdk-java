"""Contract tests for the tag and validate gates of scripts/version_gate.py (C-515), over a throwaway git repository."""
import contextlib
import io
import subprocess
import tempfile
import unittest
from pathlib import Path

from scripts import version_gate

PROPS = "version=0.1.0\nocx-sdk.api-baseline=\nocx-gradle-plugin.api-baseline=\n"
CHANGELOG = "# Changelog\n\n## [0.1.0] - 2026-01-01\n\n- first\n"


def git(root, *args):
    env = {"GIT_CONFIG_GLOBAL": "/dev/null", "GIT_CONFIG_SYSTEM": "/dev/null", "PATH": "/usr/bin:/bin"}
    out = subprocess.run(["git", "-C", str(root), "-c", "user.name=t", "-c", "user.email=t@t", *args],
                         check=True, capture_output=True, text=True, env=env)
    return out.stdout.strip()


class Gate(unittest.TestCase):
    def repo(self, props=PROPS, changelog=CHANGELOG):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        git(root, "init", "-q")
        (root / "gradle.properties").write_text(props)
        (root / "CHANGELOG.md").write_text(changelog)
        git(root, "add", ".")
        git(root, "commit", "-q", "-m", "init")
        return root

    def tag(self, root, version, sha=None, dry_run=False):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            findings = version_gate.check_tag(root, version, sha, dry_run)
        return findings, out.getvalue()

    def validate(self, root, version, dry_run=False):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            findings = version_gate.check_validate(root, version, dry_run)
        return findings, out.getvalue()

    def test_tag_accepts_matching_version(self):
        self.assertEqual(self.tag(self.repo(), "0.1.0"), ([], ""))

    def test_tag_rejects_malformed_version(self):
        findings, _ = self.tag(self.repo(), "1.2")
        self.assertEqual(len(findings), 1)
        self.assertIn("1.2", findings[0])
        self.assertIn("X.Y.Z", findings[0])

    def test_tag_rejects_non_ascii_digits(self):
        version = "\u0661.\u0662.\u0663"
        findings, _ = self.tag(self.repo(props=PROPS.replace("0.1.0", version)), version)
        self.assertEqual(len(findings), 1)
        self.assertIn("X.Y.Z", findings[0])

    def test_tag_rejects_version_differing_from_properties(self):  # S-502
        findings, _ = self.tag(self.repo(), "0.2.0")
        self.assertEqual(len(findings), 1)
        self.assertIn("gradle.properties", findings[0])
        self.assertIn("0.2.0", findings[0])
        self.assertIn("0.1.0", findings[0])

    def test_tag_absent_fails_then_notice_on_dry_run(self):
        root = self.repo()
        sha = git(root, "rev-parse", "HEAD")
        findings, out = self.tag(root, "0.1.0", sha)
        self.assertEqual(len(findings), 1)
        self.assertIn("v0.1.0", findings[0])
        self.assertEqual(out, "")
        findings, out = self.tag(root, "0.1.0", sha, dry_run=True)
        self.assertEqual(findings, [])
        self.assertIn("v0.1.0", out)

    def test_tag_on_same_commit_passes(self):
        root = self.repo()
        git(root, "tag", "v0.1.0")
        self.assertEqual(self.tag(root, "0.1.0", git(root, "rev-parse", "HEAD")), ([], ""))

    def test_tag_on_other_commit_fails_in_both_modes(self):
        root = self.repo()
        git(root, "tag", "v0.1.0")
        old = git(root, "rev-parse", "HEAD")
        (root / "x").write_text("x")
        git(root, "add", ".")
        git(root, "commit", "-q", "-m", "second")
        new = git(root, "rev-parse", "HEAD")
        for dry in (False, True):
            findings, _ = self.tag(root, "0.1.0", new, dry_run=dry)
            self.assertEqual(len(findings), 1)
            self.assertIn(old, findings[0])
            self.assertIn(new, findings[0])

    def test_validate_clean_with_empty_baselines(self):
        self.assertEqual(self.validate(self.repo(), "0.1.0"), ([], ""))

    def test_validate_missing_changelog_heading(self):
        root = self.repo(changelog="# Changelog\n\n## Unreleased\n")
        findings, _ = self.validate(root, "0.1.0")
        self.assertEqual(len(findings), 1)
        self.assertIn("CHANGELOG.md", findings[0])
        self.assertIn("## [0.1.0]", findings[0])
        findings, out = self.validate(root, "0.1.0", dry_run=True)
        self.assertEqual(findings, [])
        self.assertIn("CHANGELOG.md", out)

    def test_validate_baseline_equal_or_above_fails_in_both_modes(self):  # S-519
        for baseline in ("0.1.0", "0.2.0"):
            root = self.repo(props=PROPS.replace("ocx-sdk.api-baseline=", f"ocx-sdk.api-baseline={baseline}"))
            for dry in (False, True):
                findings, _ = self.validate(root, "0.1.0", dry_run=dry)
                self.assertEqual(len(findings), 1)
                self.assertIn("ocx-sdk.api-baseline", findings[0])
                self.assertIn(baseline, findings[0])
        root = self.repo(props=PROPS.replace("ocx-gradle-plugin.api-baseline=", "ocx-gradle-plugin.api-baseline=0.1.0"))
        self.assertIn("ocx-gradle-plugin.api-baseline", self.validate(root, "0.1.0")[0][0])

    def test_validate_compares_numbers_not_strings(self):
        props = "version=0.10.0\nocx-sdk.api-baseline=0.9.0\nocx-gradle-plugin.api-baseline=\n"
        root = self.repo(props=props, changelog="## [0.10.0]\n")
        self.assertEqual(self.validate(root, "0.10.0"), ([], ""))
        props = "version=0.9.0\nocx-sdk.api-baseline=0.10.0\nocx-gradle-plugin.api-baseline=\n"
        root = self.repo(props=props, changelog="## [0.9.0]\n")
        self.assertEqual(len(self.validate(root, "0.9.0")[0]), 1)

    def test_validate_rejects_version_differing_from_properties(self):
        findings, _ = self.validate(self.repo(), "0.2.0")
        self.assertIn("gradle.properties", findings[0])

    def test_bump_rewrites_only_the_version_line(self):  # C-516
        props = "# head\r\nversion=0.1.0\r\nocx-sdk.api-baseline=0.0.9\nother.version=0.1.0\nno-newline=1"
        root = self.repo(props=props)
        version_gate.bump(root, "9.9.9")
        self.assertEqual((root / "gradle.properties").read_bytes(), props.replace("\nversion=0.1.0", "\nversion=9.9.9").encode())

    def test_bump_fails_without_a_version_line(self):
        root = self.repo(props="other.version=0.1.0\n")
        with self.assertRaises(ValueError) as caught:
            version_gate.bump(root, "9.9.9")
        self.assertIn("gradle.properties", str(caught.exception))
        self.assertEqual((root / "gradle.properties").read_text(), "other.version=0.1.0\n")

    def test_bump_rejects_malformed_version(self):
        root = self.repo()
        with self.assertRaises(ValueError):
            version_gate.bump(root, "9.9")
        self.assertEqual((root / "gradle.properties").read_text(), PROPS)


if __name__ == "__main__":
    unittest.main()
