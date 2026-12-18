import me.champeau.gradle.japicmp.JapicmpTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.UntrackedTask
import org.gradle.workers.WorkerExecutor
import javax.inject.Inject

plugins {
    `java-library`
}

// C-169: the API-diff gate (SDK-API-01). `apiCompat` is bound to `check` either way, and which task it is gets decided
// here at configuration time: a plain task that says out loud it compared nothing while no release exists, or the
// japicmp comparison against the baseline release. No `onlyIf` and no ignored failure hides the gate.
// The key is `<project name>.api-baseline` and the coordinate `<group>:<project name>`, so every module that applies the
// convention names its own baseline. `excludes` lists what the comparison skips: a package pattern such as
// `sh.ocx.gradle.internal.*`, or a member written `pkg.Type#member()`.
abstract class ApiCompatExcludes {
    abstract val excludes: ListProperty<String>
}

val apiCompatExcludes = extensions.create<ApiCompatExcludes>("apiCompatExcludes")
val coordinate = "${project.group}:${project.name}"
val baselineKey = "${project.name}.api-baseline"

val baseline =
    providers
        .gradleProperty(baselineKey)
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

// Both variants fail on a binary-incompatible and on a source-incompatible change, and let an addition pass. This is the
// one place the flags are set: apiCompat, proofCompare and every self-test case call it, so the self-test proves the
// flags the real comparison runs with.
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
            description = "Reports that no API comparison ran: no release of $coordinate exists yet."
            // Built here, so the action holds a plain string and no reference to the script object (C-011).
            val skipLine = "API compat SKIPPED: no release of $coordinate exists yet ($baselineKey is empty)"
            doLast {
                logger.lifecycle(skipLine)
            }
        }
    } else {
        // A detached configuration keeps the baseline out of every project configuration, so it never reaches a lock file.
        val baselineJar =
            configurations.detachedConfiguration(dependencies.create("$coordinate:$baseline")).apply {
                isTransitive = false
            }
        tasks
            .register<JapicmpTask>("apiCompat") {
                description = "Fails when the jar breaks the API of $coordinate:$baseline."
                configureCompatibility()
                packageExcludes.addAll(apiCompatExcludes.excludes.map { list -> list.filter { '#' !in it } })
                methodExcludes.addAll(apiCompatExcludes.excludes.map { list -> list.filter { '#' in it } })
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

// The flags are proved, not trusted. Each directory of src/japicmpFixtures is one pair of tiny source trees, old/ and
// new/, plus an `expect` file that holds `pass` or `fail`. The pair is compiled with --release 17, packed into two jars
// and compared by the plugin's own task class, configured by the same configureCompatibility() as the real comparison.
// A case task passes only when the comparison ended the way `expect` says.
//
// JapicmpTask hands its work to a worker and returns, so a failed comparison surfaces after the action. The case task
// subclasses it, runs the plugin's own exec(), then waits for the worker itself and reads the outcome as a verdict. A
// mismatch fails the build and names the pair.
@UntrackedTask(because = "It prints a verdict on every run and has no output to track.")
abstract class JapicmpCase : JapicmpTask() {
    @get:Input
    abstract val caseName: Property<String>

    @get:Input
    abstract val expectation: Property<String>

    @get:Inject
    abstract val workers: WorkerExecutor

    @TaskAction
    override fun exec() {
        val passed =
            try {
                super.exec()
                workers.await()
                true
            } catch (e: Exception) {
                false
            }
        val expectedPass = expectation.get() == "pass"
        val verdict = if (passed) "pass" else "fail"
        if (passed != expectedPass) {
            throw GradleException(
                "API self-test ${caseName.get()}: the comparison should ${expectation.get()} but it ended with $verdict. " +
                    "The japicmp flags do not do what the gate relies on.",
            )
        }
        logger.lifecycle("API self-test ${caseName.get()}: expected ${expectation.get()}, got $verdict: ok")
    }
}

val fixtureRoot = layout.projectDirectory.dir("src/japicmpFixtures")
val fixtureCases =
    fixtureRoot.asFile
        .listFiles { f -> f.isDirectory }
        ?.map { it.name }
        ?.sorted()
        ?: emptyList()

fun String.camel() = split('-').joinToString("") { it.replaceFirstChar { c -> c.uppercase() } }

val caseTasks =
    fixtureCases.flatMap { case ->
        val jars =
            listOf("old", "new").associateWith { side ->
                val compile =
                    tasks.register<JavaCompile>("japicmpFixtureCompile${case.camel()}${side.camel()}") {
                        source(fixtureRoot.dir("$case/$side").asFileTree.matching { include("**/*.java") })
                        destinationDirectory = layout.buildDirectory.dir("japicmp-fixtures/$case/$side/classes")
                        classpath = files()
                        options.release = 17
                        options.encoding = "UTF-8"
                    }
                tasks.register<Jar>("japicmpFixtureJar${case.camel()}${side.camel()}") {
                    from(compile.flatMap { it.destinationDirectory })
                    destinationDirectory = layout.buildDirectory.dir("japicmp-fixtures/$case/$side")
                    archiveFileName = "$side.jar"
                }
            }
        val whole =
            tasks.register<JapicmpCase>("japicmpCase${case.camel()}") {
                description = "Compares the fixture pair $case and checks the verdict against its expect file."
                configureCompatibility()
                caseName = case
                expectation = providers.fileContents(fixtureRoot.file("$case/expect")).asText.map { it.trim() }
                oldArchives.from(jars.getValue("old").flatMap { it.archiveFile })
                newArchives.from(jars.getValue("new").flatMap { it.archiveFile })
                txtOutputFile = layout.buildDirectory.file("reports/api-compat/self-test-$case.txt")
            }
        // A pair with an `expect-binary-only` file is compared a second time with the source flag off, so a binary
        // break must fail on `failOnModification` alone. japicmp reports every binary break as a source break too,
        // so the plain comparison cannot tell whether that flag still holds.
        val binaryOnly =
            if (fixtureRoot.file("$case/expect-binary-only").asFile.isFile) {
                tasks.register<JapicmpCase>("japicmpCase${case.camel()}BinaryOnly") {
                    description = "Compares the fixture pair $case with failOnSourceIncompatibility off."
                    configureCompatibility()
                    failOnSourceIncompatibility = false
                    caseName = "$case (binary only)"
                    expectation = providers.fileContents(fixtureRoot.file("$case/expect-binary-only")).asText.map { it.trim() }
                    oldArchives.from(jars.getValue("old").flatMap { it.archiveFile })
                    newArchives.from(jars.getValue("new").flatMap { it.archiveFile })
                    txtOutputFile = layout.buildDirectory.file("reports/api-compat/self-test-$case-binary-only.txt")
                }
            } else {
                null
            }
        listOfNotNull(whole, binaryOnly)
    }

// The fixtures sit in the module that owns them, which is the library; a module without the directory shares the flags
// through configureCompatibility() and registers no self-test of its own.
val hasFixtures = fixtureRoot.asFile.isDirectory

if (hasFixtures) {
    val japicmpSelfTest =
        tasks.register("japicmpSelfTest") {
            group = "verification"
            description = "Proves the japicmp flags on fixture jar pairs: additions pass, removals and changes fail."
            dependsOn(caseTasks)
            val count = fixtureCases.size
            doLast {
                // A floor, so an emptied fixture directory cannot pass.
                check(count >= 5) { "japicmpSelfTest found $count fixture pairs; at least 5 are required" }
                logger.lifecycle("API self-test: $count cases")
            }
        }

    tasks.named("check") {
        dependsOn(japicmpSelfTest)
    }

    tasks.matching { it.name == "lint" }.configureEach {
        dependsOn(japicmpSelfTest)
    }
}

// `lint` is registered by the Java convention plugin, which may be applied before or after this one.
tasks.matching { it.name == "lint" }.configureEach {
    dependsOn(apiCompat)
}
