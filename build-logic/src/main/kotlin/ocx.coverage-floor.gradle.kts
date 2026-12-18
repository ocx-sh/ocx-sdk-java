import org.gradle.api.tasks.SourceSetContainer
import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification

plugins {
    jacoco
}

// The floor is 90 percent of lines and of branches (C-019), on the library module only: a Gradle plugin is gated by
// its TestKit matrix instead. It judges the hand-written packages session, retry and provision alone. The generated
// tree holds classes without `@Generated` (the spawn and JSON layer), so JaCoCo cannot tell them apart by mark; the
// class filter below names the hand packages instead, and the conformance tests guard the generated tree.
val handPackages = listOf("session", "retry", "provision").map { "sh/ocx/sdk/$it/**" }

val verification =
    tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
        classDirectories.setFrom(
            project.extensions.getByType<SourceSetContainer>().named("main").map {
                it.output.classesDirs.asFileTree
                    .matching { include(handPackages) }
            },
        )
        violationRules {
            rule {
                limit {
                    counter = "LINE"
                    minimum = "0.90".toBigDecimal()
                }
                limit {
                    counter = "BRANCH"
                    minimum = "0.90".toBigDecimal()
                }
            }
        }
    }

tasks.named("check") {
    dependsOn(verification)
}
