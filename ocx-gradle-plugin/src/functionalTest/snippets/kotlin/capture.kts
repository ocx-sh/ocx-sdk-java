val jqVersion = ocx.capture {
    launcher = ocx.launcherFor("jq")
    args = listOf("--version")
}.standardOutput.asText.map { it.trim() }

version = jqVersion.get()              // read at configuration: runs jq on every build
