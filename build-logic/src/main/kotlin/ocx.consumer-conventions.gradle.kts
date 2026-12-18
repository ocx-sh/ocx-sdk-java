plugins {
    `java-library`
    groovy
}

// C-166: the module of caller samples. It is never published and runs under no Error Prone, NullAway or coverage floor
// (agentic/rules/java-library.md): its job is to compile against the SDK jar, and the compile is the check.

// C-021: STRICT fails a configuration with no lock state, where the default LENIENT passes silently.
dependencyLocking {
    lockAllConfigurations()
    lockMode = LockMode.STRICT
}

// The compile toolchain is Temurin 25; the bytecode floor is 17 (JAVA-PLAT-01). A source set that needs a later
// language level lowers nothing: it raises its own `--release`, still on this toolchain.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
        vendor = JvmVendorSpec.ADOPTIUM
    }
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
}

tasks.withType<GroovyCompile>().configureEach {
    options.encoding = "UTF-8"
}

tasks.test {
    useJUnitPlatform()
    javaLauncher =
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
            vendor = JvmVendorSpec.ADOPTIUM
        }
}

val testJdk17 =
    tasks.register<Test>("testJdk17") {
        group = "verification"
        description = "Runs the tests on JDK 17 (Eclipse Adoptium)."
        useJUnitPlatform()
        testClassesDirs = tasks.test.get().testClassesDirs
        classpath = tasks.test.get().classpath
        javaLauncher =
            javaToolchains.launcherFor {
                languageVersion = JavaLanguageVersion.of(17)
                vendor = JvmVendorSpec.ADOPTIUM
            }
    }

tasks.register("testBasic") {
    group = "verification"
    description = "Runs the tests on Temurin 25 and Temurin 17."
    dependsOn(tasks.test, testJdk17)
}

// Every later gate attaches itself to `lint`; `check` runs it. The module has no style tool of its own: Spotless at
// the root covers its Java and Kotlin files.
val lint =
    tasks.register("lint") {
        group = "verification"
        description = "Runs every non-test verification of this project."
    }

tasks.named("check") {
    dependsOn(lint, "testBasic")
}
