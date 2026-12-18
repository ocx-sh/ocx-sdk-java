ocx {
    groups = listOf("codegen")            // default: ocx's default group
    // projectFile defaults to the settings directory; ocx.lock is its sibling
}
val jq = ocx.launcherFor("jq")
val web = ocx.launcherFor {
    bindings = listOf("node", "pnpm")     // composed together, as `ocx exec node pnpm --`
    groups = listOf("web")
}
