//@snippet apply
//@snippet project-mode
//@snippet exec-task
//@snippet adhoc

tasks.register<sh.ocx.gradle.OcxExec>("prettyAdHoc") {
    launcher = ocx.launcherForPackage("ocx.sh/jqlang/jq:1.8.2@sha256:@@JQ_DIGEST@@")
    executable = "jq"
    args("-S", ".")
    standardInputFile = layout.projectDirectory.file("src/data.json")
    standardOutputFile = layout.buildDirectory.file("pretty-adhoc.json")
}

tasks.register<sh.ocx.gradle.OcxExec>("printEnv") {
    launcher = ocx.launcherFor("jq")
    executable = "sh"
    args("-c", "printf '%s\\n' \"${'$'}FIXTURE_MARK\"")
    standardOutputFile = layout.buildDirectory.file("env.txt")
}
