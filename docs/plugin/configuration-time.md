<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Read a tool's output while the build is configured

This page shows how to read a tool's output at configuration time without
breaking the configuration cache.

The plugin needs Gradle 8.14.9 or later and Java 17 or later. Most builds do not
need this page: a task that runs the tool is cheaper, because Gradle can skip
it. Read at configuration time only when a build setting, such as the version,
depends on the output.

## Capture the output of a tool

`ocx.capture` runs a tool and returns its output as providers. The block sets a
`launcher` and the `args`. It also takes `executable`, `environment`,
`passEnvironment` and `ignoreExitValue`.

The tool runs in the project directory, wherever Gradle started, so a relative
path in `args` resolves there.

The result has `standardOutput`, `standardError` and `result`. Each of the two
streams has `asText` and `asBytes`.

<!-- markdownlint-disable MD013 -->
```kotlin-run
// doc: capture.kotlin
val jqVersion = ocx.capture {
    launcher = ocx.launcherFor("jq")
    args = listOf("--version")
}.standardOutput.asText.map { it.trim() }

version = jqVersion.get()              // read at configuration: runs jq on every build
```
<!-- markdownlint-enable MD013 -->

<!-- markdownlint-disable MD013 -->
```groovy-run
// doc: capture.groovy
def jqVersion = ocx.capture {
    launcher = ocx.launcherFor('jq')
    args = ['--version']
}.standardOutput.asText.map { it.trim() }

version = jqVersion.get()              // read at configuration: runs jq on every build
```
<!-- markdownlint-enable MD013 -->

Each captured value is a fingerprinted provider. Gradle stores the value in the
configuration cache entry, and each part has its own fingerprint. A change in a
part the build does not read keeps the entry. A change in a part it reads does
not.

Reading the provider at configuration time, as `get()` does above, runs the tool
on every build. Gradle must run it to compare the output with the stored one.
Map the provider and pass it to a task. The tool still runs, but a task uses the
result only when it needs it. Keep the tool fast.

A test shows these cases on both script languages. A second run with no change
reuses the entry. A changed `OCX_AUTH_*_TOKEN` keeps the entry, because secrets
never enter the fingerprint. A changed standard output makes a new entry. A
standard error that the build reads makes a new entry when it differs.

## Read the environment of a launcher

`ocx.environment` takes a launcher and returns a provider of an
`OcxEnvironment`. The report has `entries`, `binaries` and `entrypoints`. An
entry has `key`, `value`, `kind`, `separator` and `package`. In Kotlin,
write `` e.`package` `` or call `getPackage()`, because `package` is a reserved
word.

```kotlin-run
// doc: environment.kotlin
val jqEnv = ocx.environment(ocx.launcherFor("jq"))
tasks.register("printBinaries") {
    val names = jqEnv.map { it.binaries }
    doLast { println(names.get()) }    // wired, not read at configuration
}
```

```groovy-run
// doc: environment.groovy
def jqEnv = ocx.environment(ocx.launcherFor('jq'))
tasks.register('printBinaries') {
    def names = jqEnv.map { it.binaries }
    doLast { println names.get() }     // wired, not read at configuration
}
```

The provider is wired, not read. Nothing runs when Gradle configures the build.
The report is read when a task action calls `get()`.

## Use the configuration cache {#use-the-configuration-cache}

The plugin supports the configuration cache. A test runs four builds on Gradle
8.14.9 and on Gradle 9.9.4, in both script languages. The second build reuses
the entry. So do the third build, after an edit of `ocx.lock`, and the fourth,
after a change of the ambient `OCX_PATCHES`.
The task that runs the tool runs again in the third and fourth build, and the
build reports no configuration cache problem.

A change of `OCX_AUTH_*_TOKEN` keeps both the entry and the up-to-date state of
a task. A task restored from the build cache after `clean` does not print the
token.

The plugin reads the ambient `OCX_*` environment when Gradle fingerprints a
task. What a change does depends on the class of the variable:

- A result setting, such as `OCX_PATCHES`, runs the task again and keeps the
  configuration cache entry.
- A transport setting, such as `OCX_MIRRORS`, and a secret keep both the entry
  and the up-to-date state.
- `OCX_PATCH_SNAPSHOT` is the exception. The plugin reads it while Gradle builds
  the task graph, and only when the session holds no value for it. Any change
  of its value configures the build again. The task runs again only when the
  content of the file differs. An unchanged value keeps the configuration cache
  entry.
- A variable that starts with `OCX_` and that the SDK does not list enters the
  key as a SHA-256 hash of its value, never as text.

A session value that is not a secret is stored in the configuration cache entry.
A credential never belongs in one.
