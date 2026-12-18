import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
    checkstyle
    jacoco
    id("net.ltgt.errorprone")
    id("net.ltgt.nullaway")
    id("ocx.dependency-gate")
}

// C-021: STRICT fails a configuration with no lock state, where the default LENIENT passes silently.
// build-logic/build.gradle.kts sets the same mode for its own classpaths.
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}

// The convention plugin cannot use the generated `libs` accessor, so it reads the root catalog by name.
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    errorprone(catalog.findLibrary("error-prone-core").get())
    errorprone(catalog.findLibrary("nullaway").get())

    // JUnit 6 through its BOM (JAVA-TEST-01); the launcher is declared because Gradle 9 no longer supplies it.
    testImplementation(platform(catalog.findLibrary("junit-bom").get()))
    testImplementation(catalog.findLibrary("junit-jupiter").get())
    testRuntimeOnly(catalog.findLibrary("junit-platform-launcher").get())
}

tasks.test {
    useJUnitPlatform()
}

// The one NullAway setting (JAVA-LINT-04): only `@NullMarked` code is checked. The toolchain is Temurin 25,
// which JAVA-PLAT-03 allows for jspecifyMode without a javac flag.
nullaway {
    onlyNullMarked = true
    jspecifyMode = true
}

// The compile toolchain is Temurin 25; the bytecode floor is 17 (JAVA-PLAT-01).
// Naming the vendor keeps the pick between the two Java 21 packages off Gradle's vendor ranking.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
        vendor = JvmVendorSpec.ADOPTIUM
    }
    // `options.release` alone leaves the published `org.gradle.jvm.version` at the toolchain's 25, so a Java 17 daemon
    // could not resolve the artifact. The target compatibility sets the attribute to the bytecode floor.
    targetCompatibility = JavaVersion.VERSION_17
}

// The one home of -Werror (JAVA-LINT-07): enumerated keys only, never -Xlint:all, no `deprecation`.
tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(
        listOf(
            "-Xlint:this-escape,identity,restricted,removal,missing-explicit-ctor",
            "-Xlint:dangling-doc-comments,output-file-clash,lossy-conversions",
            "-Werror",
        ),
    )
    // Error Prone reaches into javac internals; the forked compiler JVM needs these opens on JDK 17 and later.
    options.isFork = true
    options.forkOptions.jvmArgs!!.addAll(
        listOf(
            "--add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.model=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
        ),
    )
    // The 13 checks of JAVA-LINT-02 (C-014): twelve ship disabled and one is a warning, so each needs a switch.
    options.errorprone.error(
        "DefaultLocale",
        "StringCaseLocaleUsage",
        "EqualsMissingNullable",
        "FieldMissingNullable",
        "VoidMissingNullable",
        "CatchingUnchecked",
        "UnusedException",
        "ConstantPatternCompile",
        "UnnecessaryDefaultInEnumSwitch",
        "InterruptedExceptionSwallowed",
        "BanSerializableRead",
        "BanJNDI",
        "DefaultCharset",
    )
    // The generated union arm EntrySource.Package is a public API name that keeps its spelling (ADR 0001, design section 4).
    options.errorprone.disable("AvoidCommonTypeNames")
}

// Checkstyle is a style gate and never a substitute for Error Prone (JAVA-LINT-01). The ruleset is a committed,
// pruned file named here, never read out of the Checkstyle jar (JAVA-LINT-08); it leaves layout to Spotless.
checkstyle {
    toolVersion = catalog.findVersion("checkstyle").get().requiredVersion
    configFile = rootProject.file("config/checkstyle/checkstyle.xml")
    maxWarnings = 0
}

// Javadoc doclint runs the groups syntax, html, reference and accessibility under -Werror (ADR 0001, section 11).
// `missing` is off: generated getters carry a summary and no @return, and a missing-comment warning is no defect in
// code that ocx-sdkgen owns. Hand-written code is held to the comment rules by Checkstyle and code review instead.
tasks.javadoc {
    (options as StandardJavadocDocletOptions).apply {
        addBooleanOption("Xdoclint:syntax,html,reference,accessibility", true)
        addBooleanOption("Werror", true)
    }
}

// One Test task per JDK leg. Gradle 9 does not wire a custom Test task to the test source set, so each leg reuses the
// classes and classpath of the built-in `test` task; a JVM Test Suite has one target per suite and cannot give
// per-JDK legs. Each leg names its vendor so the pick between the two Java 21 packages never rests on Gradle's ranking,
// and passes the JVM it expects to ToolchainLegTest. A leg whose JDK did not reach Gradle fails at launcher
// resolution, and failOnNoDiscoveredTests (the Gradle 9 default) fails a leg that finds no tests.
val temurin = "Eclipse Adoptium"
val corretto = "Amazon.com Inc."

fun Test.configureLeg(
    feature: Int,
    vendor: JvmVendorSpec,
    vendorName: String,
) {
    group = "verification"
    useJUnitPlatform()
    javaLauncher =
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(feature)
            this.vendor = vendor
        }
    systemProperty("ocx.expected.feature", feature)
    systemProperty("ocx.expected.vendor", vendorName)
    // Coverage is measured on `test` alone (C-019); the other legs would only repeat it on another JVM.
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
}

tasks.test {
    description = "Runs the tests on Temurin 25."
    javaLauncher =
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
            vendor = JvmVendorSpec.ADOPTIUM
        }
    systemProperty("ocx.expected.feature", 25)
    systemProperty("ocx.expected.vendor", temurin)
}

// A failed test prints its whole exception, causes and stack, so a CI log shows more than the assertion line.
tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showCauses = true
        showStackTraces = true
    }
}

val legs =
    mapOf(
        "testJdk17" to Triple(17, JvmVendorSpec.ADOPTIUM, temurin),
        "testJdk21" to Triple(21, JvmVendorSpec.ADOPTIUM, temurin),
        "testJdk26" to Triple(26, JvmVendorSpec.ADOPTIUM, temurin),
        "testCorretto21" to Triple(21, JvmVendorSpec.AMAZON, corretto),
    ).map { (name, leg) ->
        tasks.register<Test>(name) {
            description = "Runs the tests on JDK ${leg.first} (${leg.third})."
            testClassesDirs = tasks.test.get().testClassesDirs
            classpath = tasks.test.get().classpath
            configureLeg(leg.first, leg.second, leg.third)
        }
    }

val testBasic =
    tasks.register("testBasic") {
        group = "verification"
        description = "Runs the tests on Temurin 25 and Temurin 17."
        dependsOn(tasks.test, "testJdk17")
    }

tasks.register("testDeep") {
    group = "verification"
    description = "Runs the tests on every JDK leg."
    dependsOn(tasks.test, legs)
}

// Every later gate attaches itself to `lint`; `check` runs it.
val lint =
    tasks.register("lint") {
        group = "verification"
        description = "Runs every non-test verification of this project."
        dependsOn(tasks.withType<Checkstyle>(), tasks.javadoc)
    }

// Release 0.8.15 is the first to officially support Java 26, the newest JDK of the test matrix; 0.8.16 is current.
// The floor itself lives in ocx.coverage-floor, applied by the library module only.
jacoco {
    toolVersion = "0.8.16"
}

tasks.named("check") {
    dependsOn(lint, testBasic)
}
