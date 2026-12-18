plugins {
    `java-library`
}

// Every later gate attaches itself to `lint`; `check` runs it.
val lint = tasks.register("lint") {
    group = "verification"
    description = "Runs every non-test verification of this project."
}

tasks.named("check") {
    dependsOn(lint)
}
