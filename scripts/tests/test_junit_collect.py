"""Contract tests for scripts/junit_collect.py (C-028), over fixture result trees."""
import shutil
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

from scripts import junit_collect

FIXTURE = Path(__file__).parent / "fixtures" / "junit"


class JunitCollect(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp)
        self.tree = self.tmp / "tree"
        shutil.copytree(FIXTURE, self.tree)
        # Stored as `_build` because the repository ignores `build/`.
        for d in self.tree.glob("*/_build"):
            d.rename(d.with_name("build"))
        self.out = self.tmp / "target" / "reports" / "junit"

    def test_one_file_per_module_and_task(self):
        self.assertEqual(junit_collect.main([str(self.tree), str(self.out)]), 0)
        names = sorted(p.name for p in self.out.glob("*.xml"))
        self.assertEqual(names, ["core-test.xml", "ocx-sdk-test.xml", "ocx-sdk-testJdk17.xml"])

    def test_keeps_every_case_and_failure(self):
        junit_collect.main([str(self.tree), str(self.out)])
        root = ET.parse(self.out / "ocx-sdk-test.xml").getroot()
        self.assertEqual(root.tag, "testsuites")
        self.assertEqual(len(root.findall("testsuite")), 2)
        self.assertEqual(len(root.findall(".//testcase")), 3)
        self.assertEqual(len(root.findall(".//failure")), 1)

    def test_nothing_found_exits_1(self):
        empty = self.tmp / "empty"
        empty.mkdir()
        self.assertEqual(junit_collect.main([str(empty), str(self.out)]), 1)
        self.assertEqual(list(self.out.glob("*.xml")), [])


if __name__ == "__main__":
    unittest.main()
