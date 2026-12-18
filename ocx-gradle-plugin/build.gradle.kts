plugins {
    `java-gradle-plugin`
    id("ocx.java-conventions")
}

dependencies {
    compileOnly(libs.jspecify)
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

tasks.jar {
    manifest {
        // A Gradle plugin loads through Gradle's own class loaders, so a module descriptor would never be read;
        // the manifest name only reserves the module name for a later descriptor (JAVA-API-12).
        attributes("Automatic-Module-Name" to "sh.ocx.gradle")
    }
}
