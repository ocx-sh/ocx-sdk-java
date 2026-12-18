val protocVersion = ocx.capture {
    launcher = ocx.launcherFor("protoc")
    args("--version")
}.standardOutput.asText.map { it.trim() }

version = protocVersion.get()          // read at configuration: runs protoc on every build
