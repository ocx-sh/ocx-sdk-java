"""Contract tests for the pure helpers of scripts/additive_contract.py (C-169), over a fixture contract."""
import contextlib
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import additive_contract as ac  # noqa: E402

BASE = Path(__file__).resolve().parent / "fixtures" / "sdkgen" / "contract"


def load(directory: Path, name: str) -> dict:
    return json.loads((directory / name).read_text())


def clean_args(directory: Path) -> list:
    return ac._args(load(directory, "cli.json"), "clean")


class BuildContracts(unittest.TestCase):
    def build(self, builder):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        dest = Path(tmp.name) / "contract"
        builder(BASE, dest)
        return dest

    def test_additive_adds_one_optional_flag_and_one_optional_report_field(self):
        dest = self.build(ac.additive)
        base_ids = [a["id"] for a in clean_args(BASE)]
        added = [a for a in clean_args(dest) if a["id"] not in base_ids]
        self.assertEqual([(a["id"], a["required"]) for a in added], [("quiet", False)])
        clean = load(dest, "reports.json")["$defs"]["Clean"]
        self.assertEqual(sorted(clean["properties"]), ["items", "note"])
        self.assertEqual(clean["required"], ["items"])
        self.assertEqual(load(dest, "errors.json"), load(BASE, "errors.json"))

    def test_negative_adds_one_required_positional(self):
        dest = self.build(ac.negative)
        base_ids = [a["id"] for a in clean_args(BASE)]
        added = [a for a in clean_args(dest) if a["id"] not in base_ids]
        self.assertEqual([(a["id"], a["required"], a["position"]) for a in added], [("target", True, 1)])
        self.assertEqual(load(dest, "reports.json"), load(BASE, "reports.json"))

    def test_the_base_is_not_modified(self):
        before = (BASE / "cli.json").read_bytes()
        self.build(ac.additive)
        self.build(ac.negative)
        self.assertEqual((BASE / "cli.json").read_bytes(), before)

    def test_the_base_is_the_vendored_contract_directory(self):
        self.assertEqual(ac.BASE, ac.ROOT / "ocx-sdk" / "src" / "test" / "resources" / "contract")


class CommandLine(unittest.TestCase):
    def test_the_command_line_exits_1_until_p5_3(self):
        err = io.StringIO()
        with contextlib.redirect_stderr(err):
            self.assertEqual(ac.main(), 1)
        self.assertIn("not implemented: P5.3", err.getvalue())


if __name__ == "__main__":
    unittest.main()
