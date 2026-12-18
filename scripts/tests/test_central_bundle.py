"""Tests of `central_bundle.py`: the file-set, checksum, POM, signature and pack rules over the synthetic repository."""
import contextlib
import hashlib
import io
import os
import shutil
import stat
import sys
import tempfile
import zipfile
import unittest
from pathlib import Path
from unittest import mock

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

    def link(self, where: Path, target: Path) -> Path:
        where.parent.mkdir(parents=True, exist_ok=True)
        try:
            where.symlink_to(target, target_is_directory=target.is_dir())
        except (OSError, NotImplementedError) as error:
            self.skipTest(f"cannot create a symbolic link here: {error}")
        return where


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

    def test_file_of_a_longer_version_is_another_version(self) -> None:
        directory = self.path("ocx-sdk", ".pom").parent
        for name in ("ocx-sdk-1.2.30.jar", "ocx-sdk-1.2.3xyz.jar"):
            with self.subTest(name=name):
                stray = cf.add_file(directory / name)
                found = self.findings()
                self.assertEqual(len(found), 1, found)
                self.assertIn(name, found[0])
                stray.unlink()

    def test_classifier_of_this_version_is_fine(self) -> None:
        cf.add_file(self.path("ocx-sdk", ".pom").parent / "ocx-sdk-1.2.3-tests.jar")
        self.assertEqual(self.findings(), [])

    def test_top_level_files_and_checksums_are_named(self) -> None:
        for name in ("README.txt", "README.txt.md5", "README.txt.sha1"):
            cf.add_file(self.root / name)
        found = self.findings()
        self.assertEqual(len(found), 3, found)
        self.assertTrue(all("outside sh/ocx/" in line for line in found), found)

    def test_file_directly_under_the_group_path_is_named(self) -> None:
        cf.add_file(self.root / "sh/ocx/README.txt")
        found = self.findings()
        self.assertEqual(len(found), 1, found)
        self.assertIn("sh/ocx/README.txt: not in a coordinate directory", found[0])

    def test_directory_outside_the_group_path_is_named(self) -> None:
        (self.root / "build/empty").mkdir(parents=True)
        (self.root / "sh/ocx/ocx-sdk/spare").mkdir()
        found = self.findings()
        self.assertEqual(sorted(found), sorted(["build: directory outside sh/ocx/", "build/empty: directory outside sh/ocx/"]))

    def test_symbolic_links_are_named(self) -> None:
        outside = cf.add_file(self.root.parent / "secret.txt")
        directory = self.path("ocx-sdk", ".pom").parent
        self.link(directory / "ocx-sdk-1.2.3-evil.txt", outside)
        self.link(self.root / "sh/ocx/ocx-sdk/linked", self.root.parent)
        found = self.findings()
        self.assertEqual(len(found), 2, found)
        self.assertTrue(all(line.endswith(": symbolic link") for line in found), found)
        self.assertTrue(any("ocx-sdk-1.2.3-evil.txt" in line for line in found), found)

    def test_linked_pom_is_missing_not_read(self) -> None:
        outside = cf.add_file(self.root.parent / "other.pom", self.path("ocx-sdk", ".pom").read_bytes())
        target = self.path("ocx-sdk", ".pom")
        cf.drop(target)
        self.link(target, outside)
        found = self.findings()
        self.assertTrue(any(line.endswith("ocx-sdk-1.2.3.pom: symbolic link") for line in found), found)
        self.assertTrue(any(line.endswith("ocx-sdk-1.2.3.pom: missing") for line in found), found)
        self.assertEqual(cb.check_poms(self.root, VERSION), [])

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


    def test_link_is_not_read_through(self) -> None:
        outside = cf.add_file(self.root.parent / "secret.txt", b"SECRET")
        self.link(self.path("ocx-sdk", "-evil.txt"), outside)
        self.assertEqual(cb.check_checksums(self.root), [])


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

    def test_malformed_module_is_a_finding_not_a_traceback(self) -> None:
        cases = {
            "variants null": '{"variants": null}',
            "variants of strings": '{"variants": ["a"]}',
            "dependencies null": '{"variants": [{"name": "apiElements", "dependencies": null}]}',
            "dependency of a string": '{"variants": [{"name": "apiElements", "dependencies": ["x"]}]}',
            "version of a string": '{"variants": [{"name": "apiElements", "dependencies": [{"version": "1"}]}]}',
            "top-level list": "[]",
        }
        for label, text in cases.items():
            with self.subTest(case=label):
                self.path("ocx-sdk", ".module").write_text(text)
                found = self.findings()
                self.assertEqual(len(found), 1, found)
                self.assertIn("module: does not parse", found[0])

    def test_garbage_bytes_in_module_or_pom_are_findings(self) -> None:
        self.path("ocx-sdk", ".module").write_bytes(b"\xff\xfe\x00")
        self.path("ocx-gradle-plugin", ".pom").write_bytes(b"\xff\xfe\x00")
        found = self.findings()
        self.assertEqual(len(found), 2, found)
        self.assertTrue(any("module: does not parse" in f for f in found), found)
        self.assertTrue(any("POM does not parse" in f for f in found), found)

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


