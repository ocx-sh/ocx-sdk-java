# Research: Gradle plugin and JVM interop community reports

## Metadata

**Date:** 2026-12-18
**Domain:** packaging
**Triggered by:** design and done criteria of a JVM SDK wrapping a native CLI plus a Gradle plugin that loads externally provisioned tools
**Expires:** 2027-06-18
**Scope note:** ecosystem lane (forums, issue trackers, blogs, talks). No recommendation is made; the caller decides. Sources older than ~18 months (before 2025-06) are marked **[OLD]**. Source kinds: official doc, forum, issue, blog, talk, slack, news.
**Evidence limit:** web search was shallow. Several fetches failed (403/404/429) or returned a binary PDF: the KotlinConf JSpecify slides, the JEP 8263697 page body, the JetBrains JSpecify blog, and two Kotlin Slack threads (Brian Fox post; vanniktech signing thread) were NOT read in full. Claims below cite only what was read or what a search snippet stated. Where practitioner reports could not be found, the section says so.

## Direct Answer

Not a single question; see per-question sections. Overall: official docs are rich on the mechanics; first-hand practitioner reports for "plugin that provisions a per-platform external tool" are sparse in what was reachable. The closest analogues are protobuf-gradle-plugin (protoc per-platform classifier) and node-gradle-plugin (Ivy-repo download).

## Q1. Build cache with external tools

- Official doc lists the mistakes: untracked environment variables ("Gradle does not track changes in environment variables for tasks"), absolute paths (track file contents or the tool version instead), only the Java *major* version tracked (add vendor or use toolchains), re-released binaries with same version, `doFirst`/`doLast` input changes, basing logic on task outcome, volatile/timestamp outputs, symlinks across OSes, git autocrlf. [official doc] https://docs.gradle.org/current/userguide/common_caching_problems.html
- Same doc (via search snippet): declare OS as an explicit input where output differs by OS; add tests that inputs are relocatable (`@PathSensitive`). [official doc] https://docs.gradle.org/current/userguide/common_caching_problems.html and https://docs.gradle.org/current/userguide/build_cache_concepts.html
- Cross-OS key mismatch reports: same task, different keys on macOS and two Ubuntu versions, passing single-machine relocatability checks; only suggested step was `-Dorg.gradle.caching.debug=true`; no resolution. [forum, 2019, **OLD**] https://discuss.gradle.org/t/build-cache-missing-through-cross-platform-build/33313
- Kotlin compile miss between macOS and Linux with identical sources; reply: generated resources can carry OS names, absolute paths, dates, user names. [slack, date unseen] https://slack-chats.kotlinlang.org/t/9573866/wave-hello-i-m-trying-to-debug-remote-cache-miss-between-two?t=v2 (as quoted in search result; page not fetched)
- Charset leaking into the key (Shift-JIS Windows vs Linux Jar `filteringCharset`); jar byte-hashes never match, so classpath inputs need `@Classpath`. [forum, 2017, **OLD**] https://discuss.gradle.org/t/remote-build-cache-gotchas/22522
- Per-platform binaries and remote cache: no first-hand report found on how plugin authors key tasks on tool platform. Analogue: protobuf-gradle-plugin defaults the protoc classifier to the os-detector value; Apple M1 users got the wrong classifier and hardcoded `osx-x86_64`. [issue/readme] https://github.com/google/protobuf-gradle-plugin and https://github.com/grpc/grpc-java/issues/7690 (from search snippets, not fetched)
- Cross-check: a "tool version as input instead of absolute path" is the doc's own advice, not a practitioner report. [official doc] https://docs.gradle.org/current/userguide/common_caching_problems.html
- Commercial angle: Develocity "Universal Cache" (late 2025) caches artifacts, JDK toolchains and setup; no data on external native tools. [newsletter] https://newsletter.gradle.org/html/2025-12-18-December2025

## Q2. Up-to-date checks

