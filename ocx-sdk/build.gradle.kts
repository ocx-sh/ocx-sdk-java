import com.github.spotbugs.snom.Confidence
import com.github.spotbugs.snom.Effort
import java.util.HashSet

// Buildscript classpaths are not covered by lockAllConfigurations(), so this one is locked by name (C-021).
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    id("ocx.java-conventions")
    id("ocx.coverage-floor")
    id("ocx.api-compat")
    id("ocx.api-data")
    id("ocx.test-repo")
    id("ocx.publishing")
    alias(libs.plugins.spotbugs)
}

dependencies {
    // ADR 0001 recommends compileOnlyApi: Gradle callers compile against the annotations,
    // and neither the runtime classpath nor the POM runtime scope gains an entry (JAVA-API-15).
    compileOnlyApi(libs.jspecify)
    // The nullness snapshot test reads the TYPE_USE annotations by reflection, so their classes must load at test run time.
    testRuntimeOnly(libs.jspecify)
    spotbugsPlugins(libs.find.sec.bugs)
}

// C-251, JAVA-LINT-10: SpotBugs with find-sec-bugs over the main source set, limited by the include filter to the three
// hand packages. The generated tree is out of scope because `sdkgen:check` owns its bytes; the exclude filter lists every
// accepted false positive with a reason. A finding fails the build. The plugin's extension has no
// source-set property, so `runOnCheck` is off, which keeps the task for the test source set (`spotbugsTest`) out of
// `check`; the main task is attached to `lint` and `check` below.
spotbugs {
    toolVersion = libs.versions.spotbugs.asProvider()
    effort = Effort.MAX
    reportLevel = Confidence.LOW
    runOnCheck = false
    includeFilter = rootProject.layout.projectDirectory.file("config/spotbugs/include.xml")
    excludeFilter = rootProject.layout.projectDirectory.file("config/spotbugs/exclude.xml")
}

tasks.named("lint") {
    dependsOn(tasks.named("spotbugsMain"))
}

tasks.named("check") {
    dependsOn(tasks.named("spotbugsMain"))
}

// The generated tree is the output of ocx-sdkgen, committed and compiled as a second source directory of `main`
// (C-160). The property swaps the directory for a proof run; a relative value resolves against this project.
val generatedPath = providers.gradleProperty("ocx.generated.dir").orElse("src/generated/java")
val generatedDir = generatedPath.map { layout.projectDirectory.dir(it) }

sourceSets.main {
    java.srcDir(generatedDir)
}

// JAVA-LINT-03, ADR 0001 (JAVA-CORE-01): the bytes of the generated tree belong to ocx-sdkgen, and the regenerate-and-diff
// gate is their format gate, so a style tool must not see them. Checkstyle reads the source directories of `main` except
// the generated one, wherever the property points it. Error Prone, NullAway, javac -Werror and doclint still cover it.
val generatedFile = generatedDir.get().asFile
tasks.named<Checkstyle>("checkstyleMain") {
    setSource(
        files(
            sourceSets.main
                .get()
                .java.srcDirs - generatedFile,
        ),
    )
    include("**/*.java")
}

// The white-box tests read the two source roots to compare them with the module descriptor (ModuleExportsTest).
// Test tasks run in the project directory, so the paths stay relative and the cache key does not hold a checkout path.
tasks.withType<Test>().configureEach {
    systemProperty("ocx.generated.dir", generatedPath.get())
    systemProperty("ocx.main.java.dir", "src/main/java")
    inputs
        .dir(generatedDir)
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("generatedSources")
}

// C-165: the conformance corpus is a declared input of every test task. The caller's SDKGEN_CORPUS wins over the vendored
// directory, so the tests read the corpus the generator ships when a developer points at it. A relative value resolves
// against this project, which is the working directory of a test task.
// The tags of the tiers that need a binary. `Bindings` in the test sources holds the same three strings.
val binaryTags = listOf("real-binary", "provision", "integration")

val corpusDir = providers.environmentVariable("SDKGEN_CORPUS").orElse("src/test/resources/conformance")