def run_main(*argv: str) -> tuple[int, str, str]:
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = cb.main(list(argv))
    return code, out.getvalue(), err.getvalue()


class UnsignedSignatureTest(TreeCase):
    def test_unsigned_tree_passes_without_key(self) -> None:
        self.assertEqual(cb.check_signatures(self.root, None), [])

    @unittest.skipUnless(cf.gpg_available(), "gpg is not installed")
    def test_garbage_asc_fails_without_key(self) -> None:
        cf.add_file(self.path("ocx-sdk", ".pom.asc"), b"not a signature\n")
        found = cb.check_signatures(self.root, None)
        self.assertEqual(len(found), 1, found)
        self.assertIn("ocx-sdk-1.2.3.pom.asc", found[0])

    def test_signature_without_gpg_exits_two_with_one_line(self) -> None:
        cf.add_file(self.path("ocx-sdk", ".pom.asc"), b"not a signature\n")
        with mock.patch.object(cb.shutil, "which", return_value=None):
            code, out, err = run_main("check", str(self.root), "--version", VERSION, "--allow-unsigned")
        self.assertEqual((code, out), (2, ""))
        self.assertEqual(err.strip(), "gpg is not installed")

    def test_unreadable_key_file_exits_two_with_one_line(self) -> None:
        code, out, err = run_main("check", str(self.root), "--version", VERSION, "--public-key", str(self.root / "no-such-key.asc"))
        self.assertEqual((code, out), (2, ""))
        self.assertEqual(len(err.strip().splitlines()), 1, err)
        self.assertIn("no-such-key.asc", err)


