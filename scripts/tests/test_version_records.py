"""Contract tests for scripts/version_records.py (C-008), over a temp tree built from fixtures."""
import tempfile
import unittest
from pathlib import Path

from scripts import version_records

FIXTURES = Path(__file__).parent / "fixtures" / "records"
NAMES = ("gradle.properties", "ocx.toml", "README.md")
PROVISION = "ocx-sdk/src/main/java/sh/ocx/sdk/provision/Provision.java"
PROVISION_SOURCE = """package sh.ocx.sdk.provision;

public final class Provision {
    /** Returns the tested version. */
    public static String testedOcx() {
        return "0.7.0";
    }
}
"""
CONTRACT = "ocx-sdk/src/generated/java/sh/ocx/sdk/Contract.java"
CONTRACT_SOURCE = """package sh.ocx.sdk;

public final class Contract {
    static final String MINIMUM_OCX = "0.7.0";
}
"""


class Records(unittest.TestCase):
    def tree(self, **edits):
        """Copy the fixtures; each edit is (old, new) applied to that file's text."""
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = Path(tmp.name)
        for name in NAMES:
            text = (FIXTURES / name).read_text()
            old, new = edits.get(name.replace(".", "_"), ("", ""))
            (root / name).write_text(text.replace(old, new) if old else text)
        old, new = edits.get("provision", ("", ""))
        (root / PROVISION).parent.mkdir(parents=True)
        (root / PROVISION).write_text(PROVISION_SOURCE.replace(old, new) if old else PROVISION_SOURCE)
        old, new = edits.get("contract", ("", ""))
        (root / CONTRACT).parent.mkdir(parents=True)
        (root / CONTRACT).write_text(CONTRACT_SOURCE.replace(old, new) if old else CONTRACT_SOURCE)
        return root

    def test_all_agree(self):
        self.assertEqual(version_records.check(self.tree()), ([], []))

    def test_records_disagree_when_tested_ocx_differs(self):
        problems, _ = version_records.check(self.tree(gradle_properties=("tested-ocx=0.7.0", "tested-ocx=0.7.1")))
        self.assertEqual(len(problems), 3)
        self.assertTrue(any(p.startswith("ocx.toml ocx binding") for p in problems))
        self.assertTrue(any(p.startswith("README.md") for p in problems))
        self.assertTrue(any(p.startswith("Provision.testedOcx()") for p in problems))

    def test_a_provision_literal_that_differs_is_named(self):
        problems, _ = version_records.check(self.tree(provision=('"0.7.0"', '"0.7.1"')))
        self.assertEqual(problems, ["Provision.testedOcx(): 0.7.1 differs from gradle.properties ocx-sdk.tested-ocx 0.7.0"])

    def test_a_provision_method_that_is_gone_is_named(self):
        problems, _ = version_records.check(self.tree(provision=("testedOcx", "renamed")))
        self.assertEqual(problems, ["Provision.testedOcx(): no version found"])

    def test_a_missing_provision_file_is_named(self):
        root = self.tree()
        (root / PROVISION).unlink()
        problems, _ = version_records.check(root)
        self.assertEqual(problems, ["Provision.testedOcx(): no version found"])

    def test_a_contract_minimum_that_differs_is_named(self):
        problems, _ = version_records.check(self.tree(contract=('"0.7.0"', '"0.8.0"')))
        self.assertEqual(problems, ["Contract.MINIMUM_OCX: 0.8.0 differs from gradle.properties ocx-sdk.minimum-ocx 0.7.0"])

    def test_a_contract_without_the_literal_is_named(self):
        problems, _ = version_records.check(self.tree(contract=("MINIMUM_OCX", "RENAMED")))
        self.assertEqual(problems, ["Contract.MINIMUM_OCX: no version found"])

    def test_a_missing_contract_file_is_named(self):
        root = self.tree()
        (root / CONTRACT).unlink()
        problems, _ = version_records.check(root)
        self.assertEqual(problems, ["Contract.MINIMUM_OCX: no version found"])

    def test_empty_sdkgen_is_loud_and_green(self):
        root = self.tree()
        props = (root / "gradle.properties").read_text().splitlines()
        (root / "gradle.properties").write_text("\n".join(["ocx-sdk.sdkgen=", *props[1:]]) + "\n")
        problems, notes = version_records.check(root)
        self.assertEqual(problems, [])
        self.assertIn("sdkgen not pinned yet", notes[0])

    def test_missing_key_is_named(self):
        root = self.tree(gradle_properties=("ocx-sdk.minimum-ocx=0.7.0\n", ""))
        problems, _ = version_records.check(root)
        self.assertEqual(problems, ["gradle.properties: missing key ocx-sdk.minimum-ocx"])


if __name__ == "__main__":
    unittest.main()
