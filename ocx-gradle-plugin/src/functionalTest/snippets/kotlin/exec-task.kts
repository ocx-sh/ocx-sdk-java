import sh.ocx.gradle.OcxExec

tasks.register<OcxExec>("pretty") {
    launcher = ocx.launcherFor("jq")
    args("-S", ".")
    standardInputFile = layout.projectDirectory.file("src/data.json")
    standardOutputFile = layout.buildDirectory.file("pretty.json")
    outputs.cacheIf { true }
}
