ocx {
    // ocx.lock must sit beside this file
    projectFile = layout.projectDirectory.file("tools/ocx.toml")
}
val runner = ocx.launcherFor("task")