tasks.withType<Test>().configureEach {
    environment("SDKGEN_CORPUS", corpusDir.get())
    inputs
        .dir(corpusDir.map { file(it) })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("corpus")
    // The tag split: the tests that start a real `ocx` binary run in their own task and never in `test` or a JDK leg.
    // TierWiringTest reads the two properties, so the list the build excludes is the list the tests expect.
    systemProperty("ocx.real-binary.included", "false")
    systemProperty("ocx.excluded.tags", binaryTags.joinToString(","))
    systemProperty("ocx.included.tags", "")
    useJUnitPlatform { excludeTags(*binaryTags.toTypedArray()) }
}

// The three values of one binding of scripts/run_bindings.py are declared inputs, and the task is never up to date and
// never cached: it runs against an external binary whose bytes Gradle does not track, so a rebuilt binary at the same
// path and version must still run the suite. An unset variable is an empty value.
val binaryEnvNames = listOf("OCX_SDK_TEST_BINARY", "OCX_SDK_TEST_EXPECT", "OCX_SDK_TEST_CORE")

tasks.register<Test>("realBinaryTest") {
    group = "verification"
    description = "Runs the tests tagged real-binary against the ocx binary named by OCX_SDK_TEST_BINARY."
    testClassesDirs = tasks.test.get().testClassesDirs
    classpath = tasks.test.get().classpath
    systemProperty("ocx.real-binary.included", "true")
    systemProperty("ocx.included.tags", "real-binary")
    systemProperty("ocx.excluded.tags", "")
    useJUnitPlatform {
        includeTags("real-binary")
        // A java.util set: the Kotlin empty-set singleton cannot reach the test worker (no Kotlin stdlib there).
        setExcludeTags(HashSet<String>())
    }
    javaLauncher =
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
            vendor = JvmVendorSpec.ADOPTIUM
        }
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
    outputs.upToDateWhen { false }
    outputs.cacheIf { false }
    binaryEnvNames.forEach { name ->
        val value = providers.environmentVariable(name).orElse("")
        inputs.property(name, value)
        environment(name, value.get())
    }
}

// The two tiers of C-250 follow the same shape as `realBinaryTest`: one tag each, the variables of the tier as declared
// inputs (an unset variable is an empty value, and the tier's tests fail with the message that names
// `task test:integration`), and a task that is never up to date and never cached because it runs an external binary.
fun registerBinaryTier(
    name: String,
    tag: String,
    variables: List<String>,
) {
    tasks.register<Test>(name) {
        group = "verification"
        description = "Runs the tests tagged $tag against the binaries named by ${variables.joinToString(", ")}."
        testClassesDirs = tasks.test.get().testClassesDirs
        classpath = tasks.test.get().classpath
        systemProperty("ocx.included.tags", tag)
        systemProperty("ocx.excluded.tags", binaryTags.filter { it != tag }.joinToString(","))
        useJUnitPlatform {
            includeTags(tag)
            // A java.util set: the Kotlin empty-set singleton cannot reach the test worker (no Kotlin stdlib there).
            setExcludeTags(HashSet(binaryTags.filter { it != tag }))
        }
        javaLauncher =
            javaToolchains.launcherFor {
                languageVersion = JavaLanguageVersion.of(25)
                vendor = JvmVendorSpec.ADOPTIUM
            }
        extensions.configure<JacocoTaskExtension> { isEnabled = false }
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
        variables.forEach { variable ->
            val value = providers.environmentVariable(variable).orElse("")
            inputs.property(variable, value)
            environment(variable, value.get())
        }
    }
}

registerBinaryTier("provisionTest", "provision", listOf("OCX_SDK_TEST_BINARY", "OCX_SDK_TEST_REFUSED_BINARY"))
registerBinaryTier("integrationTest", "integration", listOf("OCX_SDK_TEST_BINARY", "OCX_SDK_TEST_EXPECT", "OCX_SDK_TEST_CORE"))

// C-168: one publication of the Java component under sh.ocx:ocx-sdk. The convention `ocx.test-repo` registers it as
// `mavenJava` and adds the file repository the plugin's functional tests read. The convention `ocx.publishing` adds the metadata, the signing and the staging repository.
