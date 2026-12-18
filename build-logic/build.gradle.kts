plugins {
    `kotlin-dsl`
}

// build-logic has no catalog of its own, so the two plugin versions live here and nowhere else.
// Both are the newest releases without a pre-release qualifier on the plugin portal.
dependencies {
    implementation("net.ltgt.gradle:gradle-errorprone-plugin:5.2.0")
    implementation("net.ltgt.gradle:gradle-nullaway-plugin:3.3.0")
}
