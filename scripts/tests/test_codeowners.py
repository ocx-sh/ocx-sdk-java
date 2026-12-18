"""Checks that .github/CODEOWNERS owns the release pipeline (C-524)."""
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
RELEASE_PATHS = [
    ".github/workflows/release.yml",
    "taskfiles/release.taskfile.yml",
    "scripts/central_upload.py",
    "scripts/release_build.py",
    "scripts/central_bundle.py",
    "scripts/version_gate.py",
    "scripts/repro_check.py",
    "gradle/libs.versions.toml",
    "RELEASING.md",
    # What runs in a step that holds the signing key or a credential: the CODEOWNERS file itself, every Gradle build
    # script, the properties, the task files and the Gradle driver, and the tool pins.
    ".github/CODEOWNERS",
    "build.gradle.kts",
    "settings.gradle.kts",
    "ocx-sdk/build.gradle.kts",
    "ocx-gradle-plugin/build.gradle.kts",
    "ocx-sdk-consumers/build.gradle.kts",
    "ocx-docs-examples/build.gradle.kts",
    "gradle.properties",
    "taskfile.yml",
    "scripts/gradle_run.py",
    "ocx.toml",
    "ocx.lock",
]
# Directories whose every file runs in such a step.
RELEASE_DIRS = ["build-logic/", "taskfiles/"]


def owners():
    out = {}
    for line in (ROOT / ".github" / "CODEOWNERS").read_text(encoding="utf-8").splitlines():
        parts = line.split()
        if parts and not parts[0].startswith("#"):
            out[parts[0].lstrip("/")] = parts[1:]
    return out


class Codeowners(unittest.TestCase):
    def test_release_paths_exist(self):
        for path in RELEASE_PATHS:
            self.assertTrue((ROOT / path).is_file(), path)

    def test_release_paths_have_an_owner(self):
        table = owners()
        for path in RELEASE_PATHS:
            self.assertTrue(table.get(path), f"{path} has no owner in CODEOWNERS")
            self.assertTrue(all(o.startswith("@") for o in table[path]), path)

    def test_release_directories_have_an_owner(self):
        table = owners()
        for path in RELEASE_DIRS:
            self.assertTrue((ROOT / path).is_dir(), path)
            self.assertTrue(table.get(path), f"{path} has no owner in CODEOWNERS")

    def test_every_gradle_build_script_has_an_owner(self):
        table = owners()
        scripts = sorted(p.relative_to(ROOT).as_posix() for p in ROOT.glob("*/build.gradle.kts"))
        scripts = [p for p in scripts if not p.startswith("build-logic/")]
        self.assertGreaterEqual(len(scripts), 4)
        for path in scripts:
            self.assertTrue(table.get(path), f"{path} has no owner in CODEOWNERS")


if __name__ == "__main__":
    unittest.main()
