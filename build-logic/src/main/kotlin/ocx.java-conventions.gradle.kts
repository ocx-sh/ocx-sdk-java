plugins {
    `java-library`
}

// The compile toolchain is Temurin 25; the bytecode floor is 17 (JAVA-PLAT-01).
// Naming the vendor keeps the pick between the two Java 21 packages off Gradle's vendor ranking.
java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(25)
        vendor = JvmVendorSpec.ADOPTIUM
    }
}

// The one home of -Werror (JAVA-LINT-07): enumerated keys only, never -Xlint:all, no `deprecation`.
tasks.withType<JavaCompile>().configureEach {
    options.release = 17
    options.encoding = "UTF-8"
    options.compilerArgs.addAll(
        listOf(
            "-Xlint:this-escape,identity,restricted,removal,missing-explicit-ctor",
            "-Xlint:dangling-doc-comments,output-file-clash,lossy-conversions",
            "-Werror",
        ),
    )
}

// Every later gate attaches itself to `lint`; `check` runs it.
val lint = tasks.register("lint") {
    group = "verification"
    description = "Runs every non-test verification of this project."
}

tasks.named("check") {
    dependsOn(lint)
}