- `@UntrackedTask` / `doNotTrackState()` is documented for tasks wrapping tools with their own state (example: git clone). `upToDateWhen` is for outputs Gradle cannot see; doc warns checks "should save you time" and run every time. A task with no declared outputs cannot be skipped. Undeclared input = wrongly up-to-date; declared non-input = needless reruns. Tasks with validation warnings run with no optimizations (never up-to-date, cached, incremental). [official doc] https://docs.gradle.org/current/userguide/incremental_build.html
- Common caching doc says "avoid `outputs.upToDateWhen`" for logic based on task outcome. [official doc] https://docs.gradle.org/current/userguide/common_caching_problems.html
- Exec/JavaExec declare no outputs by default so never up-to-date; env vars that change every build kept Exec perpetually out of date (fix: `@Internal`). [issue, 2016, **OLD**] https://issues.gradle.org/browse/GRADLE-3404 and https://issues.gradle.org/browse/GRADLE-3528 (search snippets)
- `Exec.getArgumentProviders()` lets tool args be modeled as nested inputs. [official doc] https://docs.gradle.org/current/userguide/incremental_build.html
- Download tasks: no practitioner report on up-to-date behavior of download tasks was found.

## Q3. Configuration cache

- Official: processes at configuration time (`ProcessBuilder`, `Runtime.exec`, `ExecOperations.exec`) are reported as problems; supported route is `providers.exec`/`providers.javaexec` or a `ValueSource` with injected `ExecOperations` (usable at configuration time). `providers.exec` and `fileContents` are tracked as configuration inputs. Build-service instances are not cached, only parameters; a service created at configuration time is destroyed after that phase and may be created twice. A `BuildServiceProvider` cannot drive a `ValueSource` read at configuration time. [official doc] https://docs.gradle.org/current/userguide/configuration_cache_requirements.html
- Gradle 9: non-supported provider kinds on a build service (even `registerIfAbsent(...).map { it }`) now emit a CC problem; earlier silently ignored. [official doc, via search snippet] https://docs.gradle.org/9.9.0/userguide/configuration_cache_status.html
- Practitioner confusion about what is allowed at configuration time; community answers: `System.getenv()` makes the value part of the CC key, a provider does not; reading all env vars invalidates on any change; use prefixed provider or `ValueSource`. No Gradle staff replied; docs called unclear. [forum, Aug 2025] https://discuss.gradle.org/t/understanding-what-we-can-do-at-configuration-time-while-staying-configuration-cache-compatible/51404
- `Project.exec`/`javaexec` removed in Gradle 9.0.0 (2025-07-31). Migration friction: `providers.exec` compiles but does not behave like old `exec` (output not echoed, lazy, must be triggered); feature request closed as duplicate of an open "reduce ceremony for services" issue; workaround is injected `ExecOperations`. [forum, Jul-Oct 2025] https://discuss.gradle.org/t/replacing-deprecated-project-exec-in-dofirst-dolast/51381 ; removal list: https://docs.gradle.org/current/userguide/upgrading_major_version_9.html
- Plugin in the wild broken by 9.x until `ExecOperations` injected. [issue/PR] https://github.com/MatrixDev/GradleAndroidRustPlugin/pull/10 (search snippet)
- Isolated Projects: incubating since Gradle 9.7.0, still opt-in and "not yet recommended for production"; plugin-publish plugin 2.2.1 warns when publishing without a compatibility declaration (`compatibility { features { ... } }`); Gradle 9.9 restricts `BuildServiceRegistry.getRegistrations` to `findByName`. [official doc/newsletter, 2026] https://docs.gradle.org/current/userguide/isolated_projects.html , https://docs.gradle.org/9.7.1/release-notes.html , https://newsletter.gradle.org/2026/05
- BuildService with external process: no official guidance that `close()` reliably stops a spawned process; community reports spawned processes survive Ctrl-C. [forum] https://discuss.gradle.org/t/cleanup-after-ctrl-c/41203 and docs https://docs.gradle.org/current/userguide/build_services.html (search snippets; threads not fetched)

## Q4. Downloads inside a build

