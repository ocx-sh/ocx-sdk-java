val jq = ocx.launcherFor {
    bindings = listOf("jq")
    hostIndependent = true                // Linux entries then serve Windows: only when the bytes match
}
