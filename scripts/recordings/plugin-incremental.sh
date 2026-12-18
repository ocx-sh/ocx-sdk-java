#!/usr/bin/env bash
# cast-of: exec-task.kotlin
# Recorded by `task docs:record -- plugin-incremental` (scripts/docs_record.py). The fixture `kts-basic` is written
# quietly first (it publishes the plugin to the test repository); the recorded part runs the tool task `pretty` with the
# pinned Gradle distribution on PATH: it runs, it is UP-TO-DATE, and after the build directory is removed it comes
# FROM-CACHE. The fixture has no `clean` task, so the third step removes `build` itself.
set -euo pipefail
: "${DOCS_ROOT:?run through docs_record.py}" "${DOCS_WORK:?}" "${OCX_BINARY_PIN:?}" "${DOCS_GRADLE_USER_HOME:?}" "${DOCS_SETUP_OCX_HOME:?}"

run() { printf '$ %s\n' "$*"; "$@"; }

project="$DOCS_WORK/kts-basic"
mkdir -p "$project"
OCX_HOME="$DOCS_SETUP_OCX_HOME" GRADLE_USER_HOME="$DOCS_GRADLE_USER_HOME" python3 "$DOCS_ROOT/scripts/gradle_run.py" --legs 25,17 \
  :ocx-gradle-plugin:materializeFixture -Pocx.fixture=kts-basic -Pocx.out="$project" >"$DOCS_WORK/materialize.log" 2>&1 \
  || { cat "$DOCS_WORK/materialize.log"; exit 1; }
cd "$project"

run gradle pretty --build-cache --console=plain --no-daemon
run gradle pretty --build-cache --console=plain --no-daemon
run rm -rf build
run gradle pretty --build-cache --console=plain --no-daemon
