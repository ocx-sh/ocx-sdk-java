"""Text tests over .github/workflows/release.yml (C-519, S-515). No YAML parser: the file is read as lines."""

import re
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
WORKFLOWS = ROOT / ".github" / "workflows"
PUBLISH_JOBS = ("publish-central", "publish-plugin-portal")
UPLOAD_TASKS = {"release:publish-central", "release:publish-plugin"}
SETUP_OCX = "ocx-sh/setup-ocx"
# The commit that the setup action of ocx-sh/conventions pins for setup-ocx; the publish jobs call it with the cache off.
SETUP_OCX_SHA = "808def05c25eb1e127026591d3dedcf104183821"
# The ocx version that setup action installs; bump it together with SETUP_OCX_SHA, and both publish jobs must carry it.
SETUP_OCX_VERSION = "0.6.6"
VERSION_CHECK = r'\[\[ "\$VERSION" =~ \^\[0-9\]\+\\\.\[0-9\]\+\\\.\[0-9\]\+\$ \]\]'
CALLER_VARS = ("VERSION", "SHA", "PUBLISHING_TYPE", "DRY_RUN", "BUMP", "CLI_ARGS")
SHA_USES = re.compile(r"^\s*(?:- )?uses: \S+@[0-9a-f]{40} # v\d")


def split_jobs(text):
    """Return {job name: list of lines} for the jobs: block (jobs sit at two-space indent)."""
    lines = text.splitlines()
    start = lines.index("jobs:") + 1
    jobs, name = {}, None
    for line in lines[start:]:
        m = re.match(r"^  ([a-z][\w-]*):\s*$", line)
        if m:
            name = m.group(1)
            jobs[name] = []
        elif name is not None:
            jobs[name].append(line)
    return jobs


def split_steps(job_lines):
    steps, cur = [], None
    for line in job_lines:
        if re.match(r"^      - ", line):
            cur = [line]
            steps.append(cur)
        elif cur is not None:
            cur.append(line)
    return steps


def step_runs(step):
    return "\n".join(step)


def task_calls(lines):
    return re.findall(r"\btask (release:[\w-]+)", "\n".join(lines))


def env_block_lines(step):
    """Lines of the step's env: mapping (deeper indent than the env key)."""
    out, inside = [], False
    for line in step:
        if re.match(r"^        env:\s*$", line):
            inside = True
        elif inside and re.match(r"^          \S", line):
            out.append(line)
        elif inside:
            inside = False
    return out


def action_pins(text):
    return {m.group(1): m.group(2) for m in re.finditer(r"uses: (\S+?)@([0-9a-f]{40})", text)}


class ReleaseWorkflowTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.path = WORKFLOWS / "release.yml"
        cls.text = cls.path.read_text(encoding="utf-8")
        cls.jobs = split_jobs(cls.text)

    def test_jobs_found(self):
        self.assertEqual({"verify", *PUBLISH_JOBS}, set(self.jobs))

    def test_every_uses_is_sha_pinned_with_version_comment(self):
        uses = [l for l in self.text.splitlines() if re.match(r"^\s*(?:- )?uses:", l)]
        self.assertGreaterEqual(len(uses), 5)
        for line in uses:
            self.assertRegex(line, SHA_USES, f"unpinned action: {line.strip()}")

    def test_top_permissions_empty_and_concurrency(self):
        self.assertRegex(self.text, r"(?m)^permissions: \{\}$")
        self.assertRegex(self.text, r"(?m)^concurrency:\n  group: release$")

    def test_inputs(self):
        for name in ("version", "dry_run", "publishing_type"):
            self.assertRegex(self.text, rf"(?m)^      {name}:$")
        self.assertIn("options: [USER_MANAGED, AUTOMATIC]", self.text)

    def test_every_job_has_timeout(self):
        for name, lines in self.jobs.items():
            self.assertTrue(any(l.startswith("    timeout-minutes:") for l in lines), name)

    def test_secrets_only_in_publish_jobs(self):
        self.assertGreaterEqual(len([l for l in self.text.splitlines() if "secrets." in l]), 7)
        for name, lines in self.jobs.items():
            hit = any("secrets." in l for l in lines)
            self.assertEqual(hit, name in PUBLISH_JOBS, name)
        header = self.text.split("\njobs:")[0]
        self.assertNotIn("${{ secrets.", header)

    def test_each_secret_only_in_env_of_its_task_step(self):
        owner = {
            "SIGNING_KEY": "release:bundle",
            "SIGNING_KEY_ID": "release:bundle",
            "SIGNING_KEY_PASSWORD": "release:bundle",
            "CENTRAL_PORTAL_USERNAME": "release:publish-central",
            "CENTRAL_PORTAL_PASSWORD": "release:publish-central",
            "GRADLE_PUBLISH_KEY": "release:publish-plugin",
            "GRADLE_PUBLISH_SECRET": "release:publish-plugin",
        }
        seen = set()
        for name in PUBLISH_JOBS:
            for step in split_steps(self.jobs[name]):
                for line in step:
                    m = re.search(r"secrets\.(\w+)", line)
                    if not m:
                        continue
                    secret = m.group(1)
                    seen.add(secret)
                    self.assertIn(line, env_block_lines(step), f"{secret} outside env:")
                    self.assertIn(owner[secret], task_calls(step), f"{secret} in the wrong step")
        self.assertEqual(set(owner), seen)

    def test_signing_secrets_map_to_gradle_project_properties(self):
        text = self.text
        for suffix, secret in (("signingInMemoryKey", "SIGNING_KEY"), ("signingInMemoryKeyId", "SIGNING_KEY_ID"),
                               ("signingInMemoryKeyPassword", "SIGNING_KEY_PASSWORD")):
            self.assertRegex(text, rf"ORG_GRADLE_PROJECT_{suffix}: \$\{{\{{ secrets\.{secret} \}}\}}")

    def test_publish_jobs_gate_and_environment(self):
        for name in PUBLISH_JOBS:
            lines = self.jobs[name]
            self.assertTrue(any(l.startswith("    environment:") for l in lines), name)
            cond = [l for l in lines if l.startswith("    if:")]
            self.assertEqual(1, len(cond), name)
            self.assertIn("!inputs.dry_run", cond[0])
            self.assertIn("refs/heads/main", cond[0])
            self.assertTrue(any(l.startswith("    needs:") for l in lines), name)
        plugin_if = [l for l in self.jobs["publish-plugin-portal"] if l.startswith("    if:")][0]
        self.assertIn("inputs.publishing_type == 'AUTOMATIC'", plugin_if)

    def test_verify_has_no_environment_or_secret(self):
        lines = self.jobs["verify"]
        self.assertFalse(any("environment:" in l for l in lines))
        self.assertFalse(any("secrets." in l for l in lines))
        self.assertTrue(any(l.strip() == "contents: read" for l in lines))

    def test_tag_gate_runs_first_then_verify(self):
        steps = split_steps(self.jobs["verify"])
        runs = [(i, s) for i, s in enumerate(steps) if "run:" in step_runs(s)]
        first_task = [t for _, s in runs for t in task_calls(s)]
        self.assertEqual(["release:check-tag", "release:verify"], first_task[:2])
        gate = [i for i, s in runs if "release:check-tag" in step_runs(s)][0]
        uses = [i for i, s in enumerate(steps) if "uses:" in step_runs(s)]
        self.assertLess(max(uses), gate, "checkout and setup come before the tag gate")

    def test_every_job_starts_with_the_version_check(self):
        for name, lines in self.jobs.items():
            first = split_steps(lines)[0]
            body = step_runs(first)
            self.assertIn("name: Check the version input", body, name)
            self.assertRegex(body, r"VERSION: \$\{\{ inputs\.version \}\}", name)
            self.assertRegex(body, VERSION_CHECK, name)
            self.assertNotIn("uses:", body, name)
            self.assertNotIn("${{", "\n".join(l for l in first if not l.strip().startswith("VERSION:")), name)

    def test_no_publish_job_restores_a_cache(self):
        for name in PUBLISH_JOBS:
            body = "\n".join(self.jobs[name])
            self.assertNotIn("ocx-sh/conventions/.github/actions/setup", body, f"{name}: the setup action cannot turn the cache off")
            self.assertNotIn("actions/cache", body, name)
            setups = [s for s in split_steps(self.jobs[name]) if f"uses: {SETUP_OCX}@" in step_runs(s)]
            self.assertEqual(1, len(setups), name)
            self.assertRegex(step_runs(setups[0]), r'(?m)^          cache: "false"$', name)
            self.assertIn(f"uses: {SETUP_OCX}@{SETUP_OCX_SHA} # v", step_runs(setups[0]), name)
            self.assertRegex(step_runs(setups[0]), rf"(?m)^          version: {re.escape(SETUP_OCX_VERSION)}$", f"{name}: setup-ocx version differs from SETUP_OCX_VERSION")

    def test_job_timeout_is_above_the_poll_timeout(self):
        taskfile = (ROOT / "taskfiles" / "release.taskfile.yml").read_text(encoding="utf-8")
        poll = int(re.search(r"(?m)^      POLL_TIMEOUT_SECONDS: (\d+)", taskfile).group(1))
        self.assertIn("--timeout-seconds {{.POLL_TIMEOUT_SECONDS}}", taskfile)
        minutes = int(re.search(r"(?m)^    timeout-minutes: (\d+)", "\n".join(self.jobs["publish-central"])).group(1))
        self.assertGreaterEqual(minutes * 60 - poll, 600, "the job needs 10 minutes beyond the poll for setup and the build")

    def test_bundle_artifact_retention(self):
        step = [s for s in split_steps(self.jobs["publish-central"]) if "actions/upload-artifact@" in step_runs(s)][0]
        self.assertRegex(step_runs(step), r"(?m)^          retention-days: 7\b")

    def test_check_tag_receives_dry_run_and_sha(self):
        step = [s for s in split_steps(self.jobs["verify"]) if "release:check-tag" in step_runs(s)][0]
        body = step_runs(step)
        self.assertIn('DRY_RUN="$DRY_RUN"', body)
        self.assertIn('SHA="$SHA"', body)
        self.assertRegex(body, r"DRY_RUN: \$\{\{ inputs\.dry_run \}\}")

    def test_dry_run_summary_text(self):
        self.assertIn("dry run: validated locally, nothing uploaded, not published", self.text)

    def test_no_inputs_inline_in_run(self):
        for step in (s for j in self.jobs.values() for s in split_steps(j)):
            in_run = False
            for line in step:
                if re.match(r"^        run:", line) or re.match(r"^      - run:", line):
                    in_run = True
                elif re.match(r"^        \w[\w-]*:", line) or re.match(r"^      - \w", line):
                    in_run = False
                if in_run:
                    self.assertNotIn("${{", line, f"expression inline in run: {line.strip()}")

    def test_every_release_task_exists(self):
        taskfile = (ROOT / "taskfiles" / "release.taskfile.yml").read_text(encoding="utf-8")
        defined = set(re.findall(r"(?m)^  ([a-z][\w-]*):\s*$", taskfile))
        called = {t for lines in self.jobs.values() for t in task_calls(lines)}
        self.assertTrue(called)
        for t in called:
            self.assertIn(t.split(":", 1)[1], defined, t)

    def test_publish_jobs_share_pins_and_groups(self):
        def uses(lines, action):
            return [m for l in lines for m in re.findall(rf"uses: ({action}\S*)@([0-9a-f]{{40}})", l)]

        for name in PUBLISH_JOBS:
            self.assertEqual(set(uses(self.jobs["verify"], "actions/checkout")), set(uses(self.jobs[name], "actions/checkout")), name)
            self.assertEqual(["default,test"], re.findall(r"groups: ([\w,]+)", "\n".join(self.jobs[name])))
        deep = (WORKFLOWS / "verify-deep.yml").read_text(encoding="utf-8")
        deep_groups = set(re.findall(r"groups: ([\w,]+)", deep))
        self.assertTrue(deep_groups)
        for name in PUBLISH_JOBS:
            for g in re.findall(r"groups: ([\w,]+)", "\n".join(self.jobs[name])):
                self.assertTrue(set(g.split(",")) <= set(",".join(deep_groups).split(",")), g)

    def test_pins_match_verify_workflows(self):
        ours = action_pins(self.text)
        known = {}
        for f in ("verify-basic.yml", "verify-deep.yml"):
            known.update(action_pins((WORKFLOWS / f).read_text(encoding="utf-8")))
        for action, sha in ours.items():
            self.assertEqual(SETUP_OCX_SHA if action == SETUP_OCX else known.get(action), sha, action)

    def test_publish_tasks_are_exercised_by_dry_run(self):
        taskfile = (ROOT / "taskfiles" / "release.taskfile.yml").read_text(encoding="utf-8")
        self.assertIn("release_build.py bundle", taskfile)
        self.assertIn("release_build.py dry-run", taskfile)
        for name in PUBLISH_JOBS:
            extra = set(task_calls(self.jobs[name])) - UPLOAD_TASKS
            self.assertLessEqual(extra, {"release:bundle"}, name)

    def test_publishing_type_reaches_central_task(self):
        step = [s for s in split_steps(self.jobs["publish-central"]) if "release:publish-central" in step_runs(s)][0]
        body = step_runs(step)
        self.assertRegex(body, r"PUBLISHING_TYPE: \$\{\{ inputs\.publishing_type \}\}")
        self.assertIn('PUBLISHING_TYPE="$PUBLISHING_TYPE"', body)

    def test_central_bundle_uploaded_as_artifact(self):
        text = "\n".join(self.jobs["publish-central"])
        self.assertIn("actions/upload-artifact@", text)
        self.assertIn("path: build/central-bundle", text)

    def test_checkout_settings(self):
        for name, lines in self.jobs.items():
            body = "\n".join(lines)
            self.assertIn("persist-credentials: false", body, name)
        self.assertIn("fetch-depth: 0", "\n".join(self.jobs["verify"]))

    def test_residual_gap_named(self):
        self.assertIn("no step runs a publish job before the owner's first real run", self.text)

    def test_scratch_unpinned_copy_is_caught(self):
        bad = re.sub(r"(uses: actions/checkout@)[0-9a-f]{40}", r"\1main", self.text, count=1)
        lines = [l for l in bad.splitlines() if re.match(r"^\s*(?:- )?uses:", l)]
        self.assertTrue(any(not SHA_USES.match(l) for l in lines))


