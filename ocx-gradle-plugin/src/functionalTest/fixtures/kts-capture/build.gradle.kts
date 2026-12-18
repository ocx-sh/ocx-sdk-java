//@snippet apply

// A tool whose stdout is the content of out.txt and whose stderr differs on every run.
val capture = ocx.capture {
    launcher = ocx.launcherFor("jq")
    args = listOf(
        "-n", "-r",
        "--rawfile", "out", layout.projectDirectory.file("out.txt").asFile.absolutePath,
        "\$out, (now | tostring | debug | empty)",
    )
}

// The Gradle property capture.part chooses the part the build reads.
val part = providers.gradleProperty("capture.part").orElse("stdout").get()
val text = if (part == "stderr") capture.standardError.asText else capture.standardOutput.asText
version = text.map { it.trim() }.get()
println("captured=$version")
