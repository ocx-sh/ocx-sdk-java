import org.gradle.plugin.compatibility.compatibility

// Buildscript classpaths are not covered by lockAllConfigurations(), so this one is locked by name (C-021).
buildscript {
    configurations.classpath {
        resolutionStrategy.activateDependencyLocking()
    }
}

plugins {
    `java-gradle-plugin`
    id("ocx.java-conventions")
    id("ocx.api-compat")
    id("ocx.api-data")
    id("ocx.test-repo")
    id("ocx.publishing")
    id("ocx.plugin-functional")
    alias(libs.plugins.plugin.publish)
}

dependencies {
    // The library is the plugin's one runtime dependency, published beside it at the same version (GRADLE-DEP-01).
    api(project(":ocx-sdk"))
    compileOnly(libs.jspecify)
}

// The one project dependency the gate allows, named here and nowhere else. The gate's task class lives in a
// precompiled script plugin, which a build script cannot name, so the input is reached through the task's property.
tasks.named("verifyNoRuntimeDependencies") {
    @Suppress("UNCHECKED_CAST")
    (property("allowedProjects") as SetProperty<String>).add(":ocx-sdk")
}

// The comparison skips the internal package and the one member that names an internal type; neither is API.
apiCompatExcludes {
    excludes.addAll("sh.ocx.gradle.internal.*", "sh.ocx.gradle.OcxService#internalState()")
}

// The Javadoc, in the site and in the published javadoc jar, leaves the internal package out: it is no API.
tasks.javadoc {
    exclude("sh/ocx/gradle/internal/**")
}

// The API data leaves the internal package out of its pages; its sources stay in the run so the symbols resolve.
tasks.named<Javadoc>("apiData") {
    (options as StandardJavadocDocletOptions).addStringOption("-exclude-package", "sh.ocx.gradle.internal")
}

// C-505: the data the Plugin Portal shows. The check below fails the build when one of these is empty, so a blank value
// never reaches `publishPlugins`.
gradlePlugin {
    website = "https://github.com/ocx-sh/ocx-sdk-java"
    vcsUrl = "https://github.com/ocx-sh/ocx-sdk-java.git"
    plugins {
        register("ocx") {
            id = "sh.ocx"
            implementationClass = "sh.ocx.gradle.OcxPlugin"
            displayName = "OCX"
            description = "Provisions OCX packages for a Gradle build."
            tags = listOf("ocx", "packages", "environment")
            // S-312 proves the configuration cache on the floor and the current Gradle. Isolated projects stay undeclared.
            compatibility {
                features {
                    configurationCache = true
                }
            }
        }
    }
}

// The task reads plain strings through providers, so its action holds no Project object and stays configuration-cache
// safe (C-011). Each plugin is one row: `id|displayName|description|tags`.
abstract class VerifyPortalMetadata : DefaultTask() {
    @get:Input
    abstract val website: Property<String>

    @get:Input
    abstract val vcsUrl: Property<String>

    @get:Input
    abstract val rows: ListProperty<String>

    @TaskAction
    fun verify() {
        val missing = mutableListOf<String>()
        if (website.getOrElse("").isBlank()) missing += "website"
        if (vcsUrl.getOrElse("").isBlank()) missing += "vcsUrl"
        check(rows.get().isNotEmpty()) { "No plugin is registered in gradlePlugin { plugins { } }" }
        rows.get().forEach { row ->
            val (id, displayName, description, tags) = row.split("|")
            if (displayName.isBlank()) missing += "$id: displayName"
            if (description.isBlank()) missing += "$id: description"
            if (tags.isBlank()) missing += "$id: tags"
        }
        check(missing.isEmpty()) { "The Plugin Portal metadata is incomplete, empty: ${missing.joinToString(", ")}" }
    }
}

val verifyPortalMetadata =
    tasks.register<VerifyPortalMetadata>("verifyPortalMetadata") {
        group = "verification"
        description = "Fails when website, vcsUrl, displayName, description or tags of a registered plugin is empty."
        website.set(gradlePlugin.website)
        vcsUrl.set(gradlePlugin.vcsUrl)
        rows.set(
            provider {
                gradlePlugin.plugins.map { p ->
                    listOf(p.id, p.displayName.orEmpty(), p.description.orEmpty(), p.tags.get().joinToString(",")).joinToString("|")
                }
            },
        )
    }

tasks.validatePlugins {
    enableStricterValidation = true
}

tasks.named("lint") {
    dependsOn(tasks.validatePlugins, verifyPortalMetadata)
}

// `publishPlugins` of the Plugin Portal plugin is no lint task, so it names the check itself.
tasks.configureEach {
    if (name == "publishPlugins") dependsOn(verifyPortalMetadata)
}

// The functional-test classes compile and their classpath resolves under `check`, so the dependency lock run
// (`gradle:lock`, which runs `check`) sees both configurations. The tests themselves run through `plugin:functional`.
tasks.named("check") {
    dependsOn(tasks.named("functionalTestClasses"))
    dependsOn(sourceSets["functionalTest"].runtimeClasspath)
}

tasks.jar {
    manifest {
        // A Gradle plugin loads through Gradle's own class loaders, so a module descriptor would never be read;
        // the manifest name only reserves the module name for a later descriptor (JAVA-API-12).
        attributes("Automatic-Module-Name" to "sh.ocx.gradle")
    }
}

// C-405: writes one fixture project of the functional tests to a directory, for the recording of the plugin guide
// (scripts/recordings/plugin-incremental.sh). `-Pocx.fixture=kts-basic -Pocx.out=<dir>`; the plugin is published to the test repository first.
tasks.register<JavaExec>("materializeFixture") {
    group = "documentation"
    description = "Writes the fixture named by -Pocx.fixture to the directory named by -Pocx.out."
    dependsOn("publishPluginToTestRepo")
    classpath = sourceSets["functionalTest"].runtimeClasspath
    mainClass = "sh.ocx.gradle.support.MaterializeFixture"
    javaLauncher =
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(17)
            vendor = JvmVendorSpec.ADOPTIUM
        }
    val fixtures =
        layout.projectDirectory
            .dir("src/functionalTest/fixtures")
            .asFile.path
    val snippets =
        layout.projectDirectory
            .dir("src/functionalTest/snippets")
            .asFile.path
    val repository =
        rootProject.layout.buildDirectory
            .dir("plugin-repo")
            .get()
            .asFile
            .toURI()
            .toString()
    val testkit =
        layout.buildDirectory
            .dir("tk-materialize")
            .get()
            .asFile.path
    systemProperty("ocx.fixtures.dir", fixtures)
    systemProperty("ocx.snippets.dir", snippets)
    systemProperty("ocx.test.repo", repository)
    systemProperty("ocx.testkit.dir", testkit)
    providers.gradleProperty("ocx.fixture").orNull?.let { systemProperty("ocx.fixture", it) }
    providers.gradleProperty("ocx.out").orNull?.let { systemProperty("ocx.out", it) }
    outputs.upToDateWhen { false }
}
