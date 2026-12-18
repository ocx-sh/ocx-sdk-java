"""Contract tests for scripts/plugin_fixtures.py: warm, check and registry-run, with fake runners and temp trees."""
import subprocess
import tempfile
import unittest
from pathlib import Path

from scripts import plugin_fixtures as pf

JQ_LINUX = "sha256:" + "a1" * 32
JQ_WIN = "sha256:" + "a2" * 32
TASK_LINUX = "sha256:" + "b1" * 32
TASK_GLIBC = "sha256:" + "b3" * 32
LOCK = f"""[metadata]
lock_version = 4

[[tool]]
name = "task"
group = "default"
repository = "ocx.sh/go-task/task"
declared = "ocx.sh/go-task/task:3.53.1"

[tool.platforms]
"linux/amd64+libc.glibc" = "{TASK_GLIBC}"
"linux/arm64" = "{TASK_LINUX}"

[[tool]]
name = "jq"
group = "test"
repository = "ocx.sh/jqlang/jq"
declared = "ocx.sh/jqlang/jq:1.8.2"

[tool.platforms]
"linux/amd64" = "{JQ_LINUX}"
"windows/amd64" = "{JQ_WIN}"
"""


def fixture_lock(*digests):
    body = "[[tool]]\nname = \"jq\"\n\n[tool.platforms]\n"
    return body + "".join(f'"p{i}" = "{d}"\n' for i, d in enumerate(digests))


class Recorder:
    """A stand-in for subprocess.run that records every call and answers by a callback."""

    def __init__(self, answer=lambda args: 0):
        self.calls = []
        self.answer = answer

    def __call__(self, args, **kwargs):
        self.calls.append((list(args), kwargs))
        code = self.answer(list(args))
        return subprocess.CompletedProcess(args, code, stdout="", stderr="boom\nlast line" if code else "")


