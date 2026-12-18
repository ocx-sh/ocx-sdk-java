import me.champeau.gradle.japicmp.JapicmpTask

plugins {
    `java-library`
}

// C-169: the API-diff gate (SDK-API-01). `apiCompat` is bound to `check` either way, and which task it is gets decided
// here at configuration time: a plain task that says out loud it compared nothing while no release exists, or the
// japicmp comparison against the baseline release. No `onlyIf` and no ignored failure hides the gate.
val baseline =
    providers
        .gradleProperty("ocx-sdk.api-baseline")
        .orElse("")
        .get()
        .trim()

// Both variants fail on a binary-incompatible and on a source-incompatible change, and let an addition pass.
fun JapicmpTask.configureCompatibility() {
    group = "verification"
    onlyModified = true
    failOnModification = true
    onlyBinaryIncompatibleModified = true
    failOnSourceIncompatibility = true
    ignoreMissingClasses = true
}

val apiCompat =
    if (baseline.isEmpty()) {
        tasks.register("apiCompat") {
            group = "verification"
            description = "Reports that no API comparison ran: no release of sh.ocx:ocx-sdk exists yet."
            doLast {
                logger.lifecycle("API compat SKIPPED: no release of sh.ocx:ocx-sdk exists yet (ocx-sdk.api-baseline is empty)")
            }
        }
    } else {
        // A detached configuration keeps the baseline out of every project configuration, so it never reaches a lock file.
        val baselineJar =
            configurations.detachedConfiguration(dependencies.create("sh.ocx:ocx-sdk:$baseline")).apply {
                isTransitive = false
            }
        tasks.register<JapicmpTask>("apiCompat") {
            description = "Fails when the jar breaks the API of sh.ocx:ocx-sdk:$baseline."
            configureCompatibility()
            oldArchives.from(baselineJar)
            newArchives.from(tasks.named("jar"))
        }
    }

tasks.named("check") {
    dependsOn(apiCompat)
}

// The proof comparison of two jars named on the command line (-Pocx.proof.old, -Pocx.proof.new): the bytes of one
// generation against another, for the additive-contract proof. It fails on any incompatible change, binary or source.
tasks.register<JapicmpTask>("proofCompare") {
    description = "Compares the jars named by ocx.proof.old and ocx.proof.new and fails on an incompatible change."
    configureCompatibility()
    oldArchives.from(providers.gradleProperty("ocx.proof.old").map { file(it) })
    newArchives.from(providers.gradleProperty("ocx.proof.new").map { file(it) })
    doFirst {
        check(oldArchives.files.isNotEmpty() && newArchives.files.isNotEmpty()) {
            "proofCompare needs -Pocx.proof.old=<jar> and -Pocx.proof.new=<jar>"
        }
    }
}
