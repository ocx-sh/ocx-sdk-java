import java.util.HashSet

plugins {
    id("ocx.java-conventions")
    id("ocx.coverage-floor")
    id("ocx.api-compat")
    `maven-publish`
}

dependencies {
    // ADR 0001 recommends compileOnlyApi: Gradle callers compile against the annotations,
    // and neither the runtime classpath nor the POM runtime scope gains an entry (JAVA-API-15).
    compileOnlyApi(libs.jspecify)

    // The Kotlin compiler runs in the nullness test (C-125), so a test sees what a Kotlin caller of the class path sees.
    testImplementation(libs.kotlin.compiler.embeddable)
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
val corpusDir = providers.environmentVariable("SDKGEN_CORPUS").orElse("src/test/resources/conformance")

tasks.withType<Test>().configureEach {
    environment("SDKGEN_CORPUS", corpusDir.get())
    inputs
        .dir(corpusDir.map { file(it) })
        .withPathSensitivity(PathSensitivity.RELATIVE)
        .withPropertyName("corpus")
    // The tag split: the tests that need a real `ocx` binary run in `realBinaryTest` alone.
    systemProperty("ocx.real-binary.included", "false")
    useJUnitPlatform { excludeTags("real-binary") }
}

// The three values of one binding of scripts/run_bindings.py are declared inputs, so a run against another binary,
// another expected version or another core version never counts as up to date. An unset variable is an empty value.
val binaryEnvNames = listOf("OCX_SDK_TEST_BINARY", "OCX_SDK_TEST_EXPECT", "OCX_SDK_TEST_CORE")

tasks.register<Test>("realBinaryTest") {
    group = "verification"
    description = "Runs the tests tagged real-binary against the ocx binary named by OCX_SDK_TEST_BINARY."
    testClassesDirs = tasks.test.get().testClassesDirs
    classpath = tasks.test.get().classpath
    systemProperty("ocx.real-binary.included", "true")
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
    binaryEnvNames.forEach { name ->
        val value = providers.environmentVariable(name).orElse("")
        inputs.property(name, value)
        environment(name, value.get())
    }
}

// C-168: one publication of the Java component under sh.ocx:ocx-sdk. Everything else about publishing is T7's.
publishing {
    publications {
        create<MavenPublication>("sdk") {
            from(components["java"])
        }
    }
}