class UsageTest(TreeCase):
    def usage(self, *argv: str) -> tuple[int, str, str]:
        try:
            return run_main(*argv)
        except SystemExit as exit_:
            return int(exit_.code), "", ""

    def test_missing_path_exits_two_with_one_line(self) -> None:
        code, out, err = self.usage("check", str(self.root / "nope"), "--version", VERSION, "--allow-unsigned")
        self.assertEqual((code, out), (2, ""))
        self.assertEqual(len(err.strip().splitlines()), 1, err)
        self.assertIn("nope", err)

    def test_bad_versions_exit_two(self) -> None:
        for bad in ("", "1.0-SNAPSHOT", "a/b", "../x", " 1"):
            with self.subTest(version=bad):
                code, out, err = self.usage("check", str(self.root), "--version", bad, "--allow-unsigned")
                self.assertEqual((code, out), (2, ""))
                self.assertEqual(len(err.strip().splitlines()), 1, err)

    def test_pack_bad_version_exits_two(self) -> None:
        self.assertEqual(self.usage("pack", str(self.root), "--version", "1.0-SNAPSHOT")[0], 2)

    def test_neither_key_nor_allow_unsigned_exits_two(self) -> None:
        self.assertEqual(self.usage("check", str(self.root), "--version", VERSION)[0], 2)

    def test_both_key_and_allow_unsigned_exits_two(self) -> None:
        self.assertEqual(self.usage("check", str(self.root), "--version", VERSION, "--allow-unsigned", "--public-key", "k")[0], 2)

    def test_expect_replaces_the_default_list(self) -> None:
        for artifact in ("ocx-gradle-plugin", "sh.ocx.gradle.plugin"):
            shutil.rmtree(self.root / "sh/ocx" / artifact)
        base = ("check", str(self.root), "--version", VERSION, "--allow-unsigned")
        self.assertEqual(run_main(*base, "--expect", "sh.ocx:ocx-sdk")[:2], (0, ""))
        code, out, _ = run_main(*base)
        self.assertEqual(code, 1)
        self.assertIn("ocx-gradle-plugin", out)

    def test_findings_print_one_line_each_on_stdout(self) -> None:
        cf.drop(self.path("ocx-sdk", "-sources.jar"))
        code, out, err = run_main("check", str(self.root), "--version", VERSION, "--allow-unsigned")
        self.assertEqual((code, err), (1, ""))
        self.assertTrue(out.strip())
        self.assertTrue(all("ocx-sdk" in line for line in out.splitlines()), out)


