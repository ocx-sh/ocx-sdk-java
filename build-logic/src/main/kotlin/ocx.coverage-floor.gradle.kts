import org.gradle.testing.jacoco.tasks.JacocoCoverageVerification

plugins {
    jacoco
}

// The floor is 90 percent of lines and of branches (C-019), on the library module only: a Gradle plugin is gated by
// its TestKit matrix instead. JaCoCo skips `@Generated` code (ADR 0001, JAVA-CORE-01), so the generated tree needs
// no exclusion here.
val verification =
    tasks.named<JacocoCoverageVerification>("jacocoTestCoverageVerification") {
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
