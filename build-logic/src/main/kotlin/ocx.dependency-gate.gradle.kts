import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

// The default build has no runtime dependency (SDK-IDIOM-01, C-020). The task takes lazy providers of plain strings,
// so its action reads no Project or Configuration object and stays configuration-cache safe (C-011). A dependency
// that is neither a module nor a project, such as files(...), cannot be classified and fails the gate. The one exception
// is the Gradle API (gradleApi(), gradleTestKit()) on a module that applies java-gradle-plugin: a plugin compiles
// against Gradle itself and ships nothing of it, so it is no runtime dependency. Elsewhere it fails like any file set.
// A module can name the project paths and the unclassified entries it is allowed to hold (`allowedProjects`,
// `allowedUnclassified`); the Gradle plugin module allows its one project dependency, the library. Both default to empty.
abstract class VerifyNoRuntimeDependencies : DefaultTask() {
    @get:Input
    abstract val resolved: SetProperty<String>

    @get:Input
    abstract val declared: SetProperty<String>

    /** Project paths a module may depend on, such as `:ocx-sdk`; empty by default, so every project dependency fails. */
    @get:Input
    abstract val allowedProjects: SetProperty<String>

    /** Names of the gate's own `unclassified <type>` entries a module may declare; empty by default. */
    @get:Input
    abstract val allowedUnclassified: SetProperty<String>

    @TaskAction
    fun verify() {
        // An entry reads `<configuration>:<kind> <name>`; the allowances compare with the part after the first colon.
        // A resolved project reads `project ':path'`, with quotes, and a declared one `project :path`.
        val allowed =
            allowedProjects.get().flatMap { listOf("project $it", "project '$it'") }.toSet() + allowedUnclassified.get()
        val found = (declared.get().sorted() + resolved.get().sorted()).filterNot { it.substringAfter(':') in allowed }
        check(found.isEmpty()) {
            "A runtime dependency is forbidden, found: ${found.joinToString(", ")}"
        }
    }
}

val declaredConfigurations = listOf("api", "implementation", "runtimeOnly")

// compileOnlyApi puts an annotation jar on the callers' compile classpath and on no runtime classpath (C-161, JAVA-API-15).
// The one coordinate allowed there is JSpecify; any other fails the gate by name, as a declaration in api would.
val compileOnlyApiAllowed = setOf("org.jspecify:jspecify")

// Gradle names these two file collections itself; files(...) and fileTree(...) never carry these display names.
val gradleApiNames = setOf("Gradle API files", "Gradle TestKit files")

val verifyNoRuntimeDependencies =
    tasks.register<VerifyNoRuntimeDependencies>("verifyNoRuntimeDependencies") {
        group = "verification"
        description =
            "Fails when the runtime classpath or the api, implementation and runtimeOnly declarations hold a module or a project, or compileOnlyApi holds anything but JSpecify."
        val runtimeClasspath = configurations.named("runtimeClasspath")
        resolved.set(
            runtimeClasspath.flatMap { it.incoming.resolutionResult.rootComponent }.map { root ->
                val seen = mutableSetOf<ResolvedComponentResult>()
                val queue = ArrayDeque(listOf(root))
                val names = sortedSetOf<String>()
                while (queue.isNotEmpty()) {
                    val component = queue.removeFirst()
                    if (!seen.add(component)) continue
                    val id = component.id
                    if (component !== root && (id is ModuleComponentIdentifier || id is ProjectComponentIdentifier)) {
                        names.add("resolved:${id.displayName}")
                    }
                    component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { queue.add(it.selected) }
                }
                names
            },
        )
        declared.set(
            provider {
                val isGradlePlugin = plugins.hasPlugin("java-gradle-plugin")

                // java-gradle-plugin adds gradleApi() to compileOnlyApi as well as to api.
                fun isGradleApi(dependency: Dependency) =
                    isGradlePlugin && dependency is FileCollectionDependency && dependency.files.toString() in gradleApiNames

                fun describe(
                    name: String,
                    dependency: Dependency,
                ): String =
                    when (dependency) {
                        is ExternalModuleDependency -> "$name:${dependency.group}:${dependency.name}:${dependency.version}"
                        is ProjectDependency -> "$name:project ${dependency.path}"
                        else -> "$name:unclassified ${dependency.javaClass.simpleName.removeSuffix("_Decorated")}"
                    }
                val runtimeFacing =
                    declaredConfigurations.flatMap { name ->
                        configurations
                            .getByName(name)
                            .dependencies
                            .filterNot(::isGradleApi)
                            .map { describe(name, it) }
                    }
                val compileOnlyApi =
                    configurations.getByName("compileOnlyApi").dependencies.filterNot(::isGradleApi).mapNotNull { dependency ->
                        val allowed =
                            dependency is ExternalModuleDependency && "${dependency.group}:${dependency.name}" in compileOnlyApiAllowed
                        if (allowed) null else describe("compileOnlyApi", dependency)
                    }
                runtimeFacing + compileOnlyApi
            },
        )
    }

// `lint` is registered by the convention plugin; matching is lazy, so the order of the two scripts does not matter.
tasks.matching { it.name == "lint" }.configureEach {
    dependsOn(verifyNoRuntimeDependencies)
}
