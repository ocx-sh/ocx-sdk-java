import net.ltgt.gradle.errorprone.errorprone

plugins {
    `java-library`
}

// Writes the public API of this module as JSON for the docs site: the doclet of tools/apidoc runs under the javadoc tool.
// `scripts/api_data.py generate` collects build/apidoc/<module> into site/api-data; `check` diffs a fresh run against it.
val outDir = layout.buildDirectory.get().asFile
val moduleLabel = mapOf("ocx-sdk" to "library", "ocx-gradle-plugin" to "plugin").getValue(project.name)

val compileApiDoclet =
    tasks.register<JavaCompile>("compileApiDoclet") {
        source(rootProject.fileTree("tools/apidoc") { include("*.java") })
        classpath = files()
        destinationDirectory = layout.buildDirectory.dir("apidoc-doclet")
    }

// ocx.java-conventions gives every JavaCompile the Java 17 floor, the lint flags and Error Prone. The doclet is a build tool
// of 25 that sits outside those gates; its golden test is its gate. This block runs after the conventions' own.
tasks.withType<JavaCompile>().configureEach {
    if (name == "compileApiDoclet") {
        options.compilerArgs.clear()
        options.errorprone.enabled = false
        options.release = 25
    }
}

tasks.register<Javadoc>("apiData") {
    group = "documentation"
    description = "Writes the public API of ${project.name} as JSON."
    val main = sourceSets.main.get()
    source = main.allJava
    classpath = main.compileClasspath
    setDestinationDir(outDir.resolve("apidoc"))
    dependsOn(compileApiDoclet)
    // The doclet is no input Gradle can see, and the gate is a fresh run: the task never counts as up to date.
    outputs.upToDateWhen { false }
    (options as StandardJavadocDocletOptions).apply {
        doclet = "apidoc.ApiDoclet"
        docletpath = listOf(outDir.resolve("apidoc-doclet"))
        encoding = "UTF-8"
        addStringOption("-module-label", moduleLabel)
        addStringOption("-ref-prefix", "sh.ocx.")
        addStringOption("-link", "org.gradle=https://docs.gradle.org/${gradle.gradleVersion}/javadoc/")
    }
}
