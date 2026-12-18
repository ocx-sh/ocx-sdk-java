val jqEnv = ocx.environment(ocx.launcherFor("jq"))
tasks.register("printBinaries") {
    val names = jqEnv.map { it.binaries }
    doLast { println(names.get()) }    // wired, not read at configuration
}
