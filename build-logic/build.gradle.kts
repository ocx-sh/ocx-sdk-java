// lockAllConfigurations() skips buildscript classpaths, so this one is locked by name (C-021).
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    `kotlin-dsl`
}

// build-logic has no catalog of its own, so the two plugin versions live here and nowhere else.
// Both are the newest releases without a pre-release qualifier on the plugin portal.
dependencies {
    implementation("net.ltgt.gradle:gradle-errorprone-plugin:5.2.0")
    implementation("net.ltgt.gradle:gradle-nullaway-plugin:3.3.0")
}

// The convention plugin cannot lock the build that holds it, so build-logic locks its own classpaths (C-021).
// STRICT fails a configuration with no lock state, where the default LENIENT passes silently.
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}
