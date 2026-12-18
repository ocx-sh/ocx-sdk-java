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

// C-405: the module of the guide examples. It is never published and runs under no Error Prone, NullAway, Checkstyle,
// coverage floor or dependency gate (agentic/rules/java-library.md), as :ocx-sdk-consumers does not.
//
// The three languages hold examples of the same names (StartLibrary.java, StartLibrary.kt, StartLibrary.groovy), and a
// Java class and a Groovy script of one name cannot share a class path. Each language is therefore its own source set
// over its own directory below src/docs, and a test loads one set's classes in a class loader of its own.
val docsJava = sourceSets.create("docsJava")
val docsKotlin = sourceSets.create("docsKotlin")
val docsGroovy = sourceSets.create("docsGroovy")
docsJava.java.setSrcDirs(listOf("src/docs/java"))
docsKotlin.java.setSrcDirs(emptyList<String>())
docsGroovy.java.setSrcDirs(emptyList<String>())
docsGroovy.groovy.setSrcDirs(listOf("src/docs/groovy"))
kotlin.sourceSets.named("docsKotlin") { kotlin.setSrcDirs(listOf("src/docs/kotlin")) }
val docSets = mapOf("java" to docsJava, "kotlin" to docsKotlin, "groovy" to docsGroovy)

// The SDK jar comes from the property `ocx.sdk.jar` as in :ocx-sdk-consumers, so a proof run can use any other build.
val sdkJar = providers.gradleProperty("ocx.sdk.jar")

dependencies {
    (docSets.values + sourceSets.test.get()).forEach { set ->
        val implementation = set.implementationConfigurationName
        if (sdkJar.isPresent) {
            add(implementation, files(sdkJar.map { file(it) }))
        } else {
            add(implementation, project(":ocx-sdk"))
        }
        add(implementation, libs.jspecify)
    }
    add(docsGroovy.implementationConfigurationName, libs.groovy)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.groovy)
    testRuntimeOnly(libs.junit.platform.launcher)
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

// C-405: the tests tagged `docs` run the examples and need the binary; no other Test task runs them.
tasks.withType<Test>().configureEach {
    useJUnitPlatform { excludeTags("docs") }
    systemProperty(
        "ocx.docs.dir",
        rootProject.layout.projectDirectory
            .dir("docs")
            .asFile.path,
    )
}

val docsTest =
    tasks.register<Test>("docsTest") {
        group = "verification"
        description = "Runs the guide examples, tagged docs, on Temurin 17 against the binary named by OCX_SDK_TEST_BINARY."
        testClassesDirs = tasks.test.get().testClassesDirs
        classpath = tasks.test.get().classpath
        useJUnitPlatform {
            includeTags("docs")
            // A java.util set: the Kotlin empty-set singleton cannot reach the test worker (no Kotlin stdlib there).
            setExcludeTags(HashSet<String>())
        }
        javaLauncher =
            javaToolchains.launcherFor {
                languageVersion = JavaLanguageVersion.of(17)
                vendor = JvmVendorSpec.ADOPTIUM
            }
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
        val binary = providers.environmentVariable("OCX_SDK_TEST_BINARY").orElse("")
        inputs.property("OCX_SDK_TEST_BINARY", binary)
        doFirst {
            if (binary.get().isEmpty()) {
                throw GradleException("OCX_SDK_TEST_BINARY is not set; run `task test:docs`, which sets it from the ocx.toml binding.")
            }
        }
        // The test JVM finds the binary the way a program does: through the pin variable.
        environment("OCX_BINARY_PIN", binary.get())
        // A proxy variable of the host must not carry the loopback download of the mirror example elsewhere.
        listOf("HTTPS_PROXY", "https_proxy", "ALL_PROXY", "all_proxy").forEach { environment(it, "") }
        // The adopt example names no cache directory, so the SDK finds its default one: keep it below the build directory on Linux and Windows.
        // macOS reads HOME, which this task leaves alone: a new HOME would also move the ocx home of the child.
        val cacheHome =
            layout.buildDirectory
                .dir("docs-cache")
                .get()
                .asFile.path
        environment("XDG_CACHE_HOME", cacheHome)
        environment("LOCALAPPDATA", cacheHome)
        docSets.forEach { (language, set) ->
            dependsOn(set.classesTaskName)
            systemProperty("ocx.docs.classes.$language", set.output.classesDirs.asPath)
        }
        // The class loader of an example finds the Kotlin and Groovy runtimes through the test class path: the libraries
        // of the sets, never their own classes, which a parent-first load would take for every language.
        classpath += (docsKotlin.runtimeClasspath - docsKotlin.output) + (docsGroovy.runtimeClasspath - docsGroovy.output)
    }

val compileExamples =
    tasks.register("compileExamples") {
        group = "build"
        description = "Compiles the Java, Kotlin and Groovy examples against the SDK jar."
        dependsOn(docSets.values.map { it.classesTaskName })
    }

tasks.named("lint") {
    dependsOn(compileExamples)
}
