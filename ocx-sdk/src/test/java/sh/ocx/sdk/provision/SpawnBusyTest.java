package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import sh.ocx.sdk.OcxSpawnException;
import sh.ocx.sdk.provision.support.Binaries;

/** C-212, S-262: the acceptance retries a binary that is busy and gives up on one that never starts. */
@Tag("provision")
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SpawnBusyTest {
    @Test
    @EnabledOnOs(
            value = OS.LINUX,
            disabledReason =
                    "a busy executable is refused only on Linux; verify-deep covers the other systems")
    void acceptanceRetriesABusyBinary() throws Exception {
        Path binary = Binaries.accept();
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch waited = new CountDownLatch(1);
        CountDownLatch closed = new CountDownLatch(1);
        AtomicInteger waits = new AtomicInteger();
        Thread writer =
                new Thread(() -> {
                    try (FileChannel channel = FileChannel.open(binary, StandardOpenOption.WRITE)) {
                        held.countDown();
                        // the write channel stays open until the acceptance has refused the binary
                        // once
                        waited.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    } finally {
                        closed.countDown();
                    }
                });
        writer.start();
        assertTrue(held.await(30, TimeUnit.SECONDS), "the writer never opened the binary");
        Smoke smoke =
                new Smoke(delay -> {
                    waits.incrementAndGet();
                    waited.countDown();
                    // the next attempt starts only after the channel is closed
                    closed.await(30, TimeUnit.SECONDS);
                });
        Found found = smoke.accept(binary, Smoke.Requirement.none(), Source.EXPLICIT);
        writer.join(30_000);
        assertNotNull(found.getVersion());
        assertEquals(1, waits.get(), "the first attempt found the binary busy, the second did not");
    }

    @Test
    @EnabledOnOs(
            value = {OS.LINUX, OS.MAC},
            disabledReason = "the retry of a refused start is Unix only; Windows has none")
    void garbageIsRefusedAfterFiveAttemptsAndFourWaits() {
        Path binary = Binaries.garbage();
        AtomicInteger waits = new AtomicInteger();
        Smoke smoke = new Smoke(delay -> waits.incrementAndGet());
        OcxProvisionException refused =
                assertThrows(
                        OcxProvisionException.class,
                        () -> smoke.accept(binary, Smoke.Requirement.none(), Source.EXPLICIT));
        assertInstanceOf(OcxSpawnException.class, refused.getCause());
        assertEquals(4, waits.get(), "five attempts leave four waits");
    }
}
