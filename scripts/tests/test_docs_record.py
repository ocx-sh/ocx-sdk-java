"""Contract tests for scripts/docs_record.py (C-413, C-414, S-412): one red per clause of `check`."""
import contextlib
import io
import json
import shutil
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import docs_record  # noqa: E402

REPO = Path(__file__).resolve().parents[2]
USERS, HOSTS = ["someone"], ["buildhost"]
HEADER = {"version": 3, "term": {"cols": 110, "rows": 24}}
TASKFILE = """version: '3'
tasks:
  verify:
    cmds:
      - task: ci:docs
  ci:docs:
    cmds:
      - echo docs
  docs:build:
    cmds:
      - echo build
  docs:record:
    cmds:
      - echo recording
"""


def cast_text(header=None, events=("$ java -cp ocx-sdk.jar StartLibrary.java\r\n", "ocx 0.7.0\r\n")):
    lines = [json.dumps(HEADER if header is None else header)]
    lines += [json.dumps([0.1, "o", text]) for text in events]
    return "\n".join(lines) + "\n"


PAGE = """{/* doc_type: how-to */}
import Terminal from '@ocx-sh/theme/components/Terminal.astro';

# Run it

<Terminal src="/casts/demo.cast" title="Run the quickstart" collapsed />
"""


class Tree:
    """A fixture repository: one script, one cast, one page that embeds it, a taskfile and one example key."""

    def __init__(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.write("taskfile.yml", TASKFILE)
        self.write("scripts/recordings/demo.sh", "#!/usr/bin/env bash\n# cast-of: start-library-java\nset -e\n")
        self.write("site/public/casts/demo.cast", cast_text())
        self.write("docs/start/library.mdx", PAGE)
        self.write("ocx-docs-examples/src/docs/java/StartLibrary.java", "// doc: start-library-java\nclass StartLibrary {}\n")

    def write(self, rel, text):
        path = self.root / rel
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def check(self):
        return docs_record.check(self.root, users=USERS, hosts=HOSTS)

    def close(self):
        self.tmp.cleanup()


class CheckCase(unittest.TestCase):
    def setUp(self):
        self.t = Tree()
        self.addCleanup(self.t.close)

    def assertFinding(self, *words):
        findings = self.t.check()
        self.assertTrue(any(all(w in f for w in words) for f in findings), f"{words} not in {findings}")


class Clean(CheckCase):
    def test_a_sound_tree_has_no_finding(self):
        self.assertEqual(self.t.check(), [])

    def test_main_exits_0_clean_and_1_with_the_finding_printed(self):
        with mock.patch.object(docs_record, "identities", return_value=(USERS, HOSTS)), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(docs_record.main(["check", "--root", str(self.t.root)]), 0)
        self.t.write("site/public/casts/demo.cast", cast_text(events=["$ ls /home/someone\r\n"]))
        out = io.StringIO()
        with mock.patch.object(docs_record, "identities", return_value=(USERS, HOSTS)), contextlib.redirect_stdout(out):
            code = docs_record.main(["check", "--root", str(self.t.root)])
        self.assertEqual(code, 1)
        self.assertIn("site/public/casts/demo.cast", out.getvalue())


class Tasks(CheckCase):
    def test_ci_docs_calling_docs_record_names_the_task(self):
        self.t.write("taskfile.yml", TASKFILE.replace("      - echo docs\n", "      - task: docs:record\n"))
        self.assertFinding("docs:record", "ci:docs")

    def test_docs_record_alone_is_fine(self):
        self.assertEqual([f for f in self.t.check() if "docs:record" in f], [])

    def test_a_command_that_runs_asciinema_or_agg_in_a_gate_is_named(self):
        for tool in ("asciinema rec x.cast", "agg x.cast x.gif"):
            with self.subTest(tool=tool):
                self.t.write("taskfile.yml", TASKFILE.replace("echo build", tool))
                self.assertFinding("docs:build", tool.split()[0])

    def test_a_path_that_holds_the_word_is_no_finding(self):
        self.t.write("taskfile.yml", TASKFILE.replace("echo build", "echo docs/reference/agg.md"))
        self.assertEqual(self.t.check(), [])

    def test_no_gate_root_is_itself_a_finding(self):
        self.t.write("taskfile.yml", "version: '3'\ntasks:\n  other:\n    cmds:\n      - echo x\n")
        self.assertFinding("none of `verify`")


class Headers(CheckCase):
    def test_version_2_names_the_cast(self):
        self.t.write("site/public/casts/demo.cast", cast_text(header={"version": 2, "width": 110, "height": 24}))
        self.assertFinding("site/public/casts/demo.cast:1", "version 2")

    def test_a_header_that_is_no_json_is_named(self):
        self.t.write("site/public/casts/demo.cast", "not json\n")
        self.assertFinding("demo.cast:1", "no JSON header")

    def test_an_empty_cast_is_named(self):
        self.t.write("site/public/casts/demo.cast", cast_text(events=[]))
        self.assertFinding("demo.cast", "no event")


class Leaks(CheckCase):
    def test_a_home_path_names_the_cast_and_the_event(self):
        self.t.write("site/public/casts/demo.cast", cast_text(events=["ok\r\n", "$ cd /home/someone/work\r\n"]))
        self.assertFinding("demo.cast:3", "event 2", "/home/someone")

    def test_other_home_roots(self):
        for text in ("/Users/ann/x", "C:\\Users\\ann\\x", "/root/x"):
            with self.subTest(text=text):
                self.t.write("site/public/casts/demo.cast", cast_text(events=[text]))
                self.assertFinding("demo.cast:2", "home path")

    def test_the_host_name_and_the_user_name(self):
        self.t.write("site/public/casts/demo.cast", cast_text(events=["ran on buildhost\r\n"]))
        self.assertFinding("host name", "buildhost")
        self.t.write("site/public/casts/demo.cast", cast_text(events=["by Someone\r\n"]))
        self.assertFinding("user name", "someone")

    def test_a_word_that_merely_contains_the_name_is_clean(self):
        self.t.write("site/public/casts/demo.cast", cast_text(events=["someones-tool buildhost-2\r\n"]))
        self.assertEqual(self.t.check(), [])

    def test_the_header_is_scanned_too(self):
        self.t.write("site/public/casts/demo.cast", cast_text(header={**HEADER, "command": "bash /home/someone/x.sh"}))
        self.assertFinding("demo.cast:1", "header holds", "/home/someone")

    def test_a_line_that_is_no_event_is_named(self):
        self.t.write("site/public/casts/demo.cast", cast_text() + "{}\n")
        self.assertFinding("demo.cast:4", "no [time, code, data]")


class Scripts(CheckCase):
    def test_a_script_without_cast_of_is_named(self):
        self.t.write("scripts/recordings/demo.sh", "#!/usr/bin/env bash\nset -e\n")
        self.assertFinding("scripts/recordings/demo.sh:1", "cast-of")

    def test_the_header_line_is_the_one_after_the_shebang(self):
        self.t.write("scripts/recordings/demo.sh", "#!/usr/bin/env bash\nset -e\n# cast-of: start-library-java\n")
        self.assertFinding("scripts/recordings/demo.sh:1", "cast-of")

    def test_a_key_that_no_example_declares_is_named(self):
        self.t.write("scripts/recordings/demo.sh", "#!/usr/bin/env bash\n# cast-of: no-such-key\n")
        self.assertFinding("no-such-key")

    def test_a_cast_without_a_script_of_its_name(self):
        self.t.write("site/public/casts/other.cast", cast_text())
        self.assertFinding("other.cast", "no script")

    def test_pending_is_clean_while_nothing_was_recorded(self):
        (self.t.root / "site/public/casts/demo.cast").unlink()
        self.t.write("scripts/recordings/demo.sh", "#!/usr/bin/env bash\n# cast-pending: the plugin build needs a network\n")
        self.t.write("docs/start/library.mdx", "# Run it\n")
        self.assertEqual(self.t.check(), [])

    def test_pending_with_a_cast_a_gif_or_an_embed_is_named(self):
        self.t.write("scripts/recordings/demo.sh", "#!/usr/bin/env bash\n# cast-pending: not yet\n")
        self.assertFinding("cast-pending", "site/public/casts/demo.cast")
        self.assertFinding("cast-pending", "a page embed")
        self.t.write("docs/assets/demo.gif", "GIF89a")
        self.assertFinding("cast-pending", "docs/assets/demo.gif")

    def test_a_script_with_no_cast_yet_is_clean(self):
        (self.t.root / "site/public/casts/demo.cast").unlink()
        self.t.write("docs/start/library.mdx", "# Run it\n")
        self.assertEqual(self.t.check(), [])


class Pages(CheckCase):
    def page(self, tag):
        self.t.write("docs/start/library.mdx", PAGE.replace('<Terminal src="/casts/demo.cast" title="Run the quickstart" collapsed />', tag))

    def test_a_terminal_that_starts_open_is_named(self):
        self.page('<Terminal src="/casts/demo.cast" />')
        self.assertFinding("docs/start/library.mdx:6", "must start collapsed")
        self.page('<Terminal src="/casts/demo.cast" collapsed={false} />')
        self.assertFinding("must start collapsed")
        self.page('<Terminal src="/casts/demo.cast" collapsed={true} />')
        self.assertEqual(self.t.check(), [])

    def test_autoplay_is_named(self):
        self.page('<Terminal src="/casts/demo.cast" collapsed autoPlay />')
        self.assertFinding("docs/start/library.mdx:6", "autoPlay")

    def test_a_controls_override_is_named(self):
        self.page('<Terminal src="/casts/demo.cast" collapsed controls={false} />')
        self.assertFinding("controls")

    def test_a_src_without_a_leading_slash_is_named(self):
        self.page('<Terminal src="casts/demo.cast" collapsed />')
        self.assertFinding("src that starts with /")

    def test_a_computed_src_is_named(self):
        self.page("<Terminal src={cast} collapsed />")
        self.assertFinding("src that starts with /")

    def test_a_src_that_names_no_file_is_named(self):
        self.page('<Terminal src="/casts/missing.cast" collapsed />')
        self.assertFinding("/casts/missing.cast", "no file")

    def test_a_cast_no_page_embeds_is_named(self):
        self.t.write("docs/start/library.mdx", "# Run it\n")
        self.assertFinding("demo.cast", "no page embeds")

    def test_a_multi_line_tag_is_read(self):
        self.page('<Terminal\n  src="/casts/demo.cast"\n  collapsed\n  autoPlay\n/>')
        self.assertFinding("autoPlay")


class Gifs(CheckCase):
    def test_a_gif_needs_a_cast_of_its_name(self):
        self.t.write("docs/assets/other.gif", "GIF89a")
        self.assertFinding("docs/assets/other.gif", "no cast")

    def test_a_gif_with_its_cast_is_clean(self):
        self.t.write("docs/assets/demo.gif", "GIF89a")
        self.assertEqual(self.t.check(), [])


class RealScripts(unittest.TestCase):
    def test_the_recording_script_names_a_key_of_the_example_set(self):
        keys = docs_record.example_keys(REPO)
        names = sorted((REPO / "scripts/recordings").glob("*.sh"))
        self.assertEqual([n.stem for n in names], ["plugin-incremental"])
        for script in names:
            key, pending = docs_record.script_header(script)
            self.assertTrue(key and not pending, script)
            self.assertIn(key, keys)


class Identities(unittest.TestCase):
    def test_a_short_name_is_not_scanned(self):
        with mock.patch.object(docs_record.socket, "gethostname", return_value="ocx"), \
                mock.patch.object(docs_record.getpass, "getuser", return_value="ann"), \
                mock.patch.dict(docs_record.os.environ, {"USER": "", "LOGNAME": "", "USERNAME": ""}):
            self.assertEqual(docs_record.identities(), ([], []))


class Record(unittest.TestCase):
    def setUp(self):
        self.t = Tree()
        self.addCleanup(self.t.close)
        (self.t.root / "site/public/casts/demo.cast").unlink()
        self.scratches = []

    def run_record(self, exit_code=0, cast=None):
        calls = []

        def fake_run(cmd, **kwargs):
            calls.append((cmd, kwargs))
            if cast is not None:
                Path(cmd[-1]).write_text(cast, encoding="utf-8")
            return mock.Mock(returncode=exit_code)

        def fake_env(name, root, scratch, base):
            self.scratches.append(scratch)
            (scratch / "work").mkdir()
            return {"DOCS_WORK": str(scratch / "work"), "HOME": str(scratch / "home")}

        with mock.patch.object(docs_record, "recording_env", fake_env), \
                mock.patch.object(docs_record.subprocess, "run", fake_run), \
                mock.patch.object(docs_record, "identities", return_value=(USERS, HOSTS)), \
                contextlib.redirect_stdout(io.StringIO()), contextlib.redirect_stderr(io.StringIO()):
            code = docs_record.record("demo", self.t.root, base={})
        return code, calls

    def test_a_good_run_writes_the_cast_and_removes_the_scratch_directory(self):
        code, calls = self.run_record(cast=cast_text())
        self.assertEqual(code, 0)
        self.assertEqual(json.loads((self.t.root / "site/public/casts/demo.cast").read_text().splitlines()[0])["version"], 3)
        self.assertFalse(self.scratches[0].exists())
        cmd, kwargs = calls[0]
        self.assertEqual(cmd[:2], ["asciinema", "rec"])
        for flag, value in (("--window-size", "110x24"), ("--idle-time-limit", "2"), ("--command", 'bash "$DOCS_RECORDING"')):
            self.assertEqual(cmd[cmd.index(flag) + 1], value)
        self.assertIn("--return", cmd)
        self.assertEqual(kwargs["cwd"], str(self.scratches[0] / "work"))

    def test_a_failing_script_writes_no_cast_and_exits_non_zero(self):
        code, _ = self.run_record(exit_code=3, cast=cast_text())
        self.assertEqual(code, 3)
        self.assertFalse((self.t.root / "site/public/casts/demo.cast").exists())
        self.assertFalse(self.scratches[0].exists())

    def test_a_cast_that_leaks_is_not_written(self):
        code, _ = self.run_record(cast=cast_text(events=["/home/someone/x\r\n"]))
        self.assertEqual(code, 1)
        self.assertFalse((self.t.root / "site/public/casts/demo.cast").exists())

    def test_a_pending_script_is_not_recorded(self):
        self.t.write("scripts/recordings/demo.sh", "#!/usr/bin/env bash\n# cast-pending: not yet\n")
        code, calls = self.run_record(cast=cast_text())
        self.assertEqual((code, calls), (2, []))

    def test_an_unknown_name_is_a_usage_error(self):
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(docs_record.record("../etc", self.t.root, base={}), 2)


class Environment(unittest.TestCase):
    def build(self, name, base=None):
        t = Tree()
        self.addCleanup(t.close)
        scratch = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, scratch, True)
        with mock.patch.object(docs_record, "jdk_home", return_value="/jdk17"), \
                mock.patch.object(docs_record, "ocx_binary", return_value="/bin/ocx"):
            return t, scratch, docs_record.recording_env(name, t.root, scratch, base or {"PATH": "/usr/bin", "HOME": "/home/real", "PWD": "/x"})

    def test_home_prompt_term_and_java_are_fixed(self):
        _, scratch, env = self.build("demo")
        self.assertEqual(Path(env["HOME"]), scratch / "home")
        self.assertEqual((env["PS1"], env["TERM"], env["JAVA_HOME"]), ("$ ", "xterm-256color", "/jdk17"))
        self.assertTrue(env["PATH"].startswith(str(Path("/jdk17") / "bin")))
        self.assertTrue(env["PATH"].endswith("/usr/bin"))
        self.assertNotIn("PWD", env)
        self.assertNotIn("DOCS_SDK_JAR", env)
        self.assertNotIn("/home/real", [v for k, v in env.items() if k not in ("DOCS_GRADLE_USER_HOME",)])

    def test_an_ambient_pin_never_picks_the_binary(self):
        done = mock.Mock(returncode=0, stdout="/bindings/ocx\n", stderr="")
        with mock.patch.object(docs_record.subprocess, "run", return_value=done):
            self.assertEqual(docs_record.ocx_binary(Path("."), {"OCX_BINARY_PIN": "/default/ocx"}), "/bindings/ocx")
            self.assertEqual(docs_record.ocx_binary(Path("."), {"DOCS_OCX_BINARY": "/chosen/ocx"}), "/chosen/ocx")

    def test_the_plugin_recording_gets_the_pinned_gradle_and_the_warm_store(self):
        t = Tree()
        self.addCleanup(t.close)
        t.write("ocx-gradle-plugin/gradle-matrix.json", json.dumps({"current": "9.9.4"}))
        zip_path = t.root / "build/gradle-dists/gradle-9.9.4-bin.zip"
        zip_path.parent.mkdir(parents=True)
        with zipfile.ZipFile(zip_path, "w") as z:
            z.writestr("gradle-9.9.4/bin/gradle", "#!/bin/sh\n")
        scratch = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, scratch, True)
        with mock.patch.object(docs_record, "jdk_home", return_value="/jdk17"), \
                mock.patch.object(docs_record, "ocx_binary", return_value="/bin/ocx"):
            env = docs_record.recording_env("plugin-incremental", t.root, scratch, {"PATH": "/usr/bin"})
        gradle = scratch / "gradle" / "gradle-9.9.4" / "bin"
        self.assertIn(str(gradle), env["PATH"].split(":"))
        self.assertTrue((gradle / "gradle").stat().st_mode & 0o100)
        self.assertEqual(Path(env["OCX_HOME"]), t.root / "build" / "plugin-ocx-home")

    def test_the_setup_step_keeps_the_real_ocx_home(self):
        # The plugin recording points OCX_HOME at the plugin store; the quiet setup needs the user's own home.
        t = Tree()
        self.addCleanup(t.close)
        t.write("ocx-gradle-plugin/gradle-matrix.json", json.dumps({"current": "9.9.4"}))
        zip_path = t.root / "build/gradle-dists/gradle-9.9.4-bin.zip"
        zip_path.parent.mkdir(parents=True)
        with zipfile.ZipFile(zip_path, "w") as z:
            z.writestr("gradle-9.9.4/bin/gradle", "#!/bin/sh\n")
        scratch = Path(tempfile.mkdtemp())
        self.addCleanup(shutil.rmtree, scratch, True)
        with mock.patch.object(docs_record, "jdk_home", return_value="/jdk17"), \
                mock.patch.object(docs_record, "ocx_binary", return_value="/bin/ocx"):
            set_home = docs_record.recording_env("plugin-incremental", t.root, scratch, {"PATH": "/usr/bin", "OCX_HOME": "/real/ocx"})
            default = docs_record.recording_env("plugin-incremental", t.root, scratch, {"PATH": "/usr/bin", "HOME": "/home/real"})
        self.assertEqual(set_home["DOCS_SETUP_OCX_HOME"], "/real/ocx")
        self.assertEqual(default["DOCS_SETUP_OCX_HOME"], str(Path("/home/real/.ocx")))

    def test_a_missing_gradle_distribution_names_the_task_to_run(self):
        t = Tree()
        self.addCleanup(t.close)
        t.write("ocx-gradle-plugin/gradle-matrix.json", json.dumps({"current": "9.9.4"}))
        with self.assertRaises(SystemExit) as raised:
            docs_record.gradle_bin(t.root, t.root)
        self.assertIn("task plugin:dists", str(raised.exception))


