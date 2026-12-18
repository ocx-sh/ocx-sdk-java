"""Tests of the synthetic Central repository builder (C-506): the layout, the metadata, the mutators and the signer."""
import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from xml.etree import ElementTree as ET

from scripts.tests import central_fixture as cf

VERSION = "1.2.3"
NS = {"m": cf.POM_NAMESPACE}


def pom_dependencies(path: Path) -> set[str]:
    root = ET.parse(path).getroot()
    return {
        f"{d.findtext('m:groupId', namespaces=NS)}:{d.findtext('m:artifactId', namespaces=NS)}:{d.findtext('m:version', namespaces=NS)}"
        for d in root.findall("m:dependencies/m:dependency", NS)
    }


class RepoTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = cf.build_repo(Path(self._tmp.name), VERSION)

    def test_three_coordinates_with_their_files(self) -> None:
        """C-506: jar coordinates hold five files, the marker only its POM."""
        for artifact in cf.JAR_COORDINATES:
            names = sorted(p.name for p in cf.coordinate_dir(self.root, artifact, VERSION).iterdir() if not p.suffix.lstrip(".") in cf.CHECKSUMS)
            prefix = f"{artifact}-{VERSION}"
            self.assertEqual(sorted(f"{prefix}{s}" for s in (".jar", ".module", ".pom", "-javadoc.jar", "-sources.jar")), names)
        marker = [p.name for p in cf.coordinate_dir(self.root, cf.MARKER, VERSION).iterdir() if not p.suffix.lstrip(".") in cf.CHECKSUMS]
        self.assertEqual([f"{cf.MARKER}-{VERSION}.pom"], marker)

    def test_every_file_has_four_correct_checksums(self) -> None:
        """C-506: md5, sha1, sha256 and sha512 for each deployed file, equal to the digest of its bytes."""
        files = cf.deployed_files(self.root)
        self.assertEqual(11, len(files))
        for path in files:
            for algorithm in cf.CHECKSUMS:
                stored = path.with_name(f"{path.name}.{algorithm}").read_text()
                self.assertEqual(hashlib.new(algorithm, path.read_bytes()).hexdigest(), stored, path.name)

    def test_unsigned_tree_has_no_signature(self) -> None:
        """C-506: without a signer there is no `.asc`."""
        self.assertEqual([], list(self.root.rglob("*.asc")))

    def test_pom_has_the_central_elements(self) -> None:
        """C-506: name, description, url, licenses, developers and scm, with the project url apart from the scm url."""
        for artifact in cf.COORDINATES:
            root = ET.parse(cf.file_path(self.root, artifact, VERSION, ".pom")).getroot()
            for element in ("name", "description", "url", "licenses/license/url", "developers/developer/id", "scm/connection", "scm/developerConnection", "scm/url"):
                self.assertIsNotNone(root.find("/".join(f"m:{part}" for part in element.split("/")), NS), f"{artifact}: {element}")
            self.assertEqual(cf.PROJECT_URL, root.findtext("m:url", namespaces=NS))

    def test_module_dependencies_match_the_pom(self) -> None:
        """C-506: apiElements and runtimeElements list the dependencies of the POM."""
        for artifact in cf.JAR_COORDINATES:
            module = json.loads(cf.file_path(self.root, artifact, VERSION, ".module").read_text())
            names = {v["name"] for v in module["variants"]}
            self.assertEqual({"apiElements", "runtimeElements"}, names)
            expected = pom_dependencies(cf.file_path(self.root, artifact, VERSION, ".pom"))
            for variant in module["variants"]:
                found = {f"{d['group']}:{d['module']}:{d['version']['requires']}" for d in variant["dependencies"]}
                self.assertEqual(expected, found, f"{artifact} {variant['name']}")
        self.assertEqual({f"sh.ocx:{cf.SDK}:{VERSION}"}, pom_dependencies(cf.file_path(self.root, cf.PLUGIN, VERSION, ".pom")))
        self.assertEqual({f"sh.ocx:{cf.PLUGIN}:{VERSION}"}, pom_dependencies(cf.file_path(self.root, cf.MARKER, VERSION, ".pom")))

    def test_drop_removes_the_named_file_only(self) -> None:
        """C-506 red: `drop` removes the named file; a no-op `drop` fails this test."""
        target = cf.file_path(self.root, cf.SDK, VERSION, "-sources.jar")
        before = {p for p in self.root.rglob("*") if p.is_file()}
        cf.drop(target)
        after = {p for p in self.root.rglob("*") if p.is_file()}
        self.assertFalse(target.exists())
        self.assertEqual({target}, before - after)

    def test_corrupt_changes_bytes_and_keeps_checksums(self) -> None:
        """C-506: the stored digest no longer equals the digest of the file."""
        target = cf.file_path(self.root, cf.SDK, VERSION, ".jar")
        stored = target.with_name(target.name + ".sha1").read_text()
        cf.corrupt(target)
        self.assertNotEqual(stored, hashlib.sha1(target.read_bytes()).hexdigest())
        self.assertEqual(stored, target.with_name(target.name + ".sha1").read_text())

    def test_strip_pom_element_removes_the_element_and_refreshes_checksums(self) -> None:
        """C-506: `url` removes the project url and keeps the scm url; checksums follow the new bytes."""
        pom = cf.file_path(self.root, cf.SDK, VERSION, ".pom")
        cf.strip_pom_element(pom, "url")
        root = ET.parse(pom).getroot()
        self.assertIsNone(root.find("m:url", NS))
        self.assertIsNotNone(root.find("m:scm/m:url", NS))
        self.assertEqual(hashlib.sha256(pom.read_bytes()).hexdigest(), pom.with_name(pom.name + ".sha256").read_text())
        cf.strip_pom_element(pom, "scm/url")
        self.assertIsNone(ET.parse(pom).getroot().find("m:scm/m:url", NS))
        with self.assertRaises(KeyError):
            cf.strip_pom_element(pom, "scm/url")

    def test_add_file_creates_an_unexpected_file(self) -> None:
        """C-506: `add_file` creates the file and its parents."""
        target = self.root / "sh" / "ocx" / cf.SDK / "maven-metadata.xml"
        self.assertEqual(target, cf.add_file(target))
        self.assertTrue(target.is_file())
        deep = self.root / "build" / "x" / "y.txt"
        cf.add_file(deep)
        self.assertTrue(deep.is_file())


