//@snippet apply

tasks.register<sh.ocx.gradle.OcxExec>("shWithoutPath") {
    launcher = ocx.launcherFor("hello")
    executable = "sh"
    args("-c", "printf '%s' \"${'$'}PATH\"")
    standardOutputFile = layout.buildDirectory.file("sh-without-path.txt")
}

tasks.register<sh.ocx.gradle.OcxExec>("shWithPath") {
    launcher = ocx.launcherFor("hello")
    executable = "sh"
    args("-c", "printf '%s' \"${'$'}PATH\"")
    passEnvironment("PATH")
    standardOutputFile = layout.buildDirectory.file("sh-with-path.txt")
}

tasks.register<sh.ocx.gradle.OcxExec>("pathThroughEnvironment") {
    launcher = ocx.launcherFor("hello")
    executable = "sh"
    environment("PATH", "x")
}
