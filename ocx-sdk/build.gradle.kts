plugins {
    id("ocx.java-conventions")
    id("ocx.coverage-floor")
}

dependencies {
    // ADR 0001 recommends compileOnlyApi: Gradle callers compile against the annotations,
    // and neither the runtime classpath nor the POM runtime scope gains an entry (JAVA-API-15).
    compileOnlyApi(libs.jspecify)
}
