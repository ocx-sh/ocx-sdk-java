# Findings of the contract wave of T6

## Tool pins (CW.1)

Pins added to `[group.docs.tools]` of `ocx.toml`, each confirmed with `ocx --remote index list` and run once
(`asciinema 3.2.1`, `lychee 0.24.2`). Digests of `ocx.lock` for the `linux/amd64` platform:

| Tool | Package | Digest |
|---|---|---|
| lychee | `ocx.sh/lychee/lychee:0.24.2` | `sha256:fb090cfaa91ba0fcfbe963185add1c72a1a18a4cfcbe560d84bd003ab9ddbb81` |
| asciinema | `ocx.sh/asciinema/asciinema:3.2.1` | `sha256:4f7971ed2934cd23ab10dfecd49327d62c6f0604a1ae87a3c6c8b18c1647c3c7` |
| agg | `ocx.sh/asciinema/agg:1.9.0` | `sha256:86e2c22fdbe65647c0268ba7ef1c55a8bc871bb85dbbf9709018b9e614c9ffac` |

## Findings for T5 (snippet keys no fixture splices and no functional test reads)

`doc_examples_jvm.py --tests` over the tree of this worktree reports these index keys. Their fences stay `-no-run` with a
reason that starts `<key>.<language>:` until T5 adds a fixture marker `//@snippet <key>` or a test that reads the key
through `SnippetLibrary` or `FixtureProject`:

- `binary-properties` (`properties`)
- `capture` (`kotlin`, `groovy`): the T5 fixes name it; no fixture splices it yet
- `environment` (`kotlin`, `groovy`)
- `host-independent` (`kotlin`, `groovy`)
- `session` (`kotlin`, `groovy`)

`worker` (`java`) counts as used: the fixture `java-custom` splices `worker-params` and `worker-submit`, and the check
reads a marker `<key>-...` as a use of `<key>`. `SnippetKeysTest` lists every key to check the index and runs no snippet,
so the check does not count its literals.

## Decisions

- The module `ocx-docs-examples` has one source set per language (`docsJava`, `docsKotlin`, `docsGroovy`) over
  `src/docs/java`, `src/docs/kotlin` and `src/docs/groovy`, because a Java class and a Groovy script both named
  `StartLibrary` cannot share a class path. `DocExample.capture` loads one language in a class loader of its own. The
  compile tasks are `compileDocsJavaJava`, `compileDocsKotlinKotlin`, `compileDocsGroovyGroovy`; `compileExamples` runs
  all three and hangs on `lint`. The tasks `compileJava`, `compileKotlin` and `compileGroovy` of the plan's check are
  the empty `main` set and report NO-SOURCE.
- `materializeFixture` works: `FixtureProject.create` is callable from a `main` class, so `scripts/doc_project.py` is not
  needed. The task publishes the plugin to the test repository first.
- `lychee.toml` carries two more exclusions than the plan lists: the links of the theme chrome to the other sections of
  ocx.sh (their targets are not in the stage). `ocx-site check` covers those.
- The dependency lock and `verification-metadata.xml` were written with a targeted
  `gradle_run.py --legs 17 :ocx-docs-examples:dependencies ... --write-locks --write-verification-metadata sha256,pgp`,
  not the full `task gradle:lock` (five JDK legs, `testDeep`); no existing lockfile and no metadata entry changed.

## Hand-offs

- Root `build.gradle.kts` (not in the file set of this step): add `:ocx-docs-examples` to `modules` (line 13), and
  `ocx-docs-examples/*.gradle.kts` and `ocx-docs-examples/src/**/*.kt` to the Spotless targets (lines 49 and 57) once the
  owner has reviewed the module. Until then the Java sources of the module are hand-formatted and `lint` of the root does
  not reach `:ocx-docs-examples:lint`.
- `build-logic` is untouched; `ocx-docs-examples/build.gradle.kts`, `ocx-gradle-plugin/build.gradle.kts` and
  `settings.gradle.kts` need the owner's review (`.github/CODEOWNERS`).
- `agentic/rules/java-library.md` needs a deviation row for `:ocx-docs-examples` (P7).
- `docs:check` runs the example binding unscoped and is red until P1 and P3 cite the keys (by construction, C-406);
  `ci:docs` still calls `docs:check` and goes red with it until P7 wires the gate.
