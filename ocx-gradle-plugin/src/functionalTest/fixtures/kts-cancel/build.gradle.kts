//@snippet apply

// Writes the process id of the build daemon, so a test can stop the daemon of a build it started.
val announce =
    tasks.register("announce") {
        val pidFile = layout.buildDirectory.file("daemon.pid")
        doLast {
            val file = pidFile.get().asFile
            file.parentFile.mkdirs()
            file.writeText(ProcessHandle.current().pid().toString())
        }
    }

// A filter that computes for hours and needs no sleep command, so it runs on every OS.
tasks.register<sh.ocx.gradle.OcxExec>("hold") {
    dependsOn(announce)
    launcher = ocx.launcherFor("jq")
    executable = "jq"
    args("-n", "last(range(1e12))")
}
