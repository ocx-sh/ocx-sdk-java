package sh.ocx.gradle.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/** The outcomes of {@code ocxVerify} for a stale, a missing and an absent lock, and for a green project. */
@Timeout(1800)
class VerifyTest {
    private static final String EXTRA_TOOL =
            "\n[group.added.tools]\n"
                    + "jq = \"ocx.sh/jqlang/jq:1.8.2@sha256:"
                    + "c295300441831e002c0ba54df8e6126cdd4064c63be2464bdc6b68d0012beec6\"\n";

    private static String named(String variant, String text) {
        return "variant '" + variant + "': " + text;
    }

    @Test
    void lockCheckOutcomes() throws IOException {
        FixtureProject stale = FixtureProject.create("kts-lifecycle");
        stale.write("ocx.toml", stale.read("ocx.toml") + EXTRA_TOOL);
        FixtureProject missing = FixtureProject.create("kts-lifecycle");
        Files.delete(missing.path("ocx.lock"));
        FixtureProject none = FixtureProject.create("kts-lifecycle");
        Files.delete(none.path("ocx.toml"));
        Files.delete(none.path("ocx.lock"));
        FixtureProject green = FixtureProject.create("kts-lifecycle");

        BuildResult staleCheck = FunctionalSupport.buildAndFail(stale.dir(), "check");
        BuildResult staleVerify = FunctionalSupport.buildAndFail(stale.dir(), "ocxVerify");
        BuildResult missingVerify = FunctionalSupport.buildAndFail(missing.dir(), "ocxVerify");
        BuildResult noneVerify = FunctionalSupport.build(none.dir(), "ocxVerify");
        BuildResult noneCheck = FunctionalSupport.build(none.dir(), "check");
        BuildResult greenFirst = FunctionalSupport.build(green.dir(), "ocxVerify");
        BuildResult greenSecond = FunctionalSupport.build(green.dir(), "ocxVerify");

        for (BuildResult result : new BuildResult[] {staleCheck, staleVerify}) {
            String output = result.getOutput();
            assertTrue(output.contains("ocx exit 88"), named("stale", output));
            assertTrue(output.contains("ocxLock"), named("stale", output));
        }
        String missingOutput = missingVerify.getOutput();
        assertTrue(missingOutput.contains("lock_missing"), named("missing", missingOutput));
        assertTrue(
                missingOutput.contains(
                        "No ocx.lock. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit it."),
                named("missing", missingOutput));
        assertEquals(
                TaskOutcome.NO_SOURCE,
                FunctionalSupport.outcomeOf(noneVerify, ":ocxVerify"),
                named("none", noneVerify.getOutput()));
        assertEquals(
                TaskOutcome.NO_SOURCE,
                FunctionalSupport.outcomeOf(noneCheck, ":ocxVerify"),
                named("none, check", noneCheck.getOutput()));
        assertEquals(
                TaskOutcome.SUCCESS,
                FunctionalSupport.outcomeOf(greenFirst, ":ocxVerify"),
                named("green, first run", greenFirst.getOutput()));
        assertEquals(
                TaskOutcome.UP_TO_DATE,
                FunctionalSupport.outcomeOf(greenSecond, ":ocxVerify"),
                named("green, second run", greenSecond.getOutput()));
    }
}
