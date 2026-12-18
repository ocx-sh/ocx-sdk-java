import sh.ocx.gradle.OcxLauncher
import sh.ocx.gradle.OcxService

@CacheableTask
abstract class FormatJson : DefaultTask() {
    @get:Nested abstract val tool: Property<OcxLauncher>
    @get:ServiceReference(OcxService.NAME) abstract val ocxService: Property<OcxService>
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val source: RegularFileProperty
    @get:OutputFile abstract val target: RegularFileProperty

    @TaskAction fun format() = target.get().asFile.outputStream().use { out ->
        ocxService.get().exec(tool.get()) {
            args("-S", ".", source.get().asFile.path)
            standardOutput = out
        }
    }
}
tasks.register<FormatJson>("formatJson") {
    tool = ocx.launcherFor("jq")
    source = layout.projectDirectory.file("src/data.json")
    target = layout.buildDirectory.file("data.json")
}