@unittest.skipUnless(cf.gpg_available(), "gpg is not installed")
class SignatureTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls._tmp = tempfile.TemporaryDirectory()
        cls.addClassCleanup(cls._tmp.cleanup)
        cls.signer = cf.Signer("first")
        cls.addClassCleanup(cls.signer.close)
        cls.other = cf.Signer("second")
        cls.addClassCleanup(cls.other.close)
        cls.template = cf.build_repo(Path(cls._tmp.name) / "template", VERSION, cls.signer)
        cls.key = Path(cls._tmp.name) / "public.asc"
        cls.key.write_text(cls.signer.public_key())

    def setUp(self) -> None:
        self._work = tempfile.TemporaryDirectory()
        self.addCleanup(self._work.cleanup)
        self.root = Path(self._work.name) / "repo"
        shutil.copytree(self.template, self.root)

    def path(self, artifact: str, suffix: str) -> Path:
        return cf.file_path(self.root, artifact, VERSION, suffix)

    def test_signed_tree_passes_the_command(self) -> None:
        self.assertEqual(cb.check_signatures(self.root, self.key), [])
        self.assertEqual(run_main("check", str(self.root), "--version", VERSION, "--public-key", str(self.key)), (0, "", ""))

    def test_dropped_asc_names_the_file(self) -> None:
        cf.drop(self.path("ocx-sdk", ".jar.asc"))
        found = cb.check_signatures(self.root, self.key)
        self.assertEqual(len(found), 1, found)
        self.assertIn("ocx-sdk-1.2.3.jar", found[0])
        self.assertIn("no signature", found[0])

    def test_unsigned_tree_names_every_deployed_file(self) -> None:
        for asc in self.root.rglob("*.asc*"):
            asc.unlink()
        found = cb.check_signatures(self.root, self.key)
        self.assertGreaterEqual(len(cf.deployed_files(self.root)), 8)
        self.assertEqual(len(found), len(cf.deployed_files(self.root)), found)

    def test_signature_of_another_key_is_named(self) -> None:
        cf.swap_signature(self.path("ocx-sdk", ".pom"), self.other)
        found = cb.check_signatures(self.root, self.key)
        self.assertEqual(len(found), 1, found)
        self.assertIn("ocx-sdk-1.2.3.pom", found[0])
        self.assertIn("does not verify", found[0])

    def test_changed_file_does_not_verify(self) -> None:
        self.path("ocx-sdk", ".module").write_bytes(b"{}")
        found = cb.check_signatures(self.root, self.key)
        self.assertEqual(len(found), 1, found)
        self.assertIn("does not verify", found[0])

    def test_allow_unsigned_passes_unsigned_and_well_formed_signatures(self) -> None:
        cf.drop(self.path("ocx-sdk", ".jar.asc"))
        cf.swap_signature(self.path("ocx-sdk", ".pom"), self.other)
        self.assertEqual(cb.check_signatures(self.root, None), [])
        self.assertEqual(run_main("check", str(self.root), "--version", VERSION, "--allow-unsigned")[0], 0)

    def test_allow_unsigned_still_fails_a_bad_asc(self) -> None:
        self.path("ocx-sdk", ".jar.asc").write_text("garbage\n")
        found = cb.check_signatures(self.root, None)
        self.assertEqual(len(found), 1, found)
        self.assertIn("ocx-sdk-1.2.3.jar.asc", found[0])
        self.assertEqual(run_main("check", str(self.root), "--version", VERSION, "--allow-unsigned")[0], 1)

    def tracked_homes(self):
        """Patch `mkdtemp` of the module and return the list of directories it hands out."""
        made: list[Path] = []
        real = tempfile.mkdtemp

        def record(*args, **kwargs):
            made.append(Path(real(*args, **kwargs)))
            return str(made[-1])

        return made, mock.patch.object(cb.tempfile, "mkdtemp", side_effect=record)

    def assert_homes_gone(self, made: list[Path]) -> None:
        self.assertEqual(len(made), 1, made)
        self.assertFalse(made[0].exists(), made[0])

    def test_gnupghome_is_deleted_after_a_clean_check(self) -> None:
        made, patch = self.tracked_homes()
        with patch:
            self.assertEqual(cb.check_signatures(self.root, self.key), [])
        self.assert_homes_gone(made)

    def test_gnupghome_is_deleted_after_a_failing_check(self) -> None:
        cf.swap_signature(self.path("ocx-sdk", ".pom"), self.other)
        made, patch = self.tracked_homes()
        with patch:
            self.assertEqual(len(cb.check_signatures(self.root, self.key)), 1)
        self.assert_homes_gone(made)

    def test_gnupghome_is_deleted_after_a_bad_key(self) -> None:
        bad = self.root.parent / "bad-key.asc"
        bad.write_text("not a key\n")
        made, patch = self.tracked_homes()
        with patch, self.assertRaises(cb.KeyFileError):
            cb.check_signatures(self.root, bad)
        self.assert_homes_gone(made)

    def test_gnupghome_is_deleted_when_gpgconf_is_missing_or_fails(self) -> None:
        real = cb.subprocess.run

        def missing(args, *a, **kw):
            if args[0] == "gpgconf":
                raise FileNotFoundError("gpgconf")
            return real(args, *a, **kw)

        def failing(args, *a, **kw):
            if args[0] == "gpgconf":
                return cb.subprocess.CompletedProcess(args, 1, b"", b"boom")
            return real(args, *a, **kw)

        for label, fake in (("missing", missing), ("failing", failing)):
            with self.subTest(gpgconf=label):
                made, patch = self.tracked_homes()
                with patch, mock.patch.object(cb.subprocess, "run", side_effect=fake):
                    self.assertEqual(cb.check_signatures(self.root, self.key), [])
                self.assert_homes_gone(made)

    def test_key_file_without_a_key_exits_two(self) -> None:
        bad = self.root.parent / "bad-key.asc"
        bad.write_text("not a key\n")
        code, out, err = run_main("check", str(self.root), "--version", VERSION, "--public-key", str(bad))
        self.assertEqual((code, out), (2, ""))
        self.assertEqual(len(err.strip().splitlines()), 1, err)


def sha256(path: Path) -> str:
    return hashlib.sha256(path.read_bytes()).hexdigest()