class Render(unittest.TestCase):
    def test_agg_gets_a_fixed_theme_and_speed(self):
        t = Tree()
        self.addCleanup(t.close)
        with mock.patch.object(docs_record.subprocess, "run", return_value=mock.Mock(returncode=0)) as run, \
                contextlib.redirect_stdout(io.StringIO()), \
                mock.patch.object(Path, "stat", return_value=mock.Mock(st_size=1)):
            code = docs_record.render("demo", t.root)
        cmd = run.call_args.args[0]
        self.assertEqual(code, 0)
        self.assertEqual((cmd[0], cmd[cmd.index("--theme") + 1], cmd[cmd.index("--speed") + 1]), ("agg", "github-dark", "2"))
        self.assertEqual(cmd[-1], str(t.root / "docs/assets/demo.gif"))

    def test_a_font_directory_is_passed_only_when_named(self):
        # agg ships no font and a bare host has none: DOCS_FONT_DIR names a directory of monospace fonts.
        t = Tree()
        self.addCleanup(t.close)
        cmds = []
        for env in ({}, {"DOCS_FONT_DIR": "/fonts"}):
            with mock.patch.dict(docs_record.os.environ, env, clear=False), \
                    mock.patch.object(docs_record.subprocess, "run", return_value=mock.Mock(returncode=0)) as run, \
                    contextlib.redirect_stdout(io.StringIO()), \
                    mock.patch.object(Path, "stat", return_value=mock.Mock(st_size=1)):
                docs_record.render("demo", t.root)
            cmds.append(run.call_args.args[0])
        self.assertNotIn("--font-dir", cmds[0])
        self.assertEqual(cmds[1][cmds[1].index("--font-dir") + 1], "/fonts")

    def test_a_missing_cast_is_a_usage_error(self):
        t = Tree()
        self.addCleanup(t.close)
        with contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(docs_record.render("none", t.root), 2)


if __name__ == "__main__":
    unittest.main()
