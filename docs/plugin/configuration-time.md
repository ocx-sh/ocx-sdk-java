<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Read a tool's output while the build is configured

This page shows how to read a tool's output at configuration time without breaking the configuration cache.

The plugin needs Gradle 8.14.9 or later and Java 17 or later. Most builds do not need this page: a task that runs the tool is cheaper, because Gradle can skip it. Read at configuration time only when a build setting, such as the version, depends on the output.

## Capture the output of a tool

`ocx.capture` runs a tool and returns its output as providers. The block sets a `launcher` and the `args`. It also takes `executable`, `environment`, `passEnvironment` and `ignoreExitValue`.

The result has `standardOutput`, `standardError` and `result`. Each of the two streams has `asText` and `asBytes`.

<!-- doc-norun: capture.kotlin: no fixture or test uses this key yet, so it is a finding for T5 -->
```kotlin-no-run
val protocVersion = ocx.capture {
    launcher = ocx.launcherFor("protoc")
    args("--version")
}.standardOutput.asText.map { it.trim() }

version = protocVersion.get()          // read at configuration: runs protoc on every build
```
<!-- /doc-norun -->

<!-- doc-norun: capture.groovy: no fixture or test uses this key yet, so it is a finding for T5 -->
```groovy-no-run
def protocVersion = ocx.capture {
    launcher = ocx.launcherFor('protoc')
    args '--version'
}.standardOutput.asText.map { it.trim() }

version = protocVersion.get()
```
<!-- /doc-norun -->

Each captured value is a fingerprinted provider. Gradle stores the value in the configuration cache entry, and each part has its own fingerprint. A change in a part the build does not read keeps the entry. A change in a part it reads does not.

Reading the provider at configuration time, as `get()` does above, runs the tool on every build. Gradle must run it to compare the output with the stored one. Map the provider and pass it on to a task, and the tool still runs, but the result is only used when a task needs it. Keep the tool fast.

A test shows these cases on both script languages. A second run with no change reuses the entry. A changed `OCX_AUTH_*_TOKEN` keeps the entry, because secrets never enter the fingerprint. A changed standard output makes a new entry. A standard error that the build reads makes a new entry when it differs.

## Read the environment of a launcher

`ocx.environment` takes a launcher and returns a provider of an `OcxEnvironment`. The report has `entries`, `binaries` and `entrypoints`. An entry has `key`, `value`, `kind`, `separator` and `package`.

<!-- doc-norun: environment.kotlin: no fixture or test uses this key yet, so it is a finding for T5 -->
```kotlin-no-run
val nodeEnv = ocx.environment(ocx.launcherFor("node"))
tasks.register("printNodeBinaries") {
    val names = nodeEnv.map { it.binaries }
    doLast { println(names.get()) }    // wired, not read at configuration
}
```
<!-- /doc-norun -->

<!-- doc-norun: environment.groovy: no fixture or test uses this key yet, so it is a finding for T5 -->
```groovy-no-run
def nodeEnv = ocx.environment(ocx.launcherFor('node'))
tasks.register('printNodeBinaries') {
    def names = nodeEnv.map { it.binaries }
    doLast { println names.get() }
}
```
<!-- /doc-norun -->

The provider is wired, not read. Nothing runs when Gradle configures the build. The report is read when a task action calls `get()`.

## Use the configuration cache

The plugin supports the configuration cache. A test runs four builds on Gradle 8.14.9 and on Gradle 9.9.4, in both script languages. The second build reuses the entry. The third build, after an edit of `ocx.lock`, reuses it too. The fourth build, after a change of the ambient `OCX_PATCHES`, reuses it as well. The task that runs the tool runs again in the third and fourth build, and the build reports no configuration cache problem.

A change of `OCX_AUTH_*_TOKEN` keeps both the entry and the up-to-date state of a task. A task restored from the build cache after `clean` does not print the token.
