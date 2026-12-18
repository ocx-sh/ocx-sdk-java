plugins {
    base
}

val modules = listOf(":ocx-sdk", ":ocx-gradle-plugin")

val lint = tasks.register("lint") {
    group = "verification"
    description = "Runs every non-test verification of the build."
    dependsOn(modules.map { "$it:lint" })
}

tasks.named("check") {
    dependsOn(lint, modules.map { "$it:check" })
}