- **Ivy-repository trick:** node-gradle-plugin downloads Node via an Ivy repo with `metadataSources { artifact() }`. Breaks under centralized repository declarations (`PREFER_SETTINGS`/`FAIL_ON_PROJECT_REPOS`): user must declare the Ivy repo in settings and set `distBaseUrl = null`. Plugin auto-propagates Gradle proxy to npm/yarn. FAQ is silent on offline and configuration cache. [issue/doc] https://github.com/node-gradle/gradle-node-plugin/blob/main/docs/faq.md and https://github.com/node-gradle/gradle-node-plugin/issues/134
- Gradle forum: Ivy resolver direct use "discouraged"; a fake Ivy repo puts binaries in the dependency cache, which gives caching, locking and offline for free but ties to repository config. [forum, **OLD**] https://discuss.gradle.org/t/dependency-from-an-arbitrary-url-again/7359
- Official doc for single-artifact fetch via `@extension` / `artifact()` metadata. [official doc] https://docs.gradle.org/current/userguide/how_to_resolve_specific_artifacts.html
- **Artifact transforms:** official doc says transforms on external modules run at execution time, can be cached (`@CacheableTransform`, needs `@PathSensitive` on `@InputArtifact`), parameters must be managed properties. The page says nothing about downloading, external tools or configuration cache. No practitioner report of transform-based tool provisioning was found. [official doc] https://docs.gradle.org/current/userguide/artifact_transforms.html
- **Custom download task:** a forum answer says you cannot put the file in Gradle's dependency cache that way, so locking/offline/checksum are yours to build. [forum, **OLD**] https://discuss.gradle.org/t/dependency-from-an-arbitrary-url-again/7359
- Locking: dependency cache uses file locks safe for concurrent Gradle processes only if they can communicate (often false in containers). Lock timeouts reported by long-held locks; mostly 2013-2017 threads. [official doc + forum, **OLD**] https://docs.gradle.org/current/userguide/dependency_caching.html ; https://discuss.gradle.org/t/timeout-waiting-to-lock-artifact-cache/2545
- Offline: `--offline` uses cached modules only and fails if missing; `GRADLE_RO_DEP_CACHE` for read-only shared cache. [official doc] https://docs.gradle.org/current/userguide/dependency_caching.html
- Checksums: no practitioner source on checksum verification in tool-download plugins was found (gap).
- Shared external store (outside Gradle user home): no report found.

## Q5. Plugin compatibility

- Embedded Kotlin: Gradle forces its own kotlin-stdlib at runtime; plugin must be compatible; options include limiting API level or relocating the stdlib. [official doc] https://cookbook.gradle.org/plugin-development/kotlin-plugins (search snippet; direct fetch 404)
- Gradle blog (2026-06-12): 9.6.0 embeds Kotlin 2.3.21, build-logic language level 2.2 since 9.0.0 (was 1.8 across 8.x); newer syntax (e.g. `data object`) fails on Gradle 8.10; multiple Kotlin versions on classpath warn; boundary owned by Kotlin team. [blog] https://blog.gradle.org/three-kotlin-versions-in-a-gradle-project
- `kotlin-dsl` plugin pins api/language version to the Gradle matrix; use `org.jetbrains.kotlin.jvm` for wider backward range. [official doc/forum] https://cookbook.gradle.org/plugin-development/kotlin-plugins
- TestKit: same Gradle range as Tooling API; `withPluginClasspath()` is incompatible with plugins using `compileOnly` to depend on another plugin's API; mixed Kotlin plugin versions cause metadata-version errors (Kotlin 1.4.1 vs 1.6.0 era). [official doc + slack, **OLD**] https://docs.gradle.org/current/userguide/test_kit.html ; https://slack-chats.kotlinlang.org/t/8384799/has-anyone-else-seen-this-issue-when-trying-to-test-a-plugin
- Matrix helpers: gradle-stutter (ajoberstar), gradletest (ysb33r), testkit-plugins (toast). [repos; age unknown] https://github.com/open-toast/testkit-plugins ; https://awesome.ecosyste.ms/projects/github.com%2Fajoberstar%2Fgradle-stutter
- JSON-library/stdlib conflicts: Dokka removed Kotlin stdlib from its plugin dependencies because Gradle supplies its own. [PR] https://github.com/Kotlin/dokka/pull/2543 (search snippet). No source found on shading/relocating JSON libraries specifically (gap).
- Gradle 9 plugin breakage: upgrade guide warns plugins using removed internals break. [official doc] https://docs.gradle.org/current/userguide/upgrading_major_version_9.html
- Kotlin DSL vs Groovy: Gradle APIs take `Action`; Closure overloads are Groovy helpers; plugins exposing `Closure` or dynamic Groovy semantics need extra work in Kotlin DSL; lazy `=` assignment for `Property` default since 8.2. [official doc/blog] https://docs.gradle.org/current/userguide/migrating_from_groovy_to_kotlin_dsl.html ; https://blog.gradle.org/simpler-kotlin-dsl-property-assignment ; https://discuss.gradle.org/t/closure-vs-action/37806

