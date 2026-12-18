"""Tests of scripts/api_data.py that need no JDK: the diff, its message, the directory replace, and the committed data."""
import contextlib
import io
import json
import shutil
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import api_data  # noqa: E402

ROOT = Path(__file__).resolve().parents[2]
COMMITTED = ROOT / "site" / "api-data"


def write(base: Path, files: dict[str, str]) -> Path:
    for name, text in files.items():
        (base / name).parent.mkdir(parents=True, exist_ok=True)
        (base / name).write_text(text, encoding="utf-8")
    return base


def fresh_tree(base: Path) -> Path:
    return write(base, {"library/index.json": "{}\n", "library/a.A.json": "{\"id\": 1}\n", "plugin/index.json": "{}\n"})


class Freshness(unittest.TestCase):
    def setUp(self):
        self.tmp = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.fresh = fresh_tree(self.tmp / "fresh")
        self.committed = self.tmp / "committed"
        shutil.copytree(self.fresh, self.committed)

    def run_check(self) -> tuple[int, str]:
        errors = io.StringIO()
        with (
            mock.patch.object(api_data, "DATA", self.committed),
            mock.patch.object(api_data, "ROOT", self.tmp),
            mock.patch.object(api_data, "build", lambda out: shutil.copytree(self.fresh, out, dirs_exist_ok=True)),
            contextlib.redirect_stderr(errors),
        ):
            return api_data.check(), errors.getvalue()

    def test_a_fresh_tree_passes(self):
        self.assertEqual(self.run_check(), (0, ""))

    def test_a_one_character_edit_fails_and_names_the_file_and_the_fix(self):
        (self.committed / "library" / "a.A.json").write_text("{\"id\": 2}\n", encoding="utf-8")
        code, text = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("1 file(s) differ", text)
        self.assertIn("differs: committed/library/a.A.json", text)
        self.assertIn("ocx exec -- task api:generate", text)

    def test_a_deleted_file_fails(self):
        (self.committed / "library" / "a.A.json").unlink()
        code, text = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("missing: committed/library/a.A.json", text)

    def test_an_extra_file_fails(self):
        write(self.committed, {"library/old.Gone.json": "{}\n"})
        code, text = self.run_check()
        self.assertEqual(code, 1)
        self.assertIn("extra: committed/library/old.Gone.json", text)

    def test_the_message_lists_five_files_and_counts_the_rest(self):
        problems = [f"differs: library/t{i}.json" for i in range(8)]
        text = api_data.message(problems, "site/api-data")
        self.assertEqual(text.count("differs: site/api-data/library/"), 5)
        self.assertIn("and 3 more", text)
        self.assertNotIn("t5.json", text)

    def test_generate_replaces_the_directory_and_then_check_passes(self):
        write(self.committed, {"library/old.Gone.json": "{}\n", "library/a.A.json": "{\"id\": 2}\n"})
        with mock.patch.object(api_data, "DATA", self.committed), mock.patch.object(api_data, "ROOT", self.tmp), mock.patch.object(
            api_data, "build", lambda out: shutil.copytree(self.fresh, out, dirs_exist_ok=True)
        ):
            self.assertEqual(api_data.generate(), 0)
        self.assertEqual(self.run_check(), (0, ""))
        self.assertFalse((self.committed / "library" / "old.Gone.json").exists())

    def test_replace_dir_creates_the_target_and_drops_stale_files(self):
        target = self.tmp / "target"
        write(target, {"stale.json": "{}\n"})
        api_data.replace_dir(self.fresh, target)
        self.assertEqual(sorted(p.name for p in target.rglob("*.json")), ["a.A.json", "index.json", "index.json"])


class FixtureSources(unittest.TestCase):
    def test_every_failing_case_has_its_source_and_every_source_has_its_case(self):
        fail = ROOT / "tools" / "apidoc" / "fixture" / "fail"
        self.assertEqual(sorted(p.name for p in fail.iterdir()), sorted(api_data.FAILURES))
        for case in api_data.FAILURES:
            self.assertTrue((fail / case / "fx" / "Bad.java").is_file(), case)


class CommittedData(unittest.TestCase):
    """Facts about the committed data that the sources fix, read as JSON; `api:check` guards that the files are fresh."""

    def tokens(self, value):
        if isinstance(value, dict):
            if "t" in value:
                yield value
            for v in value.values():
                yield from self.tokens(v)
        elif isinstance(value, list):
            for v in value:
                yield from self.tokens(v)

    def plugin_problems(self, data: Path) -> list[str]:
        plugin = data / "plugin"
        problems = [f"internal type {p.name}" for p in plugin.glob("sh.ocx.gradle.internal.*")]
        refs = {t["r"] for p in plugin.glob("*.json") for t in self.tokens(json.loads(p.read_text(encoding="utf-8"))) if "r" in t}
        if "sh.ocx.sdk.EnvName" not in refs:
            problems.append("no token links sh.ocx.sdk.EnvName with r")
        index = json.loads((plugin / "index.json").read_text(encoding="utf-8"))
        if [p["name"] for p in index["packages"]] != ["sh.ocx.gradle"]:
            problems.append("the plugin documents more than sh.ocx.gradle")
        return problems

    def test_the_plugin_data_links_env_name_with_r_and_holds_no_internal_type(self):
        self.assertEqual(self.plugin_problems(COMMITTED), [])

    def test_the_plugin_check_is_red_on_data_without_the_ref_prefix_and_with_an_internal_type(self):
        with tempfile.TemporaryDirectory() as tmp:
            data = Path(tmp) / "api-data"
            shutil.copytree(COMMITTED, data)
            for p in (data / "plugin").glob("*.json"):
                p.write_text(p.read_text(encoding="utf-8").replace('"r": "sh.ocx.sdk.EnvName"', '"r": "x"'), encoding="utf-8")
            write(data / "plugin", {"sh.ocx.gradle.internal.Hidden.json": "{}\n"})
            self.assertEqual(self.plugin_problems(data), ["internal type sh.ocx.gradle.internal.Hidden.json", "no token links sh.ocx.sdk.EnvName with r"])

    def test_every_module_directory_has_an_index_that_lists_exactly_its_type_files(self):
        for module in api_data.MODULES:
            directory = COMMITTED / module
            index = json.loads((directory / "index.json").read_text(encoding="utf-8"))
            listed = sorted(t for p in index["packages"] for t in p["types"])
            on_disk = sorted(p.name[: -len(".json")] for p in directory.glob("*.json") if p.name != "index.json")
            self.assertEqual(listed, on_disk, module)
            self.assertEqual(index["module"], module)


if __name__ == "__main__":
    unittest.main()
