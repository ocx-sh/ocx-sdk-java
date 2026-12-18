import me.champeau.gradle.japicmp.JapicmpTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.UntrackedTask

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

// Prints the text report of a comparison that failed. It is the finalizer of the comparison task, so it runs when the
// comparison fails, and japicmp's own failure message names only the two jars. A comparison that passed prints nothing.
@UntrackedTask(because = "It only prints a file and has no output.")
abstract class PrintApiReport : DefaultTask() {
    @get:Internal
    abstract val report: RegularFileProperty

    @TaskAction
    fun print() {
        val file = report.get().asFile
        if (!file.isFile) return
        val text = file.readText()
        // japicmp marks a change in the fourth character of its status column: `!` binary-incompatible, `*` source-incompatible,
        // a blank compatible. Both kinds fail the comparison, so a marked line means the report explains a failure.
        if (Regex("(?m)^\\s*[-+*=]{3}[*!]").containsMatchIn(text)) {
            logger.error("API changes (report: {}):\n{}", file, text)
        }
    }
}

// Both variants fail on a binary-incompatible and on a source-incompatible change, and let an addition pass.
fun JapicmpTask.configureCompatibility() {
    group = "verification"
    // The text report lists every incompatible class and member; the failure message names only the two jars.
    txtOutputFile = layout.buildDirectory.file("reports/api-compat/$name.txt")
    onlyModified = true
    failOnModification = true
    failOnSourceIncompatibility = true
    ignoreMissingClasses = true
}

// Registers the printer after the comparison task and makes it the comparison's finalizer.
fun TaskProvider<JapicmpTask>.printReportOnFailure() {
    val printer =
        tasks.register<PrintApiReport>("${name}Report") {
            report = this@printReportOnFailure.flatMap { it.txtOutputFile }
        }
    configure { finalizedBy(printer) }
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
        tasks
            .register<JapicmpTask>("apiCompat") {
                description = "Fails when the jar breaks the API of sh.ocx:ocx-sdk:$baseline."
                configureCompatibility()
                oldArchives.from(baselineJar)
                newArchives.from(tasks.named("jar"))
            }.apply { printReportOnFailure() }
    }

tasks.named("check") {
    dependsOn(apiCompat)
}

// The proof comparison of two jars named on the command line (-Pocx.proof.old, -Pocx.proof.new): the bytes of one
// generation against another, for the additive-contract proof. It fails on any incompatible change, binary or source.
val proofCompare =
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
proofCompare.printReportOnFailure()
