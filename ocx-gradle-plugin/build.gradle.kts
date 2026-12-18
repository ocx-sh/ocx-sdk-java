// Buildscript classpaths are not covered by lockAllConfigurations(), so this one is locked by name (C-021).
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    `java-gradle-plugin`
    id("ocx.java-conventions")
    id("ocx.api-compat")
    id("ocx.test-repo")
    id("ocx.plugin-functional")
}

dependencies {
    // The library is the plugin's one runtime dependency, published beside it at the same version (GRADLE-DEP-01).
    api(project(":ocx-sdk"))
    compileOnly(libs.jspecify)
}

// The one project dependency the gate allows, named here and nowhere else. The gate's task class lives in a
// precompiled script plugin, which a build script cannot name, so the input is reached through the task's property.
tasks.named("verifyNoRuntimeDependencies") {
    @Suppress("UNCHECKED_CAST")
    (property("allowedProjects") as SetProperty<String>).add(":ocx-sdk")
}

// The comparison skips the internal package and the one member that names an internal type; neither is API.
apiCompatExcludes {
    excludes.addAll("sh.ocx.gradle.internal.*", "sh.ocx.gradle.OcxService#internalState()")
}

gradlePlugin {
    plugins {
        register("ocx") {
            id = "sh.ocx"
            implementationClass = "sh.ocx.gradle.OcxPlugin"
            // Placeholders the plugin portal requires; the website and vcsUrl are decided in T7.
            displayName = "OCX"
            description = "Provisions OCX packages for a Gradle build."
            tags = listOf("ocx", "packages", "environment")
        }
    }
}

tasks.validatePlugins {
    enableStricterValidation = true
}

tasks.named("lint") {
    dependsOn(tasks.validatePlugins)
}

// The functional-test classes compile and their classpath resolves under `check`, so the dependency lock run
// (`gradle:lock`, which runs `check`) sees both configurations. The tests themselves run through `plugin:functional`.
tasks.named("check") {
    dependsOn(tasks.named("functionalTestClasses"))
    dependsOn(sourceSets["functionalTest"].runtimeClasspath)
}

tasks.jar {
    manifest {
        // A Gradle plugin loads through Gradle's own class loaders, so a module descriptor would never be read;
        // the manifest name only reserves the module name for a later descriptor (JAVA-API-12).
        attributes("Automatic-Module-Name" to "sh.ocx.gradle")
    }
}