## Q6. Java vs Kotlin vs Groovy for the plugin

- Gradle docs recommend a statically typed language (Java or Kotlin) to reduce binary-incompatibility risk, and statically compiled Groovy if Groovy. [official doc] https://docs.gradle.org/current/userguide/implementing_gradle_plugins.html
- Java plugin has no stdlib dependency, so avoids stdlib/language-level conflicts; this is the search tool's inference, not an author report. Caveat: only holds if no Kotlin-compiled dependency. [inference] see Q5 sources.
- A Kotlin plugin hit `SAXParserFactory` class conflict on JDK 17 that did not occur under `compileJava`. [forum, 2022, **OLD**] https://discuss.gradle.org/t/class-conflicts-when-writing-kotlin-plugin-with-recent-jdk/43252
- Kotlin plugin authors on Gradle 9 report friction around Kotlin version compatibility (one reply: 2.0.21 not compatible with Gradle 9). [slack, 2025] https://slack-chats.kotlinlang.org/t/29212543/hello-we-re-testing-gradle-9-rc1-internally-where-we-re-stil
- Build-time comparison: no source found (gap). First-hand "why I wrote my plugin in Java" posts: none found.

## Q7. Publishing in 2026

- OSSRH sunset 2025-06-30; no official Gradle plugin for the Central Portal; community options listed: vanniktech, GradleUp/nmcp, others. [official doc] https://central.sonatype.org/publish/publish-portal-gradle ; https://central.sonatype.org/news/20250326_ossrh_sunset/
- Gradle cookbook: vanniktech for default flow, nmcp (stages publications and uploads a zip to the Portal API) for custom flow. [official doc] https://cookbook.gradle.org/integrations/maven-central/publishing ; https://github.com/GradleUp/nmcp
- Migration write-up (2025-06-30): same email as OSSRH account; self-service only for namespaces with <=6 publishers and no parent/child; plain `maven-publish` creates a staging repo, so the Portal deployments page stays empty until manual API calls; "Publish" takes ~15 min; unpublished deployment can be consumed for testing. Signing not covered. [blog] https://www.endoflineblog.com/migrate-maven-central-publishing-to-central-portal-for-a-gradle-project
- Kotlin Slack: vanniktech made migration "not that bad"; Portal shows no download stats. [slack, 2025] https://slack-chats.kotlinlang.org/t/27557449/has-anyone-here-been-through-the-migration-process-for-their?t=v2 (search snippet)
- Signing failures: one Slack thread reports artifacts "signed incorrectly" and rejected; answer not read (429). [slack, 2025] https://slack-chats.kotlinlang.org/t/27620975/i-m-having-some-issues-with-the-vanniktech-maven-publish-plu . Sigstore signature validation via Portal announced 2025-01-28. [news, **OLD**] https://central.sonatype.org/news/20250128_sigstore_signature_validation_via_portal/
- 2026 tier change: publishing limits and Publisher Pro start 2026-10-01 (moved from earlier); Pro required if volume exceeds free thresholds OR any artifact is "commercial nature" (explicitly includes service-dependent SDKs, generated clients, build tooling, developer tools distributed with a commercial offering); community OSS stays free; being company-maintained alone is not commercial; numeric thresholds are in the limits doc, not the post. [news, 2026-09-08] https://central.sonatype.org/news/20260908_publisher_tiers_commercial_use/ ; [news, 2026-07-16] https://central.sonatype.org/news/20260716_publisher_pro_update/ ; limits: https://central.sonatype.org/publish/maven-central-publishing-limits/
- Conflicting date: a Hacker News-mirrored copy says hard enforcement 2026-08-11; Sonatype's own later posts say 2026-10-01. [mirror] https://hackernews-dynamic.seasondane.workers.dev/news/48566882 (as listed in search result, not opened); the official posts are newer.
- Plugin Portal: current docs (Gradle 9.9) use plugin-publish 2.2.1, `publishPlugins --validate-only`, marker artifact required for plugins DSL. [official doc] https://docs.gradle.org/current/userguide/publishing_gradle_plugins.html
- Plugin Portal failures: "already in DB with a different hash" after delete-and-republish; only route was an issue on gradle/plugin-portal-requests (no resolution shown); similar threads 2019-2022. [forum, Dec 2024, borderline age] https://discuss.gradle.org/t/cant-publish-plugin-artifact-exists-in-db/50014
- Older: marker POM pointed to wrong version when plugin and artifact versions differed; signed `.asc` upload rejected. [forum, **OLD**] https://discuss.gradle.org/t/plugin-marker-artifact-fixes-deployed-to-plugin-portal/27763 ; https://discuss.gradle.org/t/gradle-publish-plugin-fails-if-the-artifacts-are-signed/9197
- Plugin-publish compatibility declaration for configuration cache since 2.1.0; for Isolated Projects warn-if-missing at 2.2.1. [newsletter] https://newsletter.gradle.org/html/2026-03-19-March2026/index.html