class PackTest(TreeCase):
    def setUp(self) -> None:
        super().setUp()
        self._out = tempfile.TemporaryDirectory()
        self.addCleanup(self._out.cleanup)

    def pack(self, name: str = "bundle.zip") -> Path:
        return cb.pack(self.root, VERSION, Path(self._out.name) / "out" / name)

    def test_default_output_path(self) -> None:
        self.assertEqual(cb.default_out(VERSION), Path("build/central-bundle/ocx-sdk-1.2.3-central-bundle.zip"))

    def test_two_packs_are_byte_identical(self) -> None:
        first = self.pack("a.zip")
        for path in self.root.rglob("*"):
            os.utime(path, (1_000_000_000, 1_000_000_000))
        second = self.pack("b.zip")
        self.assertEqual(sha256(first), sha256(second))

    def test_entries_are_sorted_stamped_and_rooted(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-sdk/maven-metadata.xml")
        cf.add_file(self.root / "sh/ocx/ocx-sdk/maven-metadata.xml.sha1")
        with zipfile.ZipFile(self.pack()) as archive:
            infos = archive.infolist()
        names = [i.filename for i in infos]
        self.assertEqual(names, sorted(names))
        self.assertGreaterEqual(len(names), 20)
        self.assertTrue(all(n.startswith("sh/ocx/") for n in names), names)
        self.assertFalse([n for n in names if "maven-metadata" in n or n.startswith("build/")], names)
        for info in infos:
            self.assertEqual(info.date_time, (2010, 1, 1, 0, 0, 0), info.filename)
            self.assertEqual(info.external_attr >> 16, 0o644, info.filename)
            self.assertEqual(info.compress_type, zipfile.ZIP_DEFLATED, info.filename)
            self.assertEqual(info.create_system, 3, info.filename)

    def test_entries_hold_the_file_bytes(self) -> None:
        with zipfile.ZipFile(self.pack()) as archive:
            self.assertEqual(archive.read("sh/ocx/ocx-sdk/1.2.3/ocx-sdk-1.2.3.pom"), self.path("ocx-sdk", ".pom").read_bytes())

    def test_second_version_is_refused(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-sdk/0.0.1/ocx-sdk-0.0.1.pom")
        with self.assertRaisesRegex(ValueError, "0.0.1"):
            self.pack()

    def test_unexpected_coordinate_is_refused(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-extra/1.2.3/ocx-extra-1.2.3.pom")
        with self.assertRaisesRegex(ValueError, "ocx-extra"):
            self.pack()

    def test_file_outside_the_group_path_is_refused(self) -> None:
        cf.add_file(self.root / "build/staging/x.txt")
        with self.assertRaisesRegex(ValueError, "build/staging/x.txt"):
            self.pack()

    def test_missing_repository_is_refused(self) -> None:
        out = Path(self._out.name) / "o.zip"
        code, _, err = run_main("pack", str(self.root / "nope"), "--version", VERSION, "--out", str(out))
        self.assertEqual(code, 1)
        self.assertIn("no such repository", err)
        self.assertIn("nope", err)
        self.assertFalse(out.exists())

    def test_empty_repository_is_refused(self) -> None:
        empty = Path(self._out.name) / "empty"
        empty.mkdir()
        out = Path(self._out.name) / "o.zip"
        code, _, err = run_main("pack", str(empty), "--version", VERSION, "--out", str(out))
        self.assertEqual(code, 1)
        self.assertIn("empty repository", err)
        self.assertFalse(out.exists())

    def test_repository_without_an_expected_coordinate_is_refused(self) -> None:
        shutil.rmtree(self.root / "sh/ocx" / cf.MARKER)
        out = Path(self._out.name) / "o.zip"
        code, _, err = run_main("pack", str(self.root), "--version", VERSION, "--out", str(out))
        self.assertEqual(code, 1)
        self.assertIn(f"sh.ocx:{cf.MARKER}: expected coordinate", err)
        self.assertFalse(out.exists())

    def test_file_of_another_version_is_refused(self) -> None:
        directory = self.path("ocx-sdk", ".pom").parent
        for name in ("ocx-sdk-9.9.9.jar", "ocx-sdk-1.2.30.jar", "other-1.2.3.jar"):
            with self.subTest(name=name):
                stray = cf.add_file(directory / name)
                with self.assertRaisesRegex(ValueError, name):
                    self.pack()
                stray.unlink()
        cf.add_file(directory / "ocx-sdk-1.2.3-tests.jar")
        self.pack()

    def test_symbolic_link_is_refused_and_never_read(self) -> None:
        outside = cf.add_file(self.root.parent / "secret.txt", b"SECRET")
        self.link(self.path("ocx-sdk", "-evil.txt"), outside)
        out = Path(self._out.name) / "o.zip"
        code, _, err = run_main("pack", str(self.root), "--version", VERSION, "--out", str(out))
        self.assertEqual(code, 1)
        self.assertIn("ocx-sdk-1.2.3-evil.txt: symbolic link", err)
        self.assertFalse(out.exists())

    def test_refused_pack_writes_nothing(self) -> None:
        cf.add_file(self.root / "sh/ocx/ocx-sdk/0.0.1/ocx-sdk-0.0.1.pom")
        out = Path(self._out.name) / "out" / "bundle.zip"
        code, _, err = run_main("pack", str(self.root), "--version", VERSION, "--out", str(out))
        self.assertEqual(code, 1)
        self.assertIn("0.0.1", err)
        self.assertFalse(out.exists())

    def test_check_gives_the_same_findings_over_zip_and_directory(self) -> None:
        cf.corrupt(self.path("ocx-sdk", ".jar"))
        cf.drop(self.path("ocx-sdk", "-sources.jar"))
        archive = self.pack()
        args = ("--version", VERSION, "--allow-unsigned")
        by_dir = run_main("check", str(self.root), *args)
        by_zip = run_main("check", str(archive), *args)
        self.assertEqual(by_dir[0], 1)
        self.assertGreaterEqual(len(by_dir[1].splitlines()), 5)
        self.assertEqual(by_zip, by_dir)

    def zip_with(self, *members: tuple[str, bytes] | zipfile.ZipInfo) -> Path:
        """The packed bundle plus the extra members, as a new zip."""
        target = Path(self._out.name) / "extra.zip"
        shutil.copy(self.pack(), target)
        with zipfile.ZipFile(target, "a") as archive:
            for member in members:
                archive.writestr(*member)
        return target

    def check_zip(self, archive: Path) -> tuple[int, str, str]:
        return run_main("check", str(archive), "--version", VERSION, "--allow-unsigned")

    def test_unsafe_member_names_are_named_as_written(self) -> None:
        names = ["../../escape/x.txt", "/abs/x.txt", "sh/./ocx/x.txt", "sh//ocx/x.txt", "sh/ocx/../x.txt", "C:/x.txt"]
        if sys.platform != "win32":
            names.append("sh\\ocx\\x.txt")
        for name in names:
            with self.subTest(name=name):
                code, out, _ = self.check_zip(self.zip_with((name, b"x")))
                self.assertEqual(code, 1)
                self.assertIn(f"{name}: unsafe zip member name", out.splitlines())

    def test_zip_with_top_level_file_is_refused(self) -> None:
        code, out, _ = self.check_zip(self.zip_with(("README.txt", b"x")))
        self.assertEqual(code, 1)
        self.assertIn("README.txt: outside sh/ocx/", out.splitlines())

    def test_symbolic_link_member_is_refused(self) -> None:
        info = zipfile.ZipInfo("sh/ocx/ocx-sdk/1.2.3/ocx-sdk-1.2.3-evil.txt", date_time=(2010, 1, 1, 0, 0, 0))
        info.create_system = 3
        info.external_attr = (stat.S_IFLNK | 0o777) << 16
        code, out, _ = self.check_zip(self.zip_with((info, b"/etc/passwd")))
        self.assertEqual(code, 1)
        self.assertIn("sh/ocx/ocx-sdk/1.2.3/ocx-sdk-1.2.3-evil.txt: symbolic link", out.splitlines())

    def test_clean_zip_passes(self) -> None:
        self.assertEqual(run_main("check", str(self.pack()), "--version", VERSION, "--allow-unsigned"), (0, "", ""))


if __name__ == "__main__":
    unittest.main()
