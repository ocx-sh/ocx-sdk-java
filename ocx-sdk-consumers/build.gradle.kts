// Buildscript classpaths are not covered by lockAllConfigurations(), so this one is locked by name (C-021).
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    id("ocx.consumer-conventions")
    alias(libs.plugins.kotlin.jvm)
}

// C-166: four source sets of caller code, each compiled against the SDK jar on the class path, never the module path.
// A pipeline replaces only the sources under src/<set>/; this file and the task name `compileCallers` stay.
val java17Callers = sourceSets.create("java17Callers")
val java21Callers = sourceSets.create("java21Callers")
val kotlinCallers = sourceSets.create("kotlinCallers")
val groovyCallers = sourceSets.create("groovyCallers")
val callerSets = listOf(java17Callers, java21Callers, kotlinCallers, groovyCallers)

// The SDK jar comes from the property `ocx.sdk.jar`, so a proof run can compile the callers against any other build of
// the SDK; the default is the jar of :ocx-sdk. JSpecify is named too, because a jar given by path carries no metadata
// and Kotlin reads nullness from those annotations on the class path.
val sdkJar = providers.gradleProperty("ocx.sdk.jar")

dependencies {
    (callerSets + sourceSets.test.get()).forEach { set ->
        val implementation = set.implementationConfigurationName
        if (sdkJar.isPresent) {
            add(implementation, files(sdkJar.map { file(it) }))
        } else {
            add(implementation, project(":ocx-sdk"))
        }
        add(implementation, libs.jspecify)
    }
    add(groovyCallers.implementationConfigurationName, libs.groovy)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.groovy)
    // A test fixture compiles Kotlin snippets in-process.
    testImplementation(libs.kotlin.compiler.embeddable)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The Java 21 callers use a language feature of Java 21; the toolchain stays Temurin 25, so the lint job needs no
// other JDK.
tasks.named<JavaCompile>(java21Callers.compileJavaTaskName) {
    options.release = 21
}

// C-250: the tests that start a real binary are tagged `consumer`. No other Test task runs them; `consumerTest` runs
// them alone and declares the variable that names the binary. An unset variable is an empty value, and the test's
// own guard (ConsumerBinary) fails with the message that names `task test:integration`.
tasks.withType<Test>().configureEach {
    useJUnitPlatform { excludeTags("consumer") }
}

val consumerTest =
    tasks.register<Test>("consumerTest") {
        group = "verification"
        description = "Runs the tests tagged consumer against the ocx binary named by OCX_SDK_TEST_BINARY."
        testClassesDirs = tasks.test.get().testClassesDirs
        classpath = tasks.test.get().classpath
        useJUnitPlatform {
            includeTags("consumer")
            // A java.util set: the Kotlin empty-set singleton cannot reach the test worker (no Kotlin stdlib there).
            setExcludeTags(HashSet<String>())
        }
        javaLauncher =
            javaToolchains.launcherFor {
                languageVersion = JavaLanguageVersion.of(25)
                vendor = JvmVendorSpec.ADOPTIUM
            }
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
        val binary = providers.environmentVariable("OCX_SDK_TEST_BINARY").orElse("")
        inputs.property("OCX_SDK_TEST_BINARY", binary)
        environment("OCX_SDK_TEST_BINARY", binary.get())
    }

// The Kotlin sources of the consumer tests compile with every warning an error, so a JSpecify nullness mismatch against
// the SDK's hand layer fails the build.
tasks.named<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>("compileTestKotlin") {
    compilerOptions { allWarningsAsErrors = true }
}

kotlin {
    jvmToolchain {
        languageVersion = JavaLanguageVersion.of(25)
        vendor = JvmVendorSpec.ADOPTIUM
    }
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

val compileCallers =
    tasks.register("compileCallers") {
        group = "build"
        description = "Compiles the Java 17, Java 21, Kotlin and Groovy callers against the SDK jar."
        dependsOn(
            java17Callers.classesTaskName,
            java21Callers.classesTaskName,
            kotlinCallers.classesTaskName,
            groovyCallers.classesTaskName,
        )
    }

tasks.named("lint") {
    dependsOn(compileCallers)
}
