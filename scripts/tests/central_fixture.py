"""A synthetic Maven Central repository for the release tests (contract C-506).

`build_repo` writes the three coordinates of a release in Maven layout under a root directory:

  sh.ocx:ocx-sdk, sh.ocx:ocx-gradle-plugin and the plugin marker sh.ocx:sh.ocx.gradle.plugin.

The two jar-packaged coordinates hold the POM, the jar, the sources and javadoc jars and the Gradle `.module` file, whose
`apiElements` and `runtimeElements` variants list the same dependencies as the POM. The marker holds only its POM. Every
file has the four checksums. With a `Signer` every file also has an `.asc`, and every `.asc` has the four checksums.

The mutators change one thing in a built tree: `drop`, `corrupt`, `strip_pom_element`, `swap_signature` and `add_file`.
`corrupt` leaves the stored checksums as they are, so the digest no longer matches. `strip_pom_element` rewrites the
checksums of the POM and leaves its `.asc` as it is, so only the POM rule sees the change in an unsigned tree.

The `Signer` wraps a temporary `GNUPGHOME` and a throwaway key made by `gpg --batch`. It is skipped, never faked, when
`gpg` is absent: `gpg_available()` tells a test to skip. The key has an empty passphrase and lives only in the
temporary directory, which `close()` deletes.
"""
from __future__ import annotations

import hashlib
import io
import json
import shutil
import subprocess
import tempfile
import zipfile
from pathlib import Path
from xml.etree import ElementTree as ET

POM_NAMESPACE = "http://maven.apache.org/POM/4.0.0"
GROUP = "sh.ocx"
SDK = "ocx-sdk"
PLUGIN = "ocx-gradle-plugin"
MARKER = "sh.ocx.gradle.plugin"
COORDINATES = (SDK, PLUGIN, MARKER)
JAR_COORDINATES = (SDK, PLUGIN)
CHECKSUMS = ("md5", "sha1", "sha256", "sha512")
PROJECT_URL = "https://github.com/ocx-sh/ocx-sdk-java"
STAMP = (2010, 1, 1, 0, 0, 0)

ET.register_namespace("", POM_NAMESPACE)


def gpg_available() -> bool:
    """True when a `gpg` binary is on PATH; the signer tests skip when it is not."""
    return shutil.which("gpg") is not None


class Signer:
    """A throwaway key in a temporary GNUPGHOME; `close()` kills the agent and deletes the directory."""

    def __init__(self, name: str = "throwaway") -> None:
        if not gpg_available():
            raise RuntimeError("gpg is not installed")
        self.home = Path(tempfile.mkdtemp(prefix="central-fixture-gpg-"))
        self.home.chmod(0o700)
        self.name = name
        try:
            self._gpg(
                "--batch", "--passphrase", "", "--quick-gen-key", f"{name} <{name}@example.invalid>", "rsa3072", "sign", "never"
            )
        except BaseException:
            self.close()
            raise

    def _gpg(self, *args: str, stdin: bytes | None = None) -> bytes:
        done = subprocess.run(
            ["gpg", "--homedir", str(self.home), "--no-tty", *args],
            input=stdin,
            capture_output=True,
            check=False,
        )
        if done.returncode != 0:
            raise RuntimeError(f"gpg {' '.join(args[:2])} failed: {done.stderr.decode(errors='replace').strip()}")
        return done.stdout

    def public_key(self) -> str:
        """The armored public key, for `central_bundle.py check --public-key`."""
        return self._gpg("--armor", "--export", self.name).decode()

    def secret_key(self) -> str:
        """The armored secret key, for the `signingInMemoryKey` property."""
        return self._gpg("--pinentry-mode", "loopback", "--passphrase", "", "--armor", "--export-secret-keys", self.name).decode()

    def sign(self, target: Path) -> bytes:
        """The armored detached signature of a file."""
        return self._gpg(
            "--yes", "--pinentry-mode", "loopback", "--passphrase", "", "--armor", "--detach-sign", "--output", "-", str(target)
        )

    def close(self) -> None:
        subprocess.run(["gpgconf", "--homedir", str(self.home), "--kill", "all"], capture_output=True, check=False)
        shutil.rmtree(self.home, ignore_errors=True)

    def __enter__(self) -> Signer:
        return self

    def __exit__(self, *exc: object) -> None:
        self.close()


