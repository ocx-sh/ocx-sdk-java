plugins {
    `java-gradle-plugin`
    id("ocx.java-conventions")
}

dependencies {
    compileOnly(libs.jspecify)
}

tasks.jar {
    manifest {
        // A Gradle plugin loads through Gradle's own class loaders, so a module descriptor would never be read;
        // the manifest name only reserves the module name for a later descriptor (JAVA-API-12).
        attributes("Automatic-Module-Name" to "sh.ocx.gradle")
    }
}
