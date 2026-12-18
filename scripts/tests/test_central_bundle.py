"""Tests of `central_bundle.py`: the file-set rule (C-508) and the checksum rule (C-510) over the synthetic repository."""
import contextlib
import io
import tempfile
import unittest
from pathlib import Path

from scripts import central_bundle as cb
from scripts.tests import central_fixture as cf

VERSION = "1.2.3"
DEFAULT = cb.DEFAULT_EXPECTED


class TreeCase(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self._tmp.cleanup)
        self.root = cf.build_repo(Path(self._tmp.name), VERSION)

    def path(self, artifact: str, suffix: str) -> Path:
        return cf.file_path(self.root, artifact, VERSION, suffix)


class IterCoordinatesTest(TreeCase):
    def test_lists_three_coordinates(self) -> None:
        found = cb.iter_coordinates(self.root, VERSION)
        self.assertEqual(
            [(g, a) for g, a, _ in found],
            [("sh.ocx", "ocx-gradle-plugin"), ("sh.ocx", "ocx-sdk"), ("sh.ocx", "sh.ocx.gradle.plugin")],
        )
        self.assertTrue(all(d.name == VERSION for _, _, d in found))

    def test_metadata_in_artifact_directory_is_not_a_coordinate(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-sdk/maven-metadata.xml")
        self.assertEqual(len(cb.iter_coordinates(self.root, VERSION)), 3)


class FileSetTest(TreeCase):
    def findings(self, expected: list[str] | None = None) -> list[str]:
        return cb.check_file_set(self.root, VERSION, DEFAULT if expected is None else expected)

    def test_clean_tree(self) -> None:
        self.assertEqual(self.findings(), [])

    def test_missing_jar_files_are_named(self) -> None:
        for artifact, suffix in (("ocx-sdk", "-sources.jar"), ("ocx-gradle-plugin", "-javadoc.jar"), ("ocx-sdk", ".module")):
            with self.subTest(suffix=suffix):
                target = self.path(artifact, suffix)
                saved = target.read_bytes()
                cf.drop(target)
                found = self.findings()
                self.assertEqual(len(found), 1, found)
                self.assertIn(target.name, found[0])
                target.write_bytes(saved)

    def test_missing_pom_is_named_alone(self) -> None:
        cf.drop(self.path("ocx-sdk", ".pom"))
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("ocx-sdk-1.2.3.pom", found[0])

    def test_marker_is_not_asked_for_jars(self) -> None:
        self.assertEqual(sorted(p.name for p in self.path(cf.MARKER, ".pom").parent.iterdir() if p.suffix == ".jar"), [])
        self.assertEqual(self.findings(), [])

    def test_missing_expected_coordinate(self) -> None:
        found = self.findings([*DEFAULT, "sh.ocx:ocx-extra"])
        self.assertEqual(len(found), 1, found)
        self.assertIn("sh.ocx:ocx-extra", found[0])

    def test_expect_replaces_default(self) -> None:
        self.assertEqual(self.findings(["sh.ocx:ocx-sdk"]), [])

    def test_file_of_another_version(self) -> None:
        stray = cf.add_file(self.path("ocx-sdk", ".pom").parent / "ocx-sdk-9.9.9.jar")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn(stray.name, found[0])

    def test_other_version_directory(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-sdk/0.0.1/ocx-sdk-0.0.1.pom")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("0.0.1", found[0])

    def test_snapshot_directory(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-sdk/1.2.3-SNAPSHOT/ocx-sdk-1.2.3-SNAPSHOT.pom")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("SNAPSHOT version", found[0])

    def test_maven_metadata_anywhere(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-sdk/maven-metadata.xml")
        cf.add_file(self.path("ocx-sdk", ".pom").parent / "maven-metadata.xml.sha1")
        found = self.findings()
        self.assertEqual(len(found), 2, found)
        self.assertTrue(all("maven-metadata.xml" in line for line in found))


class ChecksumTest(TreeCase):
    def test_clean_tree(self) -> None:
        self.assertEqual(cb.check_checksums(self.root), [])

    def test_missing_checksum_files_are_named(self) -> None:
        for algorithm in ("md5", "sha1"):
            with self.subTest(algorithm=algorithm):
                target = self.path("ocx-sdk", f".jar.{algorithm}")
                saved = target.read_bytes()
                cf.drop(target)
                found = cb.check_checksums(self.root)
                self.assertEqual(len(found), 1, found)
                self.assertIn(target.name, found[0])
                target.write_bytes(saved)

    def test_missing_optional_checksum_is_fine(self) -> None:
        cf.drop(self.path("ocx-sdk", ".jar.sha256"))
        cf.drop(self.path("ocx-sdk", ".jar.sha512"))
        self.assertEqual(cb.check_checksums(self.root), [])

    def test_corrupt_file_names_file_and_algorithm(self) -> None:
        target = self.path("ocx-sdk", ".jar")
        cf.corrupt(target)
        found = cb.check_checksums(self.root)
        self.assertEqual(len(found), 4, found)
        for algorithm in cf.CHECKSUMS:
            self.assertTrue(any(target.name in line and algorithm in line for line in found), (algorithm, found))

    def test_wrong_stored_digest_of_one_algorithm(self) -> None:
        stored = self.path("ocx-sdk", ".pom.sha256")
        stored.write_text("0" * 64)
        found = cb.check_checksums(self.root)
        self.assertEqual(len(found), 1, found)
        self.assertIn("sha256", found[0])
        self.assertIn("ocx-sdk-1.2.3.pom", found[0])

    def test_signed_tree_checks_asc_checksums_when_present(self) -> None:
        asc = self.path("ocx-sdk", ".pom.asc")
        cf.add_file(asc, b"sig")
        self.assertEqual(cb.check_checksums(self.root), [])  # an .asc needs no checksum files
        cf.write_checksums(asc)
        asc.write_bytes(b"changed")
        self.assertEqual(len(cb.check_checksums(self.root)), 4)


class PomTest(TreeCase):
    def findings(self) -> list[str]:
        return cb.check_poms(self.root, VERSION)

    def strip(self, element: str, artifact: str = "ocx-sdk") -> list[str]:
        cf.strip_pom_element(self.path(artifact, ".pom"), element)
        return self.findings()

    def test_clean_tree(self) -> None:
        self.assertEqual(self.findings(), [])

    def test_each_stripped_element_names_scope_and_element(self) -> None:
        cases = {
            "name": "project: missing name",
            "description": "project: missing description",
            "url": "project: missing url",
            "licenses": "license: missing licenses",
            "developers": "developer: missing developers",
            "scm": "scm: missing scm",
            "scm/connection": "scm: missing connection",
            "scm/developerConnection": "scm: missing developerConnection",
            "scm/url": "scm: missing url",
        }
        for element, message in cases.items():
            with self.subTest(element=element):
                self.setUp()
                found = self.strip(element)
                self.assertEqual(len(found), 1, found)
                self.assertIn("ocx-sdk-1.2.3.pom", found[0])
                self.assertTrue(found[0].endswith(message), found)

    def test_scm_url_does_not_stand_in_for_project_url(self) -> None:
        found = self.strip("url")
        self.assertEqual(len(found), 1, found)
        self.assertTrue(found[0].endswith("project: missing url"), found)
        self.assertIsNotNone(cb.ET.parse(self.path("ocx-sdk", ".pom")).getroot().find(f"{cb.POM_NS}scm/{cb.POM_NS}url"))

    def test_project_url_does_not_stand_in_for_scm_url(self) -> None:
        found = self.strip("scm/url")
        self.assertEqual([f.rsplit(": ", 2)[-2:] for f in found], [["scm", "missing url"]])

    def test_license_without_url(self) -> None:
        found = self.strip("licenses/license/url")
        self.assertEqual(len(found), 1, found)
        self.assertTrue(found[0].endswith("license: missing url"), found)

    def test_developer_without_id_or_name(self) -> None:
        cf.strip_pom_element(self.path("ocx-sdk", ".pom"), "developers/developer/id")
        self.assertEqual(self.findings(), [])
        found = self.strip("developers/developer/name")
        self.assertEqual(len(found), 1, found)
        self.assertTrue(found[0].endswith("developer: missing id or name"), found)

    def test_blank_element_counts_as_missing(self) -> None:
        pom = self.path("ocx-sdk", ".pom")
        pom.write_text(pom.read_text().replace(cf.PROJECT_URL + "</url>", "  </url>", 1))
        self.assertTrue(any(f.endswith("project: missing url") for f in self.findings()))

    def test_coordinates_must_equal_the_path(self) -> None:
        for tag, value in (("groupId", "sh.other"), ("artifactId", "other"), ("version", "9.9.9")):
            with self.subTest(tag=tag):
                self.setUp()
                pom = self.path("ocx-sdk", ".pom")
                text = pom.read_text()
                head, tail = text.split(f"<{tag}>", 1)
                pom.write_text(f"{head}<{tag}>{value}</{tag}>" + tail.split("</", 1)[1].split(">", 1)[1])
                found = self.findings()
                self.assertTrue(any(f"{tag} {value} is not" in f for f in found), found)

    def test_unparsable_pom_is_named(self) -> None:
        self.path("ocx-sdk", ".pom").write_text("<project")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("ocx-sdk-1.2.3.pom", found[0])

    def edit(self, artifact: str, suffix: str, old: str, new: str) -> None:
        target = self.path(artifact, suffix)
        text = target.read_text()
        self.assertIn(old, text)
        target.write_text(text.replace(old, new))

    def test_pom_dependency_missing_from_module(self) -> None:
        self.edit("ocx-gradle-plugin", ".pom", "</dependencies>", "<dependency><groupId>x.y</groupId><artifactId>extra</artifactId><version>1</version></dependency></dependencies>")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("x.y:extra:1", found[0])
        self.assertIn("ocx-gradle-plugin-1.2.3.pom", found[0])

    def test_module_dependency_missing_from_pom(self) -> None:
        self.edit("ocx-gradle-plugin", ".module", '"module": "ocx-sdk"', '"module": "ocx-other"')
        found = self.findings()
        self.assertEqual(len(found), 2, found)
        self.assertTrue(any("sh.ocx:ocx-other:1.2.3" in f for f in found), found)
        self.assertTrue(any("sh.ocx:ocx-sdk:1.2.3" in f for f in found), found)

    def test_marker_with_second_dependency(self) -> None:
        self.edit(cf.MARKER, ".pom", "</dependencies>", "<dependency><groupId>x.y</groupId><artifactId>extra</artifactId><version>1</version></dependency></dependencies>")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn(cf.MARKER, found[0])

    def test_marker_not_depending_on_plugin(self) -> None:
        self.edit(cf.MARKER, ".pom", "<artifactId>ocx-gradle-plugin</artifactId>", "<artifactId>ocx-sdk</artifactId>")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("sh.ocx:ocx-gradle-plugin:1.2.3", found[0])

    def test_marker_without_dependencies(self) -> None:
        cf.strip_pom_element(self.path(cf.MARKER, ".pom"), "dependencies")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("sh.ocx:ocx-gradle-plugin:1.2.3", found[0])

    def test_plugin_without_sdk_dependency(self) -> None:
        cf.strip_pom_element(self.path("ocx-gradle-plugin", ".pom"), "dependencies")
        found = self.findings()
        self.assertTrue(any("sh.ocx:ocx-sdk:1.2.3" in f and "ocx-gradle-plugin-1.2.3.pom" in f for f in found), found)

    def test_missing_pom_is_left_to_the_file_set(self) -> None:
        cf.drop(self.path("ocx-sdk", ".pom"))
        self.assertEqual(self.findings(), [])


class CommandTest(TreeCase):
    def run_check(self) -> tuple[int, str]:
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            code = cb.main(["check", str(self.root), "--version", VERSION, "--allow-unsigned"])
        return code, out.getvalue()

    def test_clean_prints_nothing(self) -> None:
        self.assertEqual(self.run_check(), (0, ""))

    def test_pom_finding_reaches_the_command(self) -> None:
        cf.strip_pom_element(self.path("ocx-sdk", ".pom"), "url")
        code, text = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("project: missing url", text)

    def test_findings_sorted_and_exit_one(self) -> None:
        cf.drop(self.path("ocx-sdk", "-sources.jar"))
        cf.corrupt(self.path("ocx-sdk", ".module"))
        code, text = self.run_check()
        lines = text.splitlines()
        self.assertEqual(code, 1)
        self.assertGreaterEqual(len(lines), 2)
        self.assertEqual(lines, sorted(lines))


if __name__ == "__main__":
    unittest.main()