class ReleaseTaskfileTest(unittest.TestCase):
    """No caller value reaches a shell unquoted, and every VERSION is checked first (S-22)."""

    @classmethod
    def setUpClass(cls):
        cls.text = (ROOT / "taskfiles" / "release.taskfile.yml").read_text(encoding="utf-8")

    def tasks(self):
        out, name = {}, None
        for line in self.text.splitlines():
            m = re.match(r"^  ([a-z][\w-]*):\s*$", line)
            if m:
                name = m.group(1)
                out[name] = []
            elif name:
                out[name].append(line)
        return out

    @staticmethod
    def unquoted(text):
        """Return the template blocks that print a caller variable outside `shellQuote`.

        A condition (`if`) prints nothing. `default` prints, so only a `vars:` entry (`NAME: '{{default ...}}'`) may use it bare.
        """
        names = "|".join(CALLER_VARS)
        bad, seen = [], 0
        for line in text.splitlines():
            for block in re.findall(r"\{\{(.*?)\}\}", line):
                if not re.search(rf"\.({names})\b", block):
                    continue
                seen += 1
                is_vars_entry = re.match(r"^\s+[A-Z][A-Z0-9_]*: ", line)
                if "shellQuote" in block or re.match(r"\s*if\b", block) or (re.match(r"\s*default\b", block) and is_vars_entry):
                    continue
                bad.append(block)
        return bad, seen

    def test_no_caller_variable_is_unquoted(self):
        bad, seen = self.unquoted(self.text)
        self.assertEqual(bad, [])
        self.assertGreaterEqual(seen, 8)

    def test_an_unquoted_caller_variable_is_caught(self):
        for planted in (
            '      - "{{.PYTHON}} x --version {{default \\"\\" .VERSION}}"',
            '      - "{{.PYTHON}} x --version {{.VERSION}}"',
            '      - "{{.PYTHON}} x {{.CLI_ARGS}}"',
            '      - "{{.PYTHON}} x {{ default \\"a\\" .PUBLISHING_TYPE }}"',
        ):
            with self.subTest(planted=planted):
                self.assertEqual(len(self.unquoted(planted)[0]), 1)
        for fine in (
            '      PUBLISHING_TYPE: \'{{default "USER_MANAGED" .PUBLISHING_TYPE}}\'',
            '      - "{{.PYTHON}} x {{shellQuote .CLI_ARGS}}"',
            '      - sh: \'{{if .SHA}}true{{end}}\'',
        ):
            with self.subTest(fine=fine):
                self.assertEqual(self.unquoted(fine)[0], [])

    def test_every_task_with_version_checks_it_first(self):
        found = 0
        for name, lines in self.tasks().items():
            body = "\n".join(lines)
            if ".VERSION" not in body:
                continue
            found += 1
            pre = body.split("    cmds:")[0]
            self.assertIn(r"=~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]", pre, f"{name}: no VERSION precondition")
        self.assertGreaterEqual(found, 4)

    def test_sha_and_publishing_type_are_checked(self):
        self.assertIn("=~ ^[0-9a-f]{40}$", self.text)
        self.assertIn("== USER_MANAGED || ", self.text)


