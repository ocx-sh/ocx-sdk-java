//@snippet apply
//@snippet launcher-project-file

tasks.register<sh.ocx.gradle.OcxExec>("jqVersion") {
    launcher = jq
    args("--version")
    standardOutputFile = layout.buildDirectory.file("jq.txt")
}

tasks.register<sh.ocx.gradle.OcxExec>("taskVersion") {
    launcher = runner
    args("--version")
    standardOutputFile = layout.buildDirectory.file("task.txt")
}