def verifies(signature: Path, target: Path, public_key: str) -> bool:
    """True when `gpg --verify` accepts the signature of the file against the public key, in a fresh keyring."""
    home = Path(tempfile.mkdtemp(prefix="central-fixture-verify-"))
    home.chmod(0o700)
    try:
        base = ["gpg", "--homedir", str(home), "--no-tty", "--batch"]
        subprocess.run([*base, "--import"], input=public_key.encode(), capture_output=True, check=True)
        done = subprocess.run([*base, "--verify", str(signature), str(target)], capture_output=True, check=False)
        return done.returncode == 0
    finally:
        subprocess.run(["gpgconf", "--homedir", str(home), "--kill", "all"], capture_output=True, check=False)
        shutil.rmtree(home, ignore_errors=True)


def coordinate_dir(root: Path, artifact: str, version: str) -> Path:
    """The directory `<root>/sh/ocx/<artifact>/<version>`."""
    return root.joinpath(*GROUP.split("."), artifact, version)


def file_path(root: Path, artifact: str, version: str, suffix: str) -> Path:
    """The path of one deployed file; `suffix` is `.pom`, `.jar`, `-sources.jar`, `-javadoc.jar` or `.module`."""
    return coordinate_dir(root, artifact, version) / f"{artifact}-{version}{suffix}"


def _dependencies(artifact: str, version: str) -> list[tuple[str, str, str]]:
    """The runtime dependencies of a coordinate as (group, artifact, version)."""
    if artifact == PLUGIN:
        return [(GROUP, SDK, version)]
    if artifact == MARKER:
        return [(GROUP, PLUGIN, version)]
    return []


def _pom(artifact: str, version: str) -> bytes:
    names = {SDK: "OCX SDK", PLUGIN: "OCX Gradle plugin", MARKER: "OCX Gradle plugin"}
    dependencies = "".join(
        f"""
    <dependency>
      <groupId>{group}</groupId>
      <artifactId>{name}</artifactId>
      <version>{ver}</version>
      <scope>runtime</scope>
    </dependency>"""
        for group, name, ver in _dependencies(artifact, version)
    )
    dependency_block = f"\n  <dependencies>{dependencies}\n  </dependencies>" if dependencies else ""
    packaging = "pom" if artifact == MARKER else "jar"
    text = f"""<?xml version="1.0" encoding="UTF-8"?>
<project xmlns="{POM_NAMESPACE}">
  <modelVersion>4.0.0</modelVersion>
  <groupId>{GROUP}</groupId>
  <artifactId>{artifact}</artifactId>
  <version>{version}</version>
  <packaging>{packaging}</packaging>
  <name>{names[artifact]}</name>
  <description>A synthetic coordinate for the release tests.</description>
  <url>{PROJECT_URL}</url>
  <licenses>
    <license>
      <name>Apache-2.0</name>
      <url>https://www.apache.org/licenses/LICENSE-2.0.txt</url>
    </license>
  </licenses>
  <developers>
    <developer>
      <id>michael-herwig</id>
      <name>Michael Herwig</name>
      <url>https://github.com/michael-herwig</url>
    </developer>
  </developers>
  <scm>
    <connection>scm:git:git://github.com/ocx-sh/ocx-sdk-java.git</connection>
    <developerConnection>scm:git:ssh://git@github.com/ocx-sh/ocx-sdk-java.git</developerConnection>
    <url>https://github.com/ocx-sh/ocx-sdk-java.git</url>
  </scm>{dependency_block}
</project>
"""
    return text.encode()


