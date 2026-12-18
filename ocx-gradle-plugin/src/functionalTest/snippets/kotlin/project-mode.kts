ocx {
    // A group of ocx.toml, as in [group.codegen.tools]. Unset, ocx uses the top-level [tools].
    // A named group does not add [tools]: list "default" too to keep them.
    groups = listOf("codegen")
    // projectFile defaults to the settings directory; ocx.lock is its sibling
}
val jq = ocx.launcherFor("jq")
val web = ocx.launcherFor {
    bindings = listOf("node", "pnpm")     // composed together, as `ocx exec node pnpm --`
    groups = listOf("web")
}
