package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.Roots;

/** C-211, C-212, S-256, S-260: the report set, the batch-file rule and the relative pin. */
class DiscoveryRulesTest {
    @Test
    void reportSetExcludesErrorDocument() {
        long roots = 0;
        for (Field field : Roots.class.getDeclaredFields()) {
            if (Modifier.isPublic(field.getModifiers())
                    && Modifier.isStatic(field.getModifiers())) {
                roots++;
            }
        }
        assertTrue(roots > 1, "the scan found the Roots entries");
        assertFalse(Contract.reports().contains("ErrorDocument"));
        assertEquals(roots - 1, Contract.reports().size());
    }

    @Test
    void batchFilesAreRefusedBeforeAnythingRuns() {
        AtomicInteger waits = new AtomicInteger();
        Smoke smoke = new Smoke(delay -> waits.incrementAndGet());
        for (String name : new String[] {"ocx.cmd", "ocx.CMD", "ocx.bat", "OCX.Bat"}) {
            OcxProvisionException failure =
                    assertThrows(
                            OcxProvisionException.class,
                            () ->
                                    smoke.accept(
                                            Path.of("/nonexistent", name),
                                            Smoke.Requirement.none(),
                                            Source.EXPLICIT));
            assertEquals(OcxProvisionException.Kind.INCOMPATIBLE, failure.getKind());
        }
        assertEquals(0, waits.get());
    }

    @Test
    void relativePinIsRejected() throws Exception {
        AtomicInteger started = new AtomicInteger();
        Smoke counting =
                new Smoke() {
                    @Override
                    Found accept(Path binary, Requirement requirement, Source source) {
                        started.incrementAndGet();
                        throw new AssertionError("a process would start for " + binary);
                    }
                };
        Path scratch = Files.createTempDirectory("ocx-relative-pin");
        Files.writeString(scratch.resolve("ocx"), "x");
        for (String pin : new String[] {"ocx", "./ocx", "bin/ocx", "../ocx"}) {
            Resolved resolved =
                    Resolved.of(
                            ProvisionOptions.defaults()
                                    .withPlatform("Linux", "amd64")
                                    .withEnvironment(
                                            Map.of(
                                                    "OCX_BINARY_PIN",
                                                    pin,
                                                    "PATH",
                                                    scratch.toString())));
            OcxProvisionException failure =
                    assertThrows(
                            OcxProvisionException.class,
                            () -> Discovery.discover(resolved, counting));
            assertEquals(OcxProvisionException.Kind.PIN_REJECTED, failure.getKind());
            assertTrue(
                    String.valueOf(failure.getMessage()).contains("must be an absolute path"), pin);
        }
        assertEquals(0, started.get());
    }
}
