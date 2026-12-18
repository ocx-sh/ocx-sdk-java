<!-- doc_type: reference -->

# Supported versions

This page lists the versions of Java, Gradle and `ocx` that the project
supports, and what it does not test.

## Java {#java}

- The floor is Java <!-- fact: java-floor --> `17`. Both the library and the
  plugin compile for it.
- The unit tests run on Java 17 and 25 in the CI job `test`
  (`taskfiles/test.taskfile.yml`, task `basic`).
- The nightly deep tier runs on Java 17, 21, 25 and 26 and on Corretto 21
  (`ocx.toml`, group `test`).

## Gradle {#gradle}

- The floor is Gradle <!-- fact: gradle-floor --> `8.14.9`.
<!-- markdownlint-disable-next-line MD013 -->
- The tested lines are <!-- fact: gradle-lines --> `8.14.9, 9.0.0, 9.1.0, 9.2.1, 9.3.1, 9.4.1, 9.5.1, 9.6.1, 9.7.1, 9.8.2, 9.9.4`.
- Each line has a highest Java version that Gradle supports: Java 24 for
  8.14.9 and 9.0.0, Java 25 for 9.1.0 to 9.3.1, Java 26 for 9.4.1 to 9.7.1
  and Java 27 for 9.8.2 and 9.9.4 (`ocx-gradle-plugin/gradle-matrix.json`).
- Every line runs on Linux in the deep tier. macOS and Windows run the floor
  and 9.9.4 only. Windows adds one configuration-cache run on the floor.

## ocx {#ocx}

- The tested version is <!-- fact: tested-ocx --> `0.7.0`
  (`ocx-sdk.tested-ocx` of `gradle.properties`).
- The library refuses a binary whose `ocx version` answer carries no
  contract, and a binary whose contract version differs from its own. It
  compares no version number. `ocx-sdk.minimum-ocx` is the version the
  message names.
- The suite also runs against `ocx` 0.6.8
  (`ocx-previous` in `ocx.toml`) and expects the refusal.

## Operating systems {#os}

- Linux: the pull request jobs and the nightly deep tier run on it.
- macOS and Windows: the nightly deep tier runs on them
  (`.github/workflows/verify-deep.yml`). The pull request jobs do not.

## What is not tested {#untested}

- Gradle versions between the tested lines.
- Java 18 to 20 and Java 22 to 24 as a runtime of the unit tests.
- Any `ocx` version other than the tested one and 0.6.8.
