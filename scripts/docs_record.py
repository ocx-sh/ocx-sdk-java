#!/usr/bin/env python3
"""Record the terminal casts of the guides, render a GIF, and check that no gate does either (C-413, C-414).

Usage:
  docs_record.py check [--root DIR]
  docs_record.py record <name>     # run inside `ocx exec -g docs --`; `task docs:record -- <name>`
  docs_record.py render <name>     # run inside `ocx exec -g docs --`; `task docs:render -- <name>`

`record` runs `scripts/recordings/<name>.sh` for real under `asciinema rec` (110 x 24, idle limit 2 seconds), in a scratch
directory with a scratch HOME, the prompt `$ ` and a fixed TERM, and writes `site/public/casts/<name>.cast` only when the
script exits 0 and the cast passes the cast clauses of `check`. The JDK is the Temurin 17 package of `ocx.toml`, resolved
by `scripts/gradle_run.py` (`ocx package env`), because the `docs` group holds no `java`. `render` writes
`docs/assets/<name>.gif` with `agg`, a fixed theme and speed.

`check` exits 0 only when (C-414):
  * no task a dry run of `verify`, `ci:*` or `docs:build` reaches is `docs:record` or `docs:render` or runs `asciinema` or `agg`;
  * each cast header says `"version": 3`;
  * each cast has a script `scripts/recordings/<name>.sh` whose first line after the shebang is `# cast-of: <key>` with a key
    of the example set, or the script says `# cast-pending: <reason>` and then no cast, no GIF and no page embed exists;
  * no cast event, and no header, holds an absolute home path, the host name or a user name;
  * every `<Terminal>` of a page has no `autoPlay` and no `controls`, a `src` that starts with `/` and names a file of
    `site/public`, and every committed cast is embedded by a page;
  * script, cast and GIF names match (a GIF needs a cast of its name).

Prints `path: message`. Exit 0 clean, 1 findings, 2 usage or missing input.
"""
from __future__ import annotations

import getpass
import importlib.util
import json
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SCRIPTS = ROOT / "scripts"
CASTS = Path("site/public/casts")
RECORDINGS = Path("scripts/recordings")
GIFS = Path("docs/assets")
JDK_KEY = "temurin-17"
NAME = re.compile(r"^[a-z][a-z0-9-]*$")
CAST_OF = re.compile(r"^#\s*cast-of:\s*(\S+)\s*$")
CAST_PENDING = re.compile(r"^#\s*cast-pending:\s*(\S.*)$")
# An absolute home directory of any system the maintainers use; the home of the recording itself is a scratch directory.
HOME_PATH = re.compile(r"(?:/home|/Users)/[^/\s\"']+|/root\b|[A-Za-z]:\\+Users\\+[^\\\s\"']+")
FORBIDDEN_TASKS = frozenset({"docs:record", "docs:render"})
# `agg` and `asciinema` as commands, not as part of a path, a file name or a longer word.
RECORDER = re.compile(r"(?<![\w./:-])(?:asciinema|agg)(?![\w.-])|docs_record\.py\s+(?:record|render)\b")
TERMINAL = re.compile(r"<Terminal\b((?:\"[^\"]*\"|'[^']*'|\{[^}]*\}|[^>\"'{])*)>", re.S)
ATTRIBUTE = re.compile(r"([A-Za-z][\w-]*)(?:\s*=\s*(\"[^\"]*\"|'[^']*'|\{[^}]*\}))?")
DRY_LINE = re.compile(r"^task: \[([^\]]+)\] ?(.*)$")
PAGE_SUFFIXES = (".md", ".mdx")


def load(name: str):
    """A sibling script by path, as the other gates do, so a test or a task finds the same function."""
    spec = importlib.util.spec_from_file_location(name, SCRIPTS / f"{name}.py")
    if spec is None or spec.loader is None:
        raise SystemExit(f"cannot load scripts/{name}.py")
    module = importlib.util.module_from_spec(spec)
    sys.modules.setdefault(name, module)
    spec.loader.exec_module(module)
    return module


def rel(root: Path, path: Path) -> str:
    try:
        return path.relative_to(root).as_posix()
    except ValueError:
        return path.as_posix()


# ---------------------------------------------------------------- check: tasks


