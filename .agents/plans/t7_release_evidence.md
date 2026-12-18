# T7 release evidence

Facts the release track recorded while it ran. Each section names the step that wrote it.

## CW.2: Plugin Portal block

- `com.gradle.publish:plugin-publish-plugin` 2.2.1 is the newest release in `maven-metadata.xml` on the Gradle plugin
  portal (2026-12-18), pre-release filtered. It brings `org.gradle.plugin:compatibility-plugin` 1.1.0.
- The configuration cache declaration is made. `.agents/plans/t5_generator_findings/p8.md` records `ConfigurationCacheTest`
  (S-312) green on 8.14.9 and 9.9.4. The spelling is `compatibility { features { configurationCache = true } }` inside the
  plugin registration, with `import org.gradle.plugin.compatibility.compatibility`. The generated descriptor
  `sh.ocx.properties` reads `compatibility.feature.configuration-cache=DECLARED_SUPPORTED` and
  `compatibility.feature.isolated-projects=UNDECLARED`.
- `:ocx-gradle-plugin:publishPlugins --validate-only` with `GRADLE_PUBLISH_KEY` and `GRADLE_PUBLISH_SECRET` unset fails
  after the build tasks with `Missing publishing keys. Please set gradle.publish.key/gradle.publish.secret system
  properties or GRADLE_PUBLISH_KEY/GRADLE_PUBLISH_SECRET env variables or login using the login task.` It does not work
  without a key, so P6.3 adds a GRADLE-PLUG-18 deviation row.

## Contract wave: red proofs and facts

The commit command of the wave takes one `-m`, so the commit body that CW.1 to CW.4 name is recorded here.

- New coordinates: `com.gradle.publish:plugin-publish-plugin:2.2.1`, `org.gradle.plugin:compatibility-plugin:1.1.0`
  (its parent `org.apache.maven:maven-model:3.6.3`), `kotlin-stdlib` 2.4.21, `kotlin-stdlib-jdk7` and `-jdk8` 1.8.0,
  `org.jetbrains:annotations:13.0`, and the parent POMs `org.apache:apache:21` and `org.apache.maven:maven-parent:33`.
  All sit on the buildscript classpath of `:ocx-gradle-plugin`; the default runtime build gains none
  (`verifyNoRuntimeDependencies` is green on all legs). Gradle wrote group-wide trust entries and a regex for
  `org.apache`; they were replaced. The trust entries this track added name exact group, name and version only:
  key F3FF33E9 for `plugin-publish-plugin:2.2.1`, `gradle-kotlin-dsl-plugins:6.7.13` and `compatibility-plugin:1.1.0`;
  key FA77DCFE for `org.apache:apache` 21 and 39 and `maven-parent:33`; key B02137D8 for `org.apache.maven:maven` and
  `maven-model`, both 3.6.3. Each of the entries of B02137D8 was shown needed by removing it and seeing the build fail.
  The other new entries are sha256 checksums of single artifacts.
- C-501 red: deleting `url.set(projectUrl)` leaves the POM without the project `url` and `description` is followed
  directly by `licenses`. The three remaining `<url>` elements belong to license, developer and scm.
- C-503 red: scoping `sign(...)` to a filtered set of publications left every deployed file without `.asc` (the set
  was taken before the publications existed). The unscoped run signs all 11 deployed files; `maven-metadata.xml` is the
  one file without an `.asc`, and the bundle packer drops it.
- C-525 red: with the `dependsOn` removed, `--dry-run publishToStaging` lists no `apiCompat` at all. With it, both
  `apiCompat` tasks come before the publish tasks of their module. `publishPlugins` follows the same order.
- C-506 red: with `drop` reduced to `pass`, `test_drop_removes_the_named_file_only` fails.
- C-507: a `gate` task added to the namespace is not named by `baseline:check` or by `test_task_surface` today. The
  surface test of P6 has to assert the four reserved names.
- `CHANGELOG.md` is written by git-cliff and was not touched.
- The throwaway key of the signed run was made with `gpg --batch` in a temporary `GNUPGHOME` and deleted after the run.
