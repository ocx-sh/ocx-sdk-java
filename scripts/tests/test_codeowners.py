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
    "RELEASING.md",
]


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


if __name__ == "__main__":
    unittest.main()