def _module(artifact: str, version: str) -> bytes:
    dependencies = [{"group": g, "module": a, "version": {"requires": v}} for g, a, v in _dependencies(artifact, version)]
    variants = [
        {"name": name, "attributes": {"org.gradle.usage": usage}, "dependencies": dependencies, "files": []}
        for name, usage in (("apiElements", "java-api"), ("runtimeElements", "java-runtime"))
    ]
    document = {
        "formatVersion": "1.1",
        "component": {"group": GROUP, "module": artifact, "version": version},
        "createdBy": {"gradle": {"version": "9.9.4"}},
        "variants": variants,
    }
    return (json.dumps(document, indent=2) + "\n").encode()


def _jar(label: str) -> bytes:
    buffer = io.BytesIO()
    with zipfile.ZipFile(buffer, "w", zipfile.ZIP_DEFLATED) as archive:
        entry = zipfile.ZipInfo("META-INF/MANIFEST.MF", date_time=STAMP)
        archive.writestr(entry, f"Manifest-Version: 1.0\nImplementation-Title: {label}\n")
    return buffer.getvalue()


def write_checksums(path: Path) -> None:
    """(Re)write the four checksum files of one file."""
    data = path.read_bytes()
    for algorithm in CHECKSUMS:
        path.with_name(f"{path.name}.{algorithm}").write_text(hashlib.new(algorithm, data).hexdigest())


def _is_checksum(path: Path) -> bool:
    return path.suffix.lstrip(".") in CHECKSUMS


def deployed_files(root: Path) -> list[Path]:
    """Every file that is not a checksum and not a signature, sorted."""
    return sorted(p for p in root.rglob("*") if p.is_file() and not _is_checksum(p) and p.suffix != ".asc")


def build_repo(root: Path, version: str, signer: Signer | None = None) -> Path:
    """Write the three coordinates of `version` under `root` and return `root`."""
    for artifact in COORDINATES:
        contents = {".pom": _pom(artifact, version)}
        if artifact in JAR_COORDINATES:
            contents[".jar"] = _jar(artifact)
            contents["-sources.jar"] = _jar(f"{artifact} sources")
            contents["-javadoc.jar"] = _jar(f"{artifact} javadoc")
            contents[".module"] = _module(artifact, version)
        for suffix, data in contents.items():
            path = file_path(root, artifact, version, suffix)
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
            write_checksums(path)
            if signer is not None:
                signature = path.with_name(path.name + ".asc")
                signature.write_bytes(signer.sign(path))
                write_checksums(signature)
    return root


def drop(path: Path) -> None:
    """Remove the named file and nothing else; its checksums and signature stay."""
    path.unlink()


def corrupt(path: Path) -> None:
    """Change the bytes of the named file; the stored checksums are left as they are."""
    path.write_bytes(path.read_bytes() + b"corrupt\n")


def strip_pom_element(path: Path, element: str) -> None:
    """Remove a child of `<project>`, named by a slash path such as `url` or `scm/url`, and rewrite the POM checksums."""
    tree = ET.parse(path)
    parent = tree.getroot()
    *parents, leaf = element.split("/")
    for name in parents:
        parent = parent.find(f"{{{POM_NAMESPACE}}}{name}")
        if parent is None:
            raise KeyError(f"{path.name} has no element {name}")
    child = parent.find(f"{{{POM_NAMESPACE}}}{leaf}")
    if child is None:
        raise KeyError(f"{path.name} has no element {element}")
    parent.remove(child)
    tree.write(path, encoding="UTF-8", xml_declaration=True)
    write_checksums(path)


def swap_signature(path: Path, other: Signer) -> None:
    """Replace the `.asc` of the named file with a signature of the same bytes made by another key."""
    signature = path.with_name(path.name + ".asc")
    signature.write_bytes(other.sign(path))
    write_checksums(signature)


def add_file(path: Path, data: bytes = b"unexpected\n") -> Path:
    """Create a file the release does not expect, with its parents, and return it."""
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)
    return path
