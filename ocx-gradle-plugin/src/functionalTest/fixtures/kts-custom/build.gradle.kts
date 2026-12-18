//@snippet apply
//@snippet custom-task

tasks.register<FormatJson>("formatJsonA") {
    tool = ocx.launcherFor("jq")
    source = layout.projectDirectory.file("src/data.json")
    target = layout.buildDirectory.file("a.json")
}

tasks.register<FormatJson>("formatJsonB") {
    tool = ocx.launcherFor("jq")
    source = layout.projectDirectory.file("src/data.json")
    target = layout.buildDirectory.file("b.json")
}

tasks.register<sh.ocx.gradle.OcxExec>("prettyExec") {
    launcher = ocx.launcherFor("jq")
    args("-S", ".")
    standardInputFile = layout.projectDirectory.file("src/data.json")
    standardOutputFile = layout.buildDirectory.file("pretty.json")
}
