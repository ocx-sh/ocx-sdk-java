package sh.ocx.gradle.lifecycle;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/** {@code build} never writes the lock; {@code ocxPull} runs on every request; {@code ocxLock} writes it on demand. */
@Timeout(1800)
class LifecycleTest {
    /**
     * The declaration of the basic fixture without the {@code extra} group. Dropping a tool makes the lock stale and
     * needs no registry lookup, which Gradle {@code --offline} would refuse for a tool that is new.
     */
    private static final String WITHOUT_EXTRA =
            "[tools]\n"
                    + "jq = \"ocx.sh/jqlang/jq:1.8.2@sha256:"
                    + "c295300441831e002c0ba54df8e6126cdd4064c63be2464bdc6b68d0012beec6\"\n"
                    + "\n[group.codegen.tools]\n"
                    + "jq = \"ocx.sh/jqlang/jq:1.8.2@sha256:"
                    + "c295300441831e002c0ba54df8e6126cdd4064c63be2464bdc6b68d0012beec6\"\n"
                    + "\n[env]\nFIXTURE_MARK = \"plugin-fixture\"\n";

    /** The basic fixture has no base plugin, so the build and check tasks come from this line. */
    private static FixtureProject basicWithBuild() {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts") + "\napply(plugin = \"base\")\n");
        return project;
    }

    @Test
    void buildNeverWritesTheLock() throws IOException {
        FixtureProject project = basicWithBuild();
        Path lock = project.path("ocx.lock");
        // An old mtime, so any rewrite moves it by years and cannot hide in the file system's
        // clock.
        FileTime old = FileTime.from(Instant.parse("2020-01-01T00:00:00Z"));
        Files.setLastModifiedTime(lock, old);
        byte[] before = Files.readAllBytes(lock);

        BuildResult built = FunctionalSupport.build(project.dir(), "build");
        BuildResult builtAgain = FunctionalSupport.build(project.dir(), "build");

        // The positive control: the build ran the check that reads the lock.
        FunctionalSupport.assertExecuted(built, ":ocxVerify");
        assertNull(built.task(":ocxLock"), built.getOutput());
        assertNull(builtAgain.task(":ocxLock"), builtAgain.getOutput());
        assertArrayEquals(before, Files.readAllBytes(lock), "ocx.lock bytes after build");
        assertEquals(old, Files.getLastModifiedTime(lock), "ocx.lock mtime after build");
    }

    @Test
    void pullRunsOnEveryRequest() {
        FixtureProject project = basicWithBuild();

        BuildResult first = FunctionalSupport.build(project.dir(), "ocxPull");
        BuildResult second = FunctionalSupport.build(project.dir(), "ocxPull");

        FunctionalSupport.assertExecuted(first, ":ocxPull");
        assertEquals(
                TaskOutcome.SUCCESS,
                FunctionalSupport.outcomeOf(second, ":ocxPull"),
                second.getOutput());
        assertFalse(second.getOutput().contains("UP-TO-DATE"), second.getOutput());
    }

    @Test
    void lockRewritesAStaleLockOnce() throws IOException {
        FixtureProject project = basicWithBuild();
        Path lock = project.path("ocx.lock");
        project.write("ocx.toml", WITHOUT_EXTRA);
        byte[] stale = Files.readAllBytes(lock);

        BuildResult first = FunctionalSupport.build(project.dir(), "ocxLock");
        byte[] afterFirst = Files.readAllBytes(lock);
        BuildResult second = FunctionalSupport.build(project.dir(), "ocxLock");
        byte[] afterSecond = Files.readAllBytes(lock);
        BuildResult verified = FunctionalSupport.build(project.dir(), "ocxVerify");

        FunctionalSupport.assertExecuted(first, ":ocxLock");
        FunctionalSupport.assertExecuted(second, ":ocxLock");
        assertNotEquals(
                new String(stale, java.nio.charset.StandardCharsets.UTF_8),
                new String(afterFirst, java.nio.charset.StandardCharsets.UTF_8),
                "ocxLock left the stale lock as it was");
        assertArrayEquals(afterFirst, afterSecond, "a second ocxLock changed the lock");
        FunctionalSupport.assertExecuted(verified, ":ocxVerify");
    }
}
