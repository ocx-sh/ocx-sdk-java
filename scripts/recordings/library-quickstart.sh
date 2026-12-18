#!/usr/bin/env bash
# cast-of: start-library-java
# Recorded by `task docs:record -- library-quickstart` (scripts/docs_record.py). It runs in a scratch directory with a
# scratch HOME; the variables below come from the recorder. Every command is printed after the prompt and then run.
set -euo pipefail
: "${DOCS_ROOT:?run through docs_record.py}" "${DOCS_SDK_JAR:?}" "${OCX_BINARY_PIN:?}"

run() { printf '$ %s\n' "$*"; "$@"; }

cp "$DOCS_ROOT/ocx-docs-examples/src/docs/java/StartLibrary.java" .
cp "$DOCS_SDK_JAR" ocx-sdk.jar

run ls
run java -cp ocx-sdk.jar StartLibrary.java