## Q8. Kotlin and Groovy callers of a Java library

- Kotlin docs: supports `@Nullable`, `@NonNull`, `@NullMarked`, `@NullUnmarked`; "By default, the Kotlin compiler reports nullability mismatches for JSpecify annotations as errors"; `-Xjspecify-annotations=strict|warn|ignore`. Type variables stay null-agnostic. [official doc] https://kotlinlang.org/docs/_llms/java-interop.txt
- CONTRADICTION: JSpecify wiki says Kotlin yields warnings by default and does not recognise `@NonNull`/`@NullUnmarked`; Truth maintainers (2024) expected warnings until Kotlin 2.1. The Kotlin doc above (current) says errors and lists those annotations. Wiki likely stale. [wiki/commit] https://github.com/jspecify/jspecify/wiki/adoption ; https://github.com/google/truth/commit/ee680cbaf
- KotlinConf 2025 talk (Google engineer): Kotlin 2.1.0 treats JSpecify-annotated Java as null-safe. Slides not readable by fetch; claim via search snippet. [talk, 2025-05] https://resources.jetbrains.com/storage/products/kotlinconf-2025/may-23/JSpecify_%20Java%20Nullness%20Annotations%20and%20Kotlin%20_%20David%20Baker.pdf
- Spring Framework 7 / Spring Data 4 adopted JSpecify; docs say Kotlin maps them to Kotlin null safety. [official doc, 2025-26] https://docs.spring.io/spring-framework/reference/core/null-safety.html
- JetBrains IDE blog (2025-11): warning noise after a library adopted JSpecify with generics-aware handling. Page 403; claim via search snippet only. [blog] https://blog.jetbrains.com/idea/2025/11/one-could-simply-add-nullability-check-support-without-even-noticing-it/
- `Optional`: Kotlin forum voices say omit it from Java APIs for Kotlin callers; Android interop guide says annotate every public type; O'Reilly book: `Optional<T>` to `T` later is breaking while `T?` to `T` is compatible; Square blog: nullability makes Optional "all but diminished". Kotlin stdlib has `kotlin.jvm.optionals` helpers. [forum/book/blog; forum thread old] https://discuss.kotlinlang.org/t/java-api-design-for-kotlin-consumption-optional-or-null/2455 ; https://developer.squareup.com/blog/an-optionals-place-in-kotlin/ ; https://kotlinlang.org/api/core/kotlin-stdlib/kotlin.jvm.optionals/
- SAM: Java accepts lambda calls Kotlin rejects when several overloads take different SAM types (RxJava 2 the worst case); forum fixes are casts/renames. [forum/book, **OLD**] https://discuss.kotlinlang.org/t/sam-type-inference-if-multiple-method-overloads-accept-a-fitting-sam-type/12149 ; https://discuss.kotlinlang.org/t/dealing-with-overload-resolution-ambiguity/4818
- Groovy SAM: GEP-12 says if several overloads could take SAM coercion, selection fails; a Closure passed where `Runnable`/`Callable` overload exists prefers the non-coercing overload. Groovy 5 narrows 0/1-arg SAM matching (GROOVY-10905); GROOVY-11094 closed "Information Provided". [GEP/issue] https://groovy.apache.org/wiki/GEP-12.html ; https://issues.apache.org/jira/browse/GROOVY-10905 ; https://issues-test.apache.org/jira/browse/GROOVY-11094
- Groovy sealed types: GEP-13 enforces sealed on coercion paths; switch exhaustiveness still open. [GEP] https://groovy.apache.org/wiki/GEP-13.html
- Java records from Kotlin: components read as properties by name. `@JvmRecord` on an existing Kotlin class is binary-incompatible. [official doc] https://kotlinlang.org/docs/jvm-records.html
- Not found: first-hand reports of Java records from Groovy 4/5, builders-vs-setters from Kotlin, checked exceptions from Kotlin (Kotlin has none; no source needed or found).

