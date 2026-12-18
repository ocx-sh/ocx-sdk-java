val nodeEnv = ocx.environment(ocx.launcherFor("node"))
tasks.register("printNodeBinaries") {
    val names = nodeEnv.map { it.binaries }
    doLast { println(names.get()) }    // wired, not read at configuration
}
