package sh.ocx.sdk.retry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInfo;
import org.junit.jupiter.api.extension.ExtendWith;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.PackageWhichArgs;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.provision.support.Binaries;
import sh.ocx.sdk.provision.support.Bindings;
import sh.ocx.sdk.session.Session;

/**
 * C-212: a failure that is not retryable runs once. {@code OCX_SDK_TEST_EXPECT} picks the side: the accepted test
 * runs under {@code accept}, the refused one under {@code refuse}. Each side counts its cases against a floor.
 */
@Tag("integration")
@ExtendWith(Bindings.RequireBinary.class)
class RetryIntegrationTest {
    private static final int FLOOR = 1;
    private static final AtomicInteger RAN = new AtomicInteger();
    private static String expect;

    @BeforeAll
    static void readTheBinding() {
        expect = System.getenv("OCX_SDK_TEST_EXPECT");
        if (!"accept".equals(expect) && !"refuse".equals(expect)) {
            fail("OCX_SDK_TEST_EXPECT must be accept or refuse, found: " + expect);
        }
    }

    @BeforeEach
    void runsOnItsOwnSide(TestInfo info) {
        boolean refusedSide = info.getTestMethod().orElseThrow().getName().contains("Refused");
        assumeTrue(
                expect.equals(refusedSide ? "refuse" : "accept"),
                "this test describes the other binding side");
        RAN.incrementAndGet();
    }

    @AfterAll
    static void eachSideRanItsFloor() {
        assertNotNull(expect, "the binding was never read: OCX_SDK_TEST_EXPECT is unset");
        assertTrue(
                RAN.get() >= FLOOR,
                () -> expect + " side ran " + RAN.get() + " cases, the floor is " + FLOOR);
    }

    @Test
    void aFailingCommandIsNotRetried() {
        Path binary = Binaries.accept();
        List<String> seen = new java.util.concurrent.CopyOnWriteArrayList<>();
        AtomicInteger sleeps = new AtomicInteger();
        Ocx ocx =
                Session.empty()
                        .withVar(PublicEnv.OCX_OFFLINE, "1")
                        .applyTo(Ocx.of(binary))
                        .withStderrHandler((command, stderr) -> seen.add(command));
        RetryPolicy policy =
                RetryPolicy.defaults()
                        .withAttempts(4)
                        .withSleeper(delay -> sleeps.incrementAndGet());
        AtomicInteger calls = new AtomicInteger();
        OcxFailedException failure =
                assertThrows(
                        OcxFailedException.class,
                        () ->
                                policy.call(() -> {
                                    calls.incrementAndGet();
                                    return ocx.packageWhich(
                                            new PackageWhichArgs(List.of("nosuch/none:1")));
                                }));
        assertFalse(failure.isRetryable(), "the document is not retryable");
        assertEquals("package which", failure.getCommand());
        assertEquals(1, calls.get());
        assertEquals(0, sleeps.get());
        assertEquals(List.of("package which"), seen, "the handler saw exactly one process");
    }

    @Test
    void aRefusedBinaryIsNotRetried() {
        Ocx ocx = Ocx.of(Binaries.accept());
        AtomicInteger sleeps = new AtomicInteger();
        RetryPolicy policy =
                RetryPolicy.defaults()
                        .withAttempts(4)
                        .withSleeper(delay -> sleeps.incrementAndGet());
        AtomicInteger calls = new AtomicInteger();
        OcxException refusal =
                assertThrows(
                        OcxException.class,
                        () ->
                                policy.call(() -> {
                                    calls.incrementAndGet();
                                    return ocx.about();
                                }));
        assertTrue(
                refusal instanceof OcxContractMismatchException
                        || refusal instanceof OcxUnsupportedException,
                () -> "expected a refusal, found " + refusal);
        assertEquals(1, calls.get());
        assertEquals(0, sleeps.get());
    }
}
