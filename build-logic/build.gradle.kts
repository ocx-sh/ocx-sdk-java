// lockAllConfigurations() skips buildscript classpaths, so this one is locked by name (C-021).
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    `kotlin-dsl`
}

// build-logic has no catalog of its own, so the plugin versions live here and nowhere else.
// Each is the newest release without a pre-release qualifier on the plugin portal.
dependencies {
    implementation("net.ltgt.gradle:gradle-errorprone-plugin:5.2.0")
    implementation("net.ltgt.gradle:gradle-nullaway-plugin:3.3.0")
    // ocx.api-compat; newest release without a pre-release qualifier on the plugin portal (2026-12-18).
    implementation("me.champeau.gradle:japicmp-gradle-plugin:0.4.6")
}

// The convention plugin cannot lock the build that holds it, so build-logic locks its own classpaths (C-021).
// STRICT fails a configuration with no lock state, where the default LENIENT passes silently.
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}