## Q9. Wrapping a CLI via ProcessBuilder

- Un-drained stdout/stderr fill OS buffers and block the child; fixes: reader threads or `redirectErrorStream(true)`. [blog] https://levelup.gitconnected.com/java-processbuilder-deadlocks-zombies-and-the-64kb-wall-8f754bc15bbc (via search snippet; page not read); [blog] https://dzone.com/articles/java-processbuilder-deadlocks-zombies
- Windows: unclosed stdin and un-EOF'd pipes cause hangs (Arquillian). [issue] https://issues.redhat.com/browse/ARQ-1600
- Windows `.bat`/`.cmd`: CreateProcess implicitly spawns cmd.exe; cmd quoting has no way to encode some literal quotes; JDK-8250568 quoting change caused regressions; BatBadBut (CVE-2024-3566) lists Java as "won't fix". JEP 8263697 safer process launch is Draft. [JEP/blog/mailing list] https://openjdk.org/jeps/8263697 ; https://flatt.tech/research/posts/batbadbut-you-cant-securely-execute-commands-on-windows/ ; https://mail.openjdk.org/pipermail/core-libs-dev/2022-January/085457.html (2022, **OLD**)
- Process trees: `destroyForcibly()` terminates one process only; descendants survive (JDK-8056139); Windows tree kill needs `taskkill /T` or a kill-on-close job object; no source verified `ProcessHandle.descendants()` behavior after the intermediate `cmd.exe` exits. [issue/forum] https://bugs.openjdk.org/browse/JDK-8056139 ; https://gitlab.com/gitlab-org/gitlab-runner/-/merge_requests/1797 ; https://forums.swift.org/t/review-3rd-sf-0007-subprocess/78078/63
- `inheritIO()` problem on Windows exists in a JDK issue. [issue] https://bugs.openjdk.org/browse/JDK-8366736 (title only seen)
- Gradle daemon holding handles on Windows: many threads about locked jars/dirs; a badly written plugin was the culprit in one case; workaround `--stop` / `--no-daemon`; none are specific to child processes. [forum, mostly **OLD**] https://discuss.gradle.org/t/gradle-daemon-keeps-locking-intermediate-files-preventing-builds/38004 ; https://discuss.gradle.org/t/the-gradle-daemon-prevents-a-clean/2473
- Environment inheritance war stories: none found (gap).

## Technology Landscape

### Trending
| Pattern | Signal | Note |
|---|---|---|
| Configuration cache as preferred mode | Gradle 2025 newsletter | `providers.exec`, `ValueSource`, injected `ExecOperations` |
| JSpecify `@NullMarked` | Kotlin docs default `strict`; Spring 7 | See contradiction in Q8 |
| Compatibility declarations at plugin publish | plugin-publish 2.1.0/2.2.1 | CC and Isolated Projects |

### Established
| Pattern | Status | Notes |
|---|---|---|
| Ivy repo with `artifact()` metadata for tool downloads | Used by node-gradle-plugin | Conflicts with centralized repo modes |
| Classifier-per-platform binary artifact (protoc) | Long-standing | M1 classifier issue |
| TestKit plus version matrix | Standard | `compileOnly` caveat |

### Emerging
| Pattern | Signal | Note |
|---|---|---|
| Isolated Projects | Incubating in 9.7 | Not production-recommended |
| Central Portal Publisher Pro / commercial-nature rule | Effective 2026-10-01 | SDK and build tooling named |
| Gradle-managed universal cache (Develocity) | Late 2025 | Vendor product |

### Declining
| Pattern | Signal | Note |
|---|---|---|
| `Project.exec`/`javaexec` | Removed 9.0.0 | |
| OSSRH staging | EOL 2025-06-30 | |
| Direct Ivy resolver use | Forum "discouraged" (**OLD**) | Still used via `artifact()` trick |

## Sources
See inline URLs. Types: Gradle user guide and release notes (official), discuss.gradle.org (forum), Kotlin Slack archive (slack), Sonatype news (news), blog.gradle.org and endoflineblog (blog), KotlinConf 2025 slides (talk).