@unittest.skipUnless(cf.gpg_available(), "gpg is not installed")
class SignedRepoTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.signer = cf.Signer("first")
        cls.other = cf.Signer("second")
        cls.addClassCleanup(cls.signer.close)
        cls.addClassCleanup(cls.other.close)

    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = cf.build_repo(Path(self._tmp.name), VERSION, self.signer)

    def test_every_deployed_file_has_a_signature_with_checksums(self) -> None:
        """C-506: an `.asc` for each file, and four checksums for each `.asc`."""
        for path in cf.deployed_files(self.root):
            signature = path.with_name(path.name + ".asc")
            self.assertTrue(signature.is_file(), path.name)
            for algorithm in cf.CHECKSUMS:
                stored = signature.with_name(f"{signature.name}.{algorithm}").read_text()
                self.assertEqual(hashlib.new(algorithm, signature.read_bytes()).hexdigest(), stored)

    def test_signatures_verify_with_the_signer_key_only(self) -> None:
        """C-506: the public key of the signer verifies a signature; the key of another signer does not."""
        pom = cf.file_path(self.root, cf.PLUGIN, VERSION, ".pom")
        signature = pom.with_name(pom.name + ".asc")
        self.assertTrue(cf.verifies(signature, pom, self.signer.public_key()))
        self.assertFalse(cf.verifies(signature, pom, self.other.public_key()))

    def test_swap_signature_signs_with_the_other_key(self) -> None:
        """C-506: after `swap_signature` the first key no longer verifies the file and the second key does."""
        pom = cf.file_path(self.root, cf.MARKER, VERSION, ".pom")
        cf.swap_signature(pom, self.other)
        signature = pom.with_name(pom.name + ".asc")
        self.assertFalse(cf.verifies(signature, pom, self.signer.public_key()))
        self.assertTrue(cf.verifies(signature, pom, self.other.public_key()))

    def test_drop_of_a_signature_leaves_the_file(self) -> None:
        """C-506: dropping one `.asc` is the defect of a missing signature."""
        pom = cf.file_path(self.root, cf.SDK, VERSION, ".pom")
        cf.drop(pom.with_name(pom.name + ".asc"))
        self.assertTrue(pom.is_file())
        self.assertFalse(pom.with_name(pom.name + ".asc").exists())


if __name__ == "__main__":
    unittest.main()
