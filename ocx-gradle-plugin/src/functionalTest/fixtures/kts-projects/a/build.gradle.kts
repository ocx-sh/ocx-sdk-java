plugins { id("sh.ocx") }
//@snippet project-file

tasks.register<sh.ocx.gradle.OcxExec>("taskVersion") {
    launcher = runner
    args("--version")
    standardOutputFile = layout.buildDirectory.file("task.txt")
}