class ReleasingRunbookTest(unittest.TestCase):
    """RELEASING.md names what release.yml reads, and nothing the code does not read (C-520)."""

    ENV_NAME = re.compile(r"`([A-Z][A-Z0-9]*(?:_[A-Z0-9]+)+)`")

    @classmethod
    def setUpClass(cls):
        cls.workflow = (WORKFLOWS / "release.yml").read_text(encoding="utf-8")
        cls.path = ROOT / "RELEASING.md"
        cls.runbook = cls.path.read_text(encoding="utf-8") if cls.path.exists() else ""

    def test_runbook_exists_and_is_declared(self):
        self.assertTrue(self.runbook, "RELEASING.md is missing or empty")
        self.assertIn("<!-- doc_type: runbook -->", self.runbook.splitlines()[:12])

    def test_every_secret_of_the_workflow_is_named(self):
        secrets = set(re.findall(r"secrets\.(\w+)", self.workflow))
        self.assertGreaterEqual(len(secrets), 7)
        for name in secrets:
            self.assertIn(f"`{name}`", self.runbook, name)

    def test_every_environment_of_the_workflow_is_named(self):
        envs = set(re.findall(r"(?m)^    environment: (\S+)$", self.workflow))
        self.assertEqual({"maven-central", "gradle-plugin-portal"}, envs)
        for name in envs:
            self.assertIn(f"`{name}`", self.runbook, name)

    def test_every_variable_of_the_runbook_is_read_by_the_code(self):
        corpus = self.workflow + "".join(
            p.read_text(encoding="utf-8")
            for p in [*(ROOT / "taskfiles").glob("*.yml"), *(ROOT / "scripts").glob("*.py")]
        )
        names = set(self.ENV_NAME.findall(self.runbook))
        self.assertGreaterEqual(len(names), 7)
        for name in names:
            self.assertIn(name, corpus, f"{name} is named in RELEASING.md and read nowhere")

    def test_every_release_task_of_the_runbook_exists(self):
        taskfile = (ROOT / "taskfiles" / "release.taskfile.yml").read_text(encoding="utf-8")
        baseline = (ROOT / "taskfiles" / "baseline.taskfile.yml").read_text(encoding="utf-8")
        defined = {f"release:{n}" for n in re.findall(r"(?m)^  ([a-z][\w-]*):\s*$", taskfile)}
        defined |= set(re.findall(r"(?m)^  (release:[\w-]+):\s*$", baseline))
        called = set(re.findall(r"\btask (release:[\w-]+)", self.runbook))
        self.assertTrue(called)
        for t in called:
            self.assertIn(t, defined, t)

    def test_runbook_keeps_the_required_sections_in_order(self):
        text = self.runbook.lower()
        ordered = ["dns txt", "central_portal_username", "signing_key_id", "gradle_publish_key", "required reviewer",
                   "publisher tier", "release:prepare", "dry_run", "api-baseline"]
        pos = -1
        for marker in ordered:
            idx = text.find(marker, pos + 1)
            self.assertGreater(idx, pos, f"{marker} is missing or out of order")
            pos = idx
        for marker in ("gradle-plug-19", "user_managed", "never re-dispatch", "codeowners", "cannot prove"):
            self.assertIn(marker, text, marker)

    def test_signing_key_id_is_the_short_form(self):
        self.assertIn("--keyid-format short", self.runbook)
        self.assertNotIn("--keyid-format long", self.runbook)
        self.assertNotRegex(self.runbook, r"(?i)\blong key id\b(?! fails)")

    def test_required_check_is_one_that_verify_basic_reports(self):
        basic = (WORKFLOWS / "verify-basic.yml").read_text(encoding="utf-8")
        self.assertRegex(basic, r"(?m)^  basic-gate:$")
        self.assertIn("require the status check `basic-gate`", " ".join(self.runbook.split()))
        self.assertIn("require review from Code Owners", " ".join(self.runbook.split()))

    def test_runbook_names_the_residual_gap(self):
        self.assertIn("no step exercises a publish job before the first real run", self.runbook.lower())


if __name__ == "__main__":
    unittest.main()
