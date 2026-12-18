package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxSpawnException;
import sh.ocx.sdk.OcxTimedOutException;

/**
 * C-212: the acceptance of one binary, run against a shell script that prints a handshake, so the unit tier reaches the
 * accepting and refusing paths of {@code Smoke.accept} without an {@code ocx} binary.
 */
@Timeout(60)
@EnabledOnOs(
        value = {OS.LINUX, OS.MAC},
        disabledReason = "the stand-in binary is a shell script")
class SmokeCoverageTest {
    @TempDir Path dir;

    private Path script(String name, String body) throws IOException {
        Path file = dir.resolve(name);
        Files.writeString(file, "#!/bin/sh\n" + body + "\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
        return file;
    }

    /** A regular file the kernel refuses to execute: the start fails with an IOException, as a busy binary does. */
    private Path notExecutable() throws IOException {
        Path file = dir.resolve("noexec");
        Files.writeString(file, "#!/bin/sh\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r--r--"));
        return file;
    }

    private Path handshake(String name) throws IOException {
        String corpus = System.getenv("SDKGEN_CORPUS");
        assertNotNull(corpus, "SDKGEN_CORPUS is set by the test task");
        return script(
                name, "cat '" + Path.of(corpus).resolve("captured_version/instance.json") + "'");
    }

    private static OcxProvisionException refused(Smoke smoke, Path binary, Smoke.Requirement need) {
        return assertThrows(
                OcxProvisionException.class, () -> smoke.accept(binary, need, Source.EXPLICIT));
    }

    @Test
    void aBinaryThatPrintsTheCurrentHandshakeIsAccepted() throws IOException {
        Path binary = handshake("ocx");
        Found found = new Smoke().accept(binary, Smoke.Requirement.none(), Source.EXPLICIT);
        assertEquals(Source.EXPLICIT, found.getSource());
        assertEquals(binary.toRealPath(), found.getPath().toRealPath());
        assertTrue(found.getVersion().startsWith("0."), found.getVersion());
    }

    @Test
    void aVersionRequirementTheBinaryMissesIsRefusedWithoutACause() throws IOException {
        Path binary = handshake("ocx");
        OcxProvisionException e =
                refused(new Smoke(), binary, new Smoke.Requirement("99.0.0", null));
        assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, e.getKind());
        assertNull(e.getCause());
    }

    @Test
    void aBinaryBelowTheGeneratedMinimumIsRefusedWithTheUnsupportedCause() throws IOException {
        Path binary = script("old", "printf '{\"schema_version\":2,\"version\":\"0.6.9\"}'");
        OcxProvisionException e = refused(new Smoke(), binary, Smoke.Requirement.none());
        assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, e.getKind());
        assertInstanceOf(OcxException.class, e.getCause());
        assertTrue(String.valueOf(e.getMessage()).contains("below the minimum"), e.getMessage());
    }

    @Test
    void aBinaryThatExitsWithoutADocumentIsRefusedByTheNameOfTheFailure() throws IOException {
        Path binary = script("fails", "exit 3");
        OcxProvisionException e = refused(new Smoke(), binary, Smoke.Requirement.none());
        assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, e.getKind());
        assertInstanceOf(OcxException.class, e.getCause());
        assertTrue(e.detail().contains("exited with code 3"), e.detail());
    }

    @Test
    void aBinaryThatCannotBeStartedIsTriedFiveTimesWithFourWaits() throws IOException {
        AtomicInteger waits = new AtomicInteger();
        Smoke smoke = new Smoke(delay -> waits.incrementAndGet());
        OcxProvisionException e = refused(smoke, notExecutable(), Smoke.Requirement.none());
        assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, e.getKind());
        assertInstanceOf(OcxSpawnException.class, e.getCause());
        assertTrue(e.detail().contains("could not be started"), e.detail());
        assertEquals(4, waits.get());
    }

    @Test
    void aBinaryThatNeverAnswersIsRefusedWhenTheBoundRunsOut() throws IOException {
        Path binary = script("ocx", "exec sleep 600");
        Smoke smoke = new Smoke(delay -> {}, Duration.ofMillis(200));
        OcxProvisionException e = refused(smoke, binary, Smoke.Requirement.none());
        assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, e.getKind());
        assertInstanceOf(OcxTimedOutException.class, e.getCause());
        assertTrue(e.detail().contains("did not answer"), e.detail());
    }

    @Test
    void anInterruptedWaitEndsTheRetryAndKeepsTheFlag() throws IOException {
        AtomicInteger waits = new AtomicInteger();
        Smoke smoke =
                new Smoke(delay -> {
                    waits.incrementAndGet();
                    throw new InterruptedException("stop");
                });
        try {
            OcxProvisionException e = refused(smoke, notExecutable(), Smoke.Requirement.none());
            assertInstanceOf(OcxSpawnException.class, e.getCause());
            assertEquals(1, waits.get());
            assertTrue(Thread.currentThread().isInterrupted(), "the interrupt flag is restored");
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void aPathThatIsNotAFileIsRefusedAtOnceWithoutAWait() {
        AtomicInteger waits = new AtomicInteger();
        OcxProvisionException e =
                refused(
                        new Smoke(delay -> waits.incrementAndGet()),
                        dir.resolve("missing"),
                        Smoke.Requirement.none());
        assertInstanceOf(OcxSpawnException.class, e.getCause());
        assertEquals(0, waits.get());
    }

    @Test
    void aBatchFileIsNeverRun() {
        OcxProvisionException e =
                refused(new Smoke(), dir.resolve("ocx.CMD"), Smoke.Requirement.none());
        assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, e.getKind());
        assertTrue(String.valueOf(e.getMessage()).contains("batch"), e.getMessage());
    }
}
