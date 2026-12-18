import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
    checkstyle
    id("net.ltgt.errorprone")
    id("net.ltgt.nullaway")
}

// The convention plugin cannot use the generated `libs` accessor, so it reads the root catalog by name.
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

dependencies {
    errorprone(catalog.findLibrary("error-prone-core").get())
    errorprone(catalog.findLibrary("nullaway").get())
}

// The one NullAway setting (JAVA-LINT-04): only `@NullMarked` code is checked. The toolchain is Temurin 25,
// which JAVA-PLAT-03 allows for jspecifyMode without a javac flag.
nullaway {
    onlyNullMarked = true
    jspecifyMode = true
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
    // Error Prone reaches into javac internals; the forked compiler JVM needs these opens on JDK 17 and later.
    options.isFork = true
    options.forkOptions.jvmArgs!!.addAll(
        listOf(
            "--add-exports=jdk.compiler/com.sun.tools.javac.api=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.file=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.main=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.model=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.parser=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.processing=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.tree=ALL-UNNAMED",
            "--add-exports=jdk.compiler/com.sun.tools.javac.util=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.code=ALL-UNNAMED",
            "--add-opens=jdk.compiler/com.sun.tools.javac.comp=ALL-UNNAMED",
        ),
    )
    // The 13 checks of JAVA-LINT-02 (C-014): twelve ship disabled and one is a warning, so each needs a switch.
    options.errorprone.error(
        "DefaultLocale",
        "StringCaseLocaleUsage",
        "EqualsMissingNullable",
        "FieldMissingNullable",
        "VoidMissingNullable",
        "CatchingUnchecked",
        "UnusedException",
        "ConstantPatternCompile",
        "UnnecessaryDefaultInEnumSwitch",
        "InterruptedExceptionSwallowed",
        "BanSerializableRead",
        "BanJNDI",
        "DefaultCharset",
    )
}

// Checkstyle is a style gate and never a substitute for Error Prone (JAVA-LINT-01). The ruleset is a committed,
// pruned file named here, never read out of the Checkstyle jar (JAVA-LINT-08); it leaves layout to Spotless.
checkstyle {
    toolVersion = catalog.findVersion("checkstyle").get().requiredVersion
    configFile = rootProject.file("config/checkstyle/checkstyle.xml")
    maxWarnings = 0
}

// JAVA-LINT-03: generated code is emitted by ocx-sdkgen, so a finding there is fixed in the generator and not
// here (ADR 0001, JAVA-CORE-01). Its formatter and Checkstyle both skip the tree; Error Prone still compiles it.
tasks.withType<Checkstyle>().configureEach {
    exclude { it.file.invariantSeparatorsPath.contains("/src/generated/") }
}

// Every later gate attaches itself to `lint`; `check` runs it.
val lint =
    tasks.register("lint") {
        group = "verification"
        description = "Runs every non-test verification of this project."
        dependsOn(tasks.withType<Checkstyle>())
    }

tasks.named("check") {
    dependsOn(lint)
}
