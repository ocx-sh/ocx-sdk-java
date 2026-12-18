import org.gradle.plugin.devel.GradlePluginDevelopmentExtension
import org.gradle.testing.jacoco.plugins.JacocoTaskExtension
import java.util.HashSet

plugins {
    `java-gradle-plugin`
}

// The functional tests of the Gradle plugin. One Test task serves every row of the matrix: the Gradle version of
// the row is a system property, the JDK of the row is the launcher of the task, and the driver
// (scripts/plugin_run.py) picks both through Gradle properties.
val catalog = extensions.getByType<VersionCatalogsExtension>().named("libs")

val functionalTest = sourceSets.create("functionalTest")

configurations["functionalTestImplementation"].extendsFrom(configurations["implementation"])
configurations["functionalTestRuntimeOnly"].extendsFrom(configurations["runtimeOnly"])

dependencies {
    "functionalTestImplementation"(sourceSets.main.get().output)
    "functionalTestCompileOnly"(catalog.findLibrary("jspecify").get())
    "functionalTestImplementation"(platform(catalog.findLibrary("junit-bom").get()))
    "functionalTestImplementation"(catalog.findLibrary("junit-jupiter").get())
    "functionalTestRuntimeOnly"(catalog.findLibrary("junit-platform-launcher").get())
}

// Adds gradleTestKit() to the source set; the plugin under test is still resolved from the file repository. The call
// replaces the default list, so the unit-test source set is named again: its ProjectBuilder tests need the Gradle API.
extensions.getByType<GradlePluginDevelopmentExtension>().testSourceSets(sourceSets["test"], functionalTest)

// Writes the plugin, its marker and the library to build/plugin-repo.
val publishPluginToTestRepo =
    tasks.register("publishPluginToTestRepo") {
        group = "verification"
        description = "Publishes the plugin, its marker and the library to the file repository the functional tests read."
        // A bare name is a task of this project; the library is named by its path.
        dependsOn(":ocx-sdk:publishAllPublicationsToTestRepoRepository", "publishAllPublicationsToTestRepoRepository")
    }

// The JDK of a row is the launcher of the Test task. The vendor is named so the pick between the two Java 21 packages
// never rests on Gradle's ranking. The value is decided here, at configuration time, and a bad value fails here.
val jdkLegs =
    mapOf(
        "17" to Pair(17, JvmVendorSpec.ADOPTIUM),
        "21" to Pair(21, JvmVendorSpec.ADOPTIUM),
        "25" to Pair(25, JvmVendorSpec.ADOPTIUM),
        "26" to Pair(26, JvmVendorSpec.ADOPTIUM),
        "corretto-21" to Pair(21, JvmVendorSpec.AMAZON),
    )
val jdkLeg = providers.gradleProperty("ocx.plugin.jdk").orElse("17").get()
val jdk =
    jdkLegs[jdkLeg]
        ?: throw GradleException("ocx.plugin.jdk is '$jdkLeg'; it must be one of ${jdkLegs.keys.joinToString(", ")}")
val deepTier = providers.gradleProperty("ocx.plugin.tier").orElse("basic").get() == "deep"
val onlyTag = providers.gradleProperty("ocx.plugin.tags").orNull?.takeIf { it.isNotBlank() }

// The system properties that name a file location are plain strings; a property the driver did not pass stays unset,
// so a test that needs it fails naming it and never falls back.
val forwardedProperties = listOf("ocx.plugin.gradle", "ocx.plugin.dist", "ocx.plugin.tier")
val forwardedEnvironment =
    listOf("OCX_SDK_TEST_BINARY", "OCX_SDK_TEST_PREVIOUS_BINARY", "OCX_SDK_TEST_OCX_HOME", "OCX_SDK_TEST_REGISTRY")

tasks.register<Test>("functionalTest") {
    group = "verification"
    description = "Runs the functional tests through TestKit on JDK $jdkLeg; the Gradle version comes from ocx.plugin.gradle."
    testClassesDirs = functionalTest.output.classesDirs
    classpath = functionalTest.runtimeClasspath
    dependsOn(publishPluginToTestRepo)
    javaLauncher =
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(jdk.first)
            vendor = jdk.second
        }
    useJUnitPlatform {
        // java.util sets: the Kotlin empty-set singleton cannot reach the test worker (no Kotlin stdlib there).
        // The floor tag needs a Java 11 daemon that only the floor row provides, so any other row leaves it out.
        setExcludeTags(
            when {
                !deepTier -> HashSet(listOf("deep"))
                onlyTag == "floor" -> HashSet<String>()
                else -> HashSet(listOf("floor"))
            },
        )
        if (onlyTag != null) setIncludeTags(HashSet(listOf(onlyTag)))
    }
    forwardedProperties.forEach { name ->
        providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
    }
    systemProperty(
        "ocx.test.repo",
        rootProject.layout.buildDirectory
            .dir("plugin-repo")
            .get()
            .asFile
            .toURI()
            .toString(),
    )
    systemProperty(
        "ocx.fixtures.dir",
        layout.projectDirectory
            .dir("src/functionalTest/fixtures")
            .asFile.path,
    )
    systemProperty("ocx.root.dir", rootProject.layout.projectDirectory.asFile.path)
    systemProperty(
        "ocx.snippets.dir",
        layout.projectDirectory
            .dir("src/functionalTest/snippets")
            .asFile.path,
    )
    // Short, because a Windows checkout has a path limit and TestKit nests a Gradle user home and projects in here.
    systemProperty(
        "ocx.testkit.dir",
        layout.buildDirectory
            .dir("tk")
            .get()
            .asFile.path,
    )
    forwardedEnvironment.forEach { name ->
        providers.environmentVariable(name).orNull?.let { environment(name, it) }
    }
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
    doNotTrackState("The result depends on the ocx binary, the store, the registry and the machine; Gradle snapshots none of them.")
}

// The published files of the plugin and the library, read from the file repository. It starts no daemon and runs no binary.
tasks.register<Test>("checkPublication") {
    group = "verification"
    description = "Checks the marker, the POM and the module metadata that publishPluginToTestRepo wrote."
    testClassesDirs = functionalTest.output.classesDirs
    classpath = functionalTest.runtimeClasspath
    dependsOn(publishPluginToTestRepo)
    javaLauncher =
        javaToolchains.launcherFor {
            languageVersion = JavaLanguageVersion.of(25)
            vendor = JvmVendorSpec.ADOPTIUM
        }
    useJUnitPlatform {
        setIncludeTags(HashSet(listOf("publication")))
        setExcludeTags(HashSet<String>())
    }
    systemProperty(
        "ocx.test.repo",
        rootProject.layout.buildDirectory
            .dir("plugin-repo")
            .get()
            .asFile
            .toURI()
            .toString(),
    )
    systemProperty("ocx.root.dir", rootProject.layout.projectDirectory.asFile.path)
    extensions.configure<JacocoTaskExtension> { isEnabled = false }
    doNotTrackState("It reads the file repository, which another task fills.")
}
