val jq = ocx.launcherFor("jq")            // reads ocx.toml of the settings directory
val runner = ocx.launcherFor {
    bindings = listOf("task")
    // ocx.lock must sit beside this file
    projectFile = layout.projectDirectory.file("tools/ocx.toml")
}
