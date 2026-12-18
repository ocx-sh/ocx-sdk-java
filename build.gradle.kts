// lockAllConfigurations() skips buildscript classpaths, so this one is locked by name (C-021).
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    base
    alias(libs.plugins.spotless)
}

val modules = listOf(":ocx-sdk", ":ocx-sdk-consumers", ":ocx-gradle-plugin", ":ocx-docs-examples")

// The generated tree of :ocx-sdk; the property swaps it for a proof run (C-160), so the formatter skips wherever it points.
val generatedDir = providers.gradleProperty("ocx.generated.dir").orElse("src/generated/java")

// Spotless is applied once, here: a root-applied plugin reaches the build-logic scripts, and one on sibling
// projects with no parent fails with "Cannot set the value of task ... property 'taskService'".
spotless {
    java {
        target("ocx-sdk/src/**/*.java", "ocx-sdk-consumers/src/**/*.java", "ocx-gradle-plugin/src/**/*.java")
        // JAVA-LINT-03: generated code is the generator's output, never hand-formatted (ADR 0001, JAVA-CORE-01).
        // The regenerate-and-diff gate is its format gate; a reformat would turn that gate red.
        // The functional-test fixtures and snippets hold verbatim guide text, some of it a fragment that is no compilation
        // unit; the formatter would rewrite text that a test compares byte for byte.
        targetExclude(
            "ocx-sdk/src/generated/**",
            "ocx-sdk/${generatedDir.get()}/**",
            "ocx-gradle-plugin/src/functionalTest/fixtures/**",
            "ocx-gradle-plugin/src/functionalTest/snippets/**",
        )
        // AOSP style keeps the four-space indent the generated layer and the hand-written code share.
        // cleanup(false) is written out because google-java-format 2.0.0 turned on non-whitespace rewrites by
        // default (redundant semicolons, empty annotation parentheses, lambda parentheses): the formatter stays a
        // whitespace gate and cannot start disagreeing with Checkstyle on a release bump. Javadoc stays as the
        // author wrote it: reflowing it is prose editing, not layout.
        googleJavaFormat(
            libs.versions.google.java.format
                .get(),
        ).aosp().cleanup(false).formatJavadoc(false)
    }
    kotlinGradle {
        // Named locations only: a `**` glob walks the file system and reaches worktree copies under .agents/.
        target(
            "*.gradle.kts",
            "build-logic/**/*.gradle.kts",
            "ocx-sdk/*.gradle.kts",
            "ocx-sdk-consumers/*.gradle.kts",
            "ocx-gradle-plugin/*.gradle.kts",
            "ocx-docs-examples/*.gradle.kts",
        )
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
    }
    // The Kotlin callers of :ocx-sdk-consumers (C-166); Groovy sources have no formatter (agentic/rules/java-library.md).
    // The examples of :ocx-docs-examples are guide text that a test compares byte for byte: no formatter touches them.
    kotlin {
        target("ocx-sdk-consumers/src/**/*.kt")
        ktlint(libs.versions.ktlint.get())
    }
}

val lint =
    tasks.register("lint") {
        group = "verification"
        description = "Runs every non-test verification of the build."
        dependsOn(modules.map { "$it:lint" }, "spotlessCheck")
    }

tasks.named("check") {
    dependsOn(lint, modules.map { "$it:check" })
}

// C-504: the staging repository of the release. One task cleans it and fills it from both modules, so the directory holds
// one run, which the bundle check and the upload read.
val cleanCentralStaging =
    tasks.register<Delete>("cleanCentralStaging") {
        delete(layout.buildDirectory.dir("central-staging"))
    }

tasks.register("publishToStaging") {
    group = "publishing"
    description = "Cleans build/central-staging and publishes both modules into it."
    dependsOn(cleanCentralStaging)
    // The consumer samples are never published.
    dependsOn(listOf(":ocx-sdk", ":ocx-gradle-plugin").map { "$it:publishAllPublicationsToStagingRepository" })
}