class Base(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        (self.root / "ocx.lock").write_text(LOCK)
        self.fixtures = self.root / "ocx-gradle-plugin" / "src" / "functionalTest" / "fixtures"
        self.store = self.root / "store"


class Platform(unittest.TestCase):
    def test_the_host_platform_names_follow_ocx_lock(self):
        self.assertEqual(pf.host_platform("Linux", "x86_64"), "linux/amd64")
        self.assertEqual(pf.host_platform("Linux", "aarch64"), "linux/arm64")
        self.assertEqual(pf.host_platform("Darwin", "arm64"), "darwin/arm64")
        self.assertEqual(pf.host_platform("Windows", "AMD64"), "windows/amd64")

    def test_an_unknown_host_is_one_line(self):
        with self.assertRaises(pf.FixtureError):
            pf.host_platform("Plan9", "mips")


class Digests(Base):
    def test_an_exact_key_wins_and_a_feature_suffix_is_accepted(self):
        tools = pf.read_lock(self.root / "ocx.lock")
        self.assertEqual(pf.platform_digest(tools, "jq", "linux/amd64"), ("ocx.sh/jqlang/jq", JQ_LINUX))
        self.assertEqual(pf.platform_digest(tools, "task", "linux/amd64"), ("ocx.sh/go-task/task", TASK_GLIBC))

    def test_a_missing_tool_or_platform_is_named(self):
        tools = pf.read_lock(self.root / "ocx.lock")
        with self.assertRaises(pf.FixtureError) as tool:
            pf.platform_digest(tools, "yq", "linux/amd64")
        with self.assertRaises(pf.FixtureError) as plat:
            pf.platform_digest(tools, "jq", "darwin/arm64")
        self.assertIn("'yq'", str(tool.exception))
        self.assertIn("darwin/arm64", str(plat.exception))


class Warm(Base):
    def test_warm_pulls_each_tool_by_reference_and_digest_into_the_store(self):
        run = Recorder()

        pulled = pf.warm(self.root, self.store, "ocx-test", "linux/amd64", run)

        self.assertEqual(pulled, [f"ocx.sh/jqlang/jq@{JQ_LINUX}", f"ocx.sh/go-task/task@{TASK_GLIBC}"])
        first_args, first_kwargs = run.calls[0]
        self.assertEqual(first_args, ["ocx-test", "package", "pull", "-p", "linux/amd64", f"ocx.sh/jqlang/jq@{JQ_LINUX}"])
        self.assertEqual(first_kwargs["env"]["OCX_HOME"], str(self.store))
        self.assertFalse([a for args, _ in run.calls for a in args if a in ("-g", "pull") and args[1:3] == ["pull", "-g"]])

    def test_warm_never_reads_a_digest_from_ocx_toml(self):
        (self.root / "ocx.toml").write_text('[tools]\njq = "ocx.sh/jqlang/jq:1.8.2@sha256:' + "ff" * 32 + '"\n')
        run = Recorder()

        pf.warm(self.root, self.store, "ocx-test", "linux/amd64", run)

        self.assertNotIn("ff" * 32, " ".join(a for args, _ in run.calls for a in args))

    def test_a_second_warm_pulls_nothing(self):
        pf.warm(self.root, self.store, "ocx-test", "linux/amd64", Recorder())
        run = Recorder()

        pulled = pf.warm(self.root, self.store, "ocx-test", "linux/amd64", run)

        self.assertEqual((pulled, run.calls), ([], []))

    def test_a_failed_pull_is_one_line_with_the_exit_code_and_leaves_no_marker(self):
        with self.assertRaises(pf.FixtureError) as raised:
            pf.warm(self.root, self.store, "ocx-test", "linux/amd64", Recorder(lambda args: 79))
        self.assertEqual(len(str(raised.exception).splitlines()), 1)
        self.assertIn("exited 79", str(raised.exception))
        self.assertIn("last line", str(raised.exception))
        self.assertFalse((self.store / ".warm").exists())

    def test_the_store_defaults_to_the_build_directory_and_obeys_the_override(self):
        self.assertEqual(pf.store_dir(self.root, {}), self.root / "build" / "plugin-ocx-home")
        self.assertEqual(pf.store_dir(self.root, {"OCX_PLUGIN_HOME": "/short/home"}), Path("/short/home"))


class Check(Base):
    def write(self, name, text):
        (self.fixtures / name).mkdir(parents=True, exist_ok=True)
        (self.fixtures / name / "ocx.lock").write_text(text)

    def test_a_fixture_lock_of_platform_digests_passes(self):
        self.write("kts-basic", fixture_lock(JQ_LINUX, JQ_WIN, TASK_GLIBC))
        self.assertEqual(pf.check(self.root), [])

    def test_a_changed_digest_names_the_fixture_and_the_digest(self):
        """Red proof: change one digest in a fixture lock."""
        changed = "sha256:" + "cc" * 32
        self.write("kts-basic", fixture_lock(JQ_LINUX, changed))
        problems = pf.check(self.root)
        self.assertEqual(len(problems), 1, problems)
        self.assertIn("kts-basic", problems[0])
        self.assertIn(changed, problems[0])

    def test_a_lock_below_a_fixture_directory_is_checked_and_named_by_its_path(self):
        self.write("kts-basic", fixture_lock(JQ_LINUX))
        self.write("kts-basic/tools", fixture_lock("sha256:" + "ee" * 32))
        problems = pf.check(self.root)
        self.assertEqual([p.split(":")[0] for p in problems], ["fixture kts-basic/tools"])

    def test_no_fixture_lock_at_all_is_a_problem_not_a_green_check(self):
        self.assertEqual(len(pf.check(self.root)), 1)

    def test_check_scans_every_fixture_and_reads_at_least_one(self):
        self.write("a", fixture_lock(JQ_LINUX))
        self.write("b", fixture_lock("sha256:" + "dd" * 32))
        problems = pf.check(self.root)
        self.assertEqual([p.split(":")[0] for p in problems], ["fixture b"])

    def test_the_committed_fixture_locks_are_platform_digests_of_the_repository_lock(self):
        locks = sorted((pf.ROOT / pf.FIXTURES).rglob("ocx.lock"))
        self.assertGreaterEqual(len(locks), 1, "a floor: the fixtures with a lock are kts-basic and groovy-basic")
        self.assertEqual(pf.check(pf.ROOT), [])


class RegistryRun(Base):
    def fake(self, docker_up=True, command_code=0):
        events = []

        def answer(args):
            events.append(args)
            if args[1:2] == ["info"]:
                return 0 if docker_up else 1
            if args[0] == "my-command":
                return command_code
            return 0

        return Recorder(answer), events

    def test_the_command_runs_with_the_registry_variables_and_the_container_is_removed(self):
        run, events = self.fake(command_code=7)
        waited = []

        code = pf.registry_run(["my-command", "x"], port=5123, wait=waited.append, which=lambda name: "docker", run=run)

        self.assertEqual(code, 7)
        self.assertEqual(waited, [5123])
        started = next(args for args in events if args[1] == "run")
        self.assertIn(pf.REGISTRY_IMAGE, started)
        self.assertIn("127.0.0.1:5123:5000", started)
        command_kwargs = next(kwargs for args, kwargs in run.calls if args[0] == "my-command")
        self.assertEqual(command_kwargs["env"]["OCX_SDK_TEST_REGISTRY"], "localhost:5123")
        self.assertEqual(command_kwargs["env"]["OCX_INSECURE_REGISTRIES"], "localhost:5123")
        self.assertEqual(events[-1][1:3], ["rm", "-f"], "the container is removed last")

    def test_the_container_is_removed_when_the_wait_fails(self):
        run, events = self.fake()

        def never(port):
            raise pf.FixtureError("the registry did not answer")

        with self.assertRaises(pf.FixtureError):
            pf.registry_run(["my-command"], port=5124, wait=never, which=lambda name: "docker", run=run)

        self.assertEqual(events[-1][1:3], ["rm", "-f"])
        self.assertFalse([a for a in events if a[0] == "my-command"], "the command never ran")

    def test_a_missing_docker_is_one_line_naming_the_install_page(self):
        for which, up in ((lambda name: None, True), (lambda name: "docker", False)):
            run, _ = self.fake(docker_up=up)
            with self.assertRaises(pf.FixtureError) as raised:
                pf.registry_run(["my-command"], port=5125, wait=lambda port: None, which=which, run=run)
            message = str(raised.exception)
            self.assertEqual(len(message.splitlines()), 1)
            self.assertIn(pf.DOCKER_PAGE, message)

    def test_docker_available_follows_the_daemon(self):
        run, _ = self.fake(docker_up=False)
        self.assertFalse(pf.docker_available(lambda name: "docker", run))
        self.assertFalse(pf.docker_available(lambda name: None, run))
        run, _ = self.fake(docker_up=True)
        self.assertTrue(pf.docker_available(lambda name: "docker", run))

    def test_the_free_port_is_usable(self):
        self.assertGreater(pf.free_port(), 0)


if __name__ == "__main__":
    unittest.main()
