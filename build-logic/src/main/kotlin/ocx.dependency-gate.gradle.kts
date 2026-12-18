import org.gradle.api.artifacts.ProjectDependency
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.artifacts.result.ResolvedComponentResult
import org.gradle.api.artifacts.result.ResolvedDependencyResult

// The default build has no runtime dependency (SDK-IDIOM-01, C-020). The task takes lazy providers of plain strings,
// so its action reads no Project or Configuration object and stays configuration-cache safe (C-011). A dependency
// that is neither a module nor a project, such as files(...) or gradleApi(), cannot be classified and fails the gate.
abstract class VerifyNoRuntimeDependencies : DefaultTask() {
    @get:Input
    abstract val resolved: SetProperty<String>

    @get:Input
    abstract val declared: SetProperty<String>

    @TaskAction
    fun verify() {
        val found = declared.get().sorted() + resolved.get().sorted()
        check(found.isEmpty()) {
            "A runtime dependency is forbidden, found: ${found.joinToString(", ")}"
        }
    }
}

val declaredConfigurations = listOf("api", "implementation", "runtimeOnly")

val verifyNoRuntimeDependencies =
    tasks.register<VerifyNoRuntimeDependencies>("verifyNoRuntimeDependencies") {
        group = "verification"
        description = "Fails when the runtime classpath or the api, implementation and runtimeOnly declarations hold a module or a project."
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
                declaredConfigurations.flatMap { name ->
                    configurations.getByName(name).dependencies.map { dependency ->
                        when (dependency) {
                            is ExternalModuleDependency -> "$name:${dependency.group}:${dependency.name}:${dependency.version}"
                            is ProjectDependency -> "$name:project ${dependency.path}"
                            else -> "$name:unclassified ${dependency.javaClass.simpleName.removeSuffix("_Decorated")}"
                        }
                    }
                }
            },
        )
    }

// `lint` is registered by the convention plugin; matching is lazy, so the order of the two scripts does not matter.
tasks.matching { it.name == "lint" }.configureEach {
    dependsOn(verifyNoRuntimeDependencies)
}