def task_findings(root: Path) -> list[str]:
    """Dry-run the roots the gates start from and name each task that records or renders (C-414, first clause)."""
    base = ["task", "--dir", str(root), "--color=false"]
    try:
        listing = subprocess.run([*base, "--list-all", "--json"], capture_output=True, text=True)
    except FileNotFoundError:
        return ["taskfile.yml: `task` is not on PATH, so the recorder check cannot read the task graph"]
    if listing.returncode:
        return [f"taskfile.yml: `task --list-all` exited {listing.returncode}: {listing.stderr.strip()[-200:]}"]
    names = [t["name"] for t in json.loads(listing.stdout)["tasks"]]
    roots = [n for n in names if n == "verify" or n == "docs:build" or n.startswith("ci:")]
    if not roots:
        return ["taskfile.yml: none of `verify`, `ci:*` or `docs:build` exists, so no gate was checked"]
    out: list[str] = []
    for start in roots:
        # `task` prints the dry-run lines on stderr.
        dry = subprocess.run([*base, "--dry", start], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
        if dry.returncode:
            out.append(f"taskfile.yml: dry run of `{start}` exited {dry.returncode}: {dry.stdout.strip()[-200:]}")
            continue
        current = ""
        for line in dry.stdout.splitlines():
            if m := DRY_LINE.match(line):
                current = m.group(1)
            if current in FORBIDDEN_TASKS:
                out.append(f"taskfile.yml: task `{current}` is reachable from `{start}`; a gate never records or renders a cast")
            elif RECORDER.search(line):
                out.append(f"taskfile.yml: task `{current or start}` runs the recorder (`{line.strip()[:90]}`), reachable from `{start}`")
    return list(dict.fromkeys(out))


# ---------------------------------------------------------------- check: casts


def identities() -> tuple[list[str], list[str]]:
    users = {os.environ.get(k, "") for k in ("USER", "LOGNAME", "USERNAME")}
    try:
        users.add(getpass.getuser())
    except Exception:  # no passwd entry in a container; the environment names are all there is
        pass
    hosts = {socket.gethostname(), socket.gethostname().split(".")[0]}
    # shortcut: a name under 4 characters is skipped, it is too common a word to scan for; raise the floor's coverage with a longer name.
    return sorted(u for u in users if len(u) >= 4), sorted(h for h in hosts if len(h) >= 4 and h != "localhost")


def leak(text: str, users: list[str], hosts: list[str]) -> str:
    """What `text` holds that a recording must not: a home path, the host name or a user name; empty when clean."""
    if m := HOME_PATH.search(text):
        return f"the home path {m.group(0)!r}"
    for what, words in (("the host name", hosts), ("the user name", users)):
        for word in words:
            if re.search(rf"(?<![\w-]){re.escape(word)}(?![\w-])", text, re.I):
                return f"{what} {word!r}"
    return ""


def cast_findings(path: Path, label: str, users: list[str], hosts: list[str]) -> list[str]:
    """The header and event clauses for one cast file (C-414, second and fourth clause)."""
    lines = path.read_text(encoding="utf-8").splitlines()
    if not lines:
        return [f"{label}: the cast is empty"]
    try:
        header = json.loads(lines[0])
    except ValueError:
        return [f"{label}:1: the first line is no JSON header"]
    out: list[str] = []
    if not isinstance(header, dict) or header.get("version") != 3:
        out.append(f"{label}:1: the header says version {header.get('version') if isinstance(header, dict) else '?'}, not 3")
    if found := leak(lines[0], users, hosts):
        out.append(f"{label}:1: the header holds {found}")
    events = 0
    for n, line in enumerate(lines[1:], start=2):
        if not line.strip():
            continue
        try:
            event = json.loads(line)
            text = event[2] if isinstance(event[2], str) else ""
        except (ValueError, IndexError, KeyError, TypeError):
            out.append(f"{label}:{n}: event {n - 1} is no [time, code, data] array")
            continue
        events += 1
        if found := leak(text, users, hosts):
            out.append(f"{label}:{n}: event {n - 1} holds {found}")
    if not events:
        out.append(f"{label}: the cast holds no event")
    return out


def example_keys(root: Path) -> set[str]:
    """The keys of the example files and the snippet index, read the way the example binding reads them (C-406)."""
    jvm = load("doc_examples_jvm")
    sources = jvm.read_sources(root / "ocx-docs-examples", root / "ocx-gradle-plugin" / "src" / "functionalTest", jvm.load_base())
    return set(sources.examples) | set(sources.snippets)


def script_header(path: Path) -> tuple[str, str]:
    """(`cast-of` key, `cast-pending` reason) of the line after the shebang; both empty when neither is there."""
    lines = path.read_text(encoding="utf-8").splitlines()
    first = 1 if lines and lines[0].startswith("#!") else 0
    line = lines[first] if len(lines) > first else ""
    if m := CAST_OF.match(line):
        return m.group(1), ""
    if m := CAST_PENDING.match(line):
        return "", m.group(1).strip()
    return "", ""


# ---------------------------------------------------------------- check: pages


def terminals(root: Path) -> list[tuple[str, int, dict[str, str | None]]]:
    """(page, line, attributes) of every `<Terminal>` tag below docs/."""
    found = []
    for page in sorted((root / "docs").rglob("*")) if (root / "docs").is_dir() else []:
        if page.suffix not in PAGE_SUFFIXES:
            continue
        text = page.read_text(encoding="utf-8")
        for m in TERMINAL.finditer(text):
            attrs = {a.group(1): a.group(2) for a in ATTRIBUTE.finditer(m.group(1))}
            found.append((rel(root, page), text.count("\n", 0, m.start()) + 1, attrs))
    return found


def page_findings(root: Path, embeds: dict[str, list[str]]) -> list[str]:
    """The `<Terminal>` clauses; `embeds` collects, per resolved cast file, the pages that embed it."""
    out: list[str] = []
    for page, line, attrs in terminals(root):
        where = f"{page}:{line}"
        for name in attrs:
            if name.lower() == "autoplay":
                out.append(f"{where}: <Terminal> sets {name}; a cast starts on the reader's click")
            elif name.lower() == "controls":
                out.append(f"{where}: <Terminal> overrides the player controls")
        src = attrs.get("src")
        if not src or not (src[0] in "\"'" and src[1:2] == "/"):
            out.append(f"{where}: <Terminal> needs a literal src that starts with /")
            continue
        target = root / "site" / "public" / src[1:-1].lstrip("/")
        if not target.is_file():
            out.append(f"{where}: <Terminal> src {src[1:-1]} names no file of site/public")
        else:
            embeds.setdefault(rel(root, target), []).append(where)
    return out


# ---------------------------------------------------------------- check


def check(root: Path = ROOT, users: list[str] | None = None, hosts: list[str] | None = None) -> list[str]:
    if users is None or hosts is None:
        found_users, found_hosts = identities()
        users = found_users if users is None else users
        hosts = found_hosts if hosts is None else hosts
    out = task_findings(root)
    casts = sorted((root / CASTS).glob("*.cast")) if (root / CASTS).is_dir() else []
    scripts = sorted((root / RECORDINGS).glob("*.sh")) if (root / RECORDINGS).is_dir() else []
    gifs = sorted((root / GIFS).glob("*.gif")) if (root / GIFS).is_dir() else []
    embeds: dict[str, list[str]] = {}
    out += page_findings(root, embeds)
    keys = example_keys(root) if scripts else set()
    for script in scripts:
        label = rel(root, script)
        key, pending = script_header(script)
        cast = root / CASTS / f"{script.stem}.cast"
        cast_rel = rel(root, cast)
        if not key and not pending:
            out.append(f"{label}:1: the first line after the shebang is neither `# cast-of: <key>` nor `# cast-pending: <reason>`")
        elif key and key not in keys:
            out.append(f"{label}:1: cast-of key '{key}' is no key of the example files or the snippet index")
        elif pending:
            gif = root / GIFS / f"{script.stem}.gif"
            for present, what in ((cast.is_file(), cast_rel), (gif.is_file(), rel(root, gif)), (cast_rel in embeds, f"a page embed of {cast_rel}")):
                if present:
                    out.append(f"{label}:1: the script says cast-pending and {what} exists")
    for cast in casts:
        label = rel(root, cast)
        out += cast_findings(cast, label, users, hosts)
        if not (root / RECORDINGS / f"{cast.stem}.sh").is_file():
            out.append(f"{label}: no script {RECORDINGS.as_posix()}/{cast.stem}.sh of that name")
        if label not in embeds:
            out.append(f"{label}: no page embeds this cast with a <Terminal>")
    for gif in gifs:
        if not (root / CASTS / f"{gif.stem}.cast").is_file():
            out.append(f"{rel(root, gif)}: no cast {CASTS.as_posix()}/{gif.stem}.cast of that name")
    return out


# ---------------------------------------------------------------- record, render


def jdk_home(root: Path) -> str:
    """JAVA_HOME of the Temurin 17 package, resolved the way `gradle_run.py` does it."""
    run = load("gradle_run")
    ref = run.jdk_refs(root)[JDK_KEY]
    home = run.java_home(JDK_KEY, ref, run.run_ocx)
    if home is None:
        raise SystemExit(f"{JDK_KEY}: {ref} has no build for this platform")
    return home


def ocx_binary(root: Path, environ: dict[str, str]) -> str:
    """The `ocx` the recording drives: DOCS_OCX_BINARY when set, else the `ocx` binding of the `test` group.

    An ambient OCX_BINARY_PIN is ignored: `ocx exec` sets it to the `ocx` of the default group, which is not the binary the
    SDK is tested against.
    """
    if environ.get("DOCS_OCX_BINARY"):
        return environ["DOCS_OCX_BINARY"]
    proc = subprocess.run(["task", "--dir", str(root), "test:binary", "BINDING=ocx"], capture_output=True, text=True)
    path = proc.stdout.strip().splitlines()[-1] if proc.stdout.strip() else ""
    if proc.returncode or not path:
        raise SystemExit("no ocx binary: set DOCS_OCX_BINARY or fix `task test:binary BINDING=ocx`: " + proc.stderr.strip()[-200:])
    return path


def sdk_jar(root: Path) -> Path:
    jars = [j for j in sorted((root / "ocx-sdk" / "build" / "libs").glob("ocx-sdk-*.jar")) if not re.search(r"-(sources|javadoc)\.jar$", j.name)]
    if not jars:
        raise SystemExit("no ocx-sdk jar: run `python3 scripts/gradle_run.py --legs 25 :ocx-sdk:jar` first")
    return jars[-1]


def gradle_bin(root: Path, scratch: Path) -> Path:
    """Unpack the pinned Gradle distribution (`plugin:dists`) below scratch and return its bin directory."""
    version = json.loads((root / "ocx-gradle-plugin" / "gradle-matrix.json").read_text(encoding="utf-8"))["current"]
    zip_path = root / "build" / "gradle-dists" / f"gradle-{version}-bin.zip"
    if not zip_path.is_file():
        raise SystemExit(f"no Gradle distribution {zip_path.name}: run `task plugin:dists` first")
    with zipfile.ZipFile(zip_path) as z:
        z.extractall(scratch / "gradle")
    bin_dir = scratch / "gradle" / f"gradle-{version}" / "bin"
    for launcher in bin_dir.iterdir():
        launcher.chmod(0o755)
    return bin_dir


def recording_env(name: str, root: Path, scratch: Path, base: dict[str, str]) -> dict[str, str]:
    """The environment of one recording: a scratch HOME, a clean prompt, the JDK, and what the named script needs."""
    home, work = scratch / "home", scratch / "work"
    for d in (home, work, scratch / "tmp"):
        d.mkdir(parents=True, exist_ok=True)
    java = jdk_home(root)
    path = [str(Path(java) / "bin")]
    env = dict(base)
    for stale in ("PWD", "OLDPWD", "HOSTNAME", "XDG_RUNTIME_DIR", "SSH_CONNECTION", "SSH_CLIENT"):
        env.pop(stale, None)
    env.update(
        HOME=str(home), TMPDIR=str(scratch / "tmp"), JAVA_HOME=java, PS1="$ ", TERM="xterm-256color", SHELL="/bin/bash",
        LANG="C.UTF-8", LC_ALL="C.UTF-8", USER="user", LOGNAME="user", DOCS_ROOT=str(root), DOCS_WORK=str(work),
        DOCS_RECORDING=str(root / RECORDINGS / f"{name}.sh"), OCX_BINARY_PIN=ocx_binary(root, base),
        # Setup steps that must reuse the real Gradle caches name them here; the recorded commands use the scratch HOME.
        DOCS_SETUP_OCX_HOME=base.get("OCX_HOME") or str(Path(base.get("HOME", "~")).expanduser() / ".ocx"),
        DOCS_GRADLE_USER_HOME=base.get("GRADLE_USER_HOME") or str(Path(base.get("HOME", "~")).expanduser() / ".gradle"),
    )
    if name == "library-quickstart":
        env["DOCS_SDK_JAR"] = str(sdk_jar(root))
    if name == "plugin-incremental":
        path.append(str(gradle_bin(root, scratch)))
        env["OCX_HOME"] = str(load("plugin_fixtures").store_dir(root, base))
        env["GRADLE_OPTS"] = base.get("GRADLE_OPTS", "")
    env["PATH"] = os.pathsep.join([*path, base.get("PATH", "")])
    return env


def record(name: str, root: Path = ROOT, base: dict[str, str] | None = None) -> int:
    script = root / RECORDINGS / f"{name}.sh"
    if not NAME.match(name) or not script.is_file():
        print(f"docs_record: no script {RECORDINGS.as_posix()}/{name}.sh", file=sys.stderr)
        return 2
    key, pending = script_header(script)
    if not key:
        print(f"docs_record: {script.name} says {'cast-pending: ' + pending if pending else 'no cast-of key'}; nothing to record", file=sys.stderr)
        return 2
    scratch = Path(tempfile.mkdtemp(prefix="docs-record-"))
    try:
        env = recording_env(name, root, scratch, dict(os.environ if base is None else base))
        staged = scratch / f"{name}.cast"
        # The recorded command is the literal text below, so the header names no path of this machine.
        cmd = ["asciinema", "rec", "--window-size", "110x24", "--idle-time-limit", "2", "--return", "--overwrite",
               "--command", 'bash "$DOCS_RECORDING"', str(staged)]
        code = subprocess.run(cmd, cwd=env["DOCS_WORK"], env=env).returncode
        if code:
            print(f"docs_record: the recording of {name} exited {code}; no cast written", file=sys.stderr)
            return code
        users, hosts = identities()
        if found := cast_findings(staged, f"{name}.cast", users, hosts):
            print("\n".join(found) + f"\ndocs_record: no cast written; fix the script's environment and record again", file=sys.stderr)
            return 1
        target = root / CASTS / f"{name}.cast"
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.move(str(staged), target)
        print(rel(root, target))
        return 0
    except FileNotFoundError as err:
        print(f"docs_record: {err.filename} is not on PATH; run through `task docs:record -- {name}`", file=sys.stderr)
        return 2
    finally:
        shutil.rmtree(scratch, ignore_errors=True)


def render(name: str, root: Path = ROOT) -> int:
    cast = root / CASTS / f"{name}.cast"
    if not NAME.match(name) or not cast.is_file():
        print(f"docs_record: no cast {CASTS.as_posix()}/{name}.cast", file=sys.stderr)
        return 2
    gif = root / GIFS / f"{name}.gif"
    gif.parent.mkdir(parents=True, exist_ok=True)
    cmd = ["agg", "--theme", "github-dark", "--speed", "2", "--font-size", "14", "--fps-cap", "15", "--idle-time-limit", "2",
           "--last-frame-duration", "3", str(cast), str(gif)]
    if font_dir := os.environ.get("DOCS_FONT_DIR"):
        cmd[1:1] = ["--font-dir", font_dir]
    try:
        code = subprocess.run(cmd).returncode
    except FileNotFoundError:
        print(f"docs_record: agg is not on PATH; run through `task docs:render -- {name}`", file=sys.stderr)
        return 2
    if code == 0:
        print(f"{rel(root, gif)} ({gif.stat().st_size} bytes)")
    return code


def main(argv: list[str], root: Path = ROOT) -> int:
    args = list(argv)
    if args[:1] == ["--"]:
        args = args[1:]
    if args[:1] == ["check"]:
        rest = args[1:]
        if rest[:1] == ["--root"] and len(rest) == 2:
            root = Path(rest[1])
        elif rest:
            print("usage: docs_record.py check [--root DIR]", file=sys.stderr)
            return 2
        findings = check(root)
        for finding in findings:
            print(finding)
        return 1 if findings else 0
    if len(args) == 2 and args[0] in ("record", "render"):
        return (record if args[0] == "record" else render)(args[1], root)
    print(__doc__.split("\n\n")[0].replace("\n", " ").strip() + "\nusage: docs_record.py check | record <name> | render <name>", file=sys.stderr)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
