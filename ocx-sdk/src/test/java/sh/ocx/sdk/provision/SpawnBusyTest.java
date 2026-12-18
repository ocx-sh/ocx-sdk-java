package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.provision.support.Binaries;

/** C-212, S-262: the acceptance retries a binary that is busy and gives up on one that never starts. */
@Tag("provision")
@EnabledOnOs(OS.LINUX)
@Timeout(value = 60, unit = TimeUnit.SECONDS)
class SpawnBusyTest {
    @Test
    void acceptanceRetriesABusyBinary() throws Exception {
        Path binary = Binaries.accept();
        // warm the JVM paths of the spawn and the handshake, so only the busy window is under test
        new Smoke().accept(binary, Smoke.Requirement.none(), Source.EXPLICIT);
        CountDownLatch held = new CountDownLatch(1);
        Thread writer =
                new Thread(() -> {
                    try (FileChannel channel = FileChannel.open(binary, StandardOpenOption.WRITE)) {
                        held.countDown();
                        Thread.sleep(60);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
        writer.start();
        assertTrue(held.await(30, TimeUnit.SECONDS), "the writer never opened the binary");
        Found found = new Smoke().accept(binary, Smoke.Requirement.none(), Source.EXPLICIT);
        writer.join(30_000);
        assertNotNull(found.getVersion());
    }

    @Test
    void garbageIsRefusedAtOnceUnderOneSecond() {
        Path binary = Binaries.garbage();
        AtomicInteger waits = new AtomicInteger();
        Smoke smoke = new Smoke(delay -> waits.incrementAndGet());
        OcxProvisionException refused =
                assertThrows(
                        OcxProvisionException.class,
                        () -> smoke.accept(binary, Smoke.Requirement.none(), Source.EXPLICIT));
        assertInstanceOf(OcxException.class, refused.getCause());
        assertTrue(waits.get() <= 4, "at most five attempts leave four waits");
        // the real wait of the default acceptance, measured on the same garbage
        long real = System.nanoTime();
        try {
            new Smoke().accept(binary, Smoke.Requirement.none(), Source.EXPLICIT);
            fail("garbage was accepted");
        } catch (OcxProvisionException expected) {
            assertInstanceOf(OcxException.class, expected.getCause());
        }
        assertTrue(
                Duration.ofNanos(System.nanoTime() - real).compareTo(Duration.ofSeconds(1)) < 0,
                "the refusal took " + Duration.ofNanos(System.nanoTime() - real));
    }
}
