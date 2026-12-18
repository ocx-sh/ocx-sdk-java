"""Contract tests for the tag, validate and bump gates and the pin sites of scripts/version_gate.py (C-515, C-516)."""
import contextlib
import io
import re
import shutil
import subprocess
import tempfile
import unittest
from pathlib import Path

from scripts import version_gate

REPO = Path(__file__).resolve().parents[2]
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
        self.sites(root)
        git(root, "add", ".")
        git(root, "commit", "-q", "-m", "init")
        return root

    def sites(self, root, version="0.1.0"):
        """Copy the real pin sites into root with every pin set to `version`."""
        for path, pattern, _ in version_gate.PIN_SITES:
            (root / path).parent.mkdir(parents=True, exist_ok=True)
            text = (REPO / path).read_text(encoding="utf-8")
            (root / path).write_text(re.sub(pattern, lambda m: m[1] + version + m[3], text), encoding="utf-8")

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

    def test_bump_rewrites_every_pin_site(self):  # C-516
        root = self.repo()
        before = {path: (root / path).read_text(encoding="utf-8") for path, _, _ in version_gate.PIN_SITES}
        version_gate.bump(root, "9.9.9")
        for path, text in before.items():
            self.assertEqual((root / path).read_text(encoding="utf-8"), text.replace("0.1.0", "9.9.9"), path)
        self.assertEqual(version_gate.check_sites(root), [])
        self.assertEqual(len(git(root, "diff", "--name-only").split()), len(set(before)) + 1)

    def test_bump_replaces_the_anchored_pin_and_not_other_digits(self):  # C-516
        root = self.repo()
        path = root / "docs/start/library.mdx"
        path.write_text(path.read_text(encoding="utf-8") + "\nThe tested ocx is 0.1.0 and ocx-sdk-sources-0.1.0.jar.\n", encoding="utf-8")
        version_gate.bump(root, "9.9.9")
        text = path.read_text(encoding="utf-8")
        self.assertIn("The tested ocx is 0.1.0 and ocx-sdk-sources-0.1.0.jar.", text)
        self.assertEqual(text.count("ocx-sdk-9.9.9.jar"), 3)

    def test_bump_writes_nothing_when_a_site_lost_its_pin(self):  # C-516
        root = self.repo()
        (root / "ocx-gradle-plugin/src/functionalTest/snippets/groovy/apply.gradle").write_text("plugins { id 'sh.ocx' }\n")
        with self.assertRaises(ValueError) as caught:
            version_gate.bump(root, "9.9.9")
        self.assertIn("apply.gradle: found 0 version pins, expected 1", str(caught.exception))
        self.assertEqual((root / "gradle.properties").read_text(), PROPS)
        self.assertIn('version "0.1.0"', (root / "docs/start/plugin.mdx").read_text(encoding="utf-8"))

    def test_check_sites_passes_when_every_pin_equals_the_version(self):
        self.assertEqual(version_gate.check_sites(self.repo()), [])

    def test_check_sites_names_a_pin_edited_by_hand(self):  # C-516
        root = self.repo()
        path = root / "docs/start/library.mdx"
        path.write_text(path.read_text(encoding="utf-8").replace("java -cp ocx-sdk-0.1.0.jar", "java -cp ocx-sdk-0.1.1.jar"), encoding="utf-8")
        self.assertEqual(version_gate.check_sites(root),
                         ["docs/start/library.mdx: pin 0.1.1 differs from version=0.1.0 of gradle.properties"])

    def test_check_sites_names_a_site_that_lost_its_pin(self):  # C-516
        root = self.repo()
        (root / "ocx-gradle-plugin/src/functionalTest/snippets/kotlin/apply.kts").write_text('plugins { id("sh.ocx") }\n')
        self.assertEqual(version_gate.check_sites(root),
                         [f"{version_gate.PIN_SITES[0][0]}: found 0 version pins, expected 1; fix the file or PIN_SITES"])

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
