package sh.ocx.sdk.retry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.RetryFailures;

/** C-207: the classification of a failure, from the exception's own command and the generated tables. */
class RetryPolicyTest {
    private static final RetryPolicy POLICY = RetryPolicy.defaults();
    private static final RetryPolicy OPT_IN = RetryPolicy.defaults().withMutating(true);

    private static List<String> commands() {
        List<String> all = List.copyOf(Contract.commands());
        assertTrue(all.size() >= 20, "the contract lists its commands: " + all.size());
        return all;
    }

    private static String readOnly() {
        return commands().stream()
                .filter(c -> !Contract.isMutating(c) && !Contract.isPassthrough(c))
                .findFirst()
                .orElseThrow();
    }

    private static String mutating() {
        return commands().stream()
                .filter(c -> Contract.isMutating(c) && !Contract.isPassthrough(c))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void mutatingNeedsOptIn() {
        String command = mutating();
        Throwable failure = RetryFailures.failed(command, true);
        assertFalse(POLICY.shouldRetry(failure), command);
        assertTrue(OPT_IN.shouldRetry(failure), command);
        assertTrue(POLICY.shouldRetry(RetryFailures.failed(readOnly(), true)));
    }

    @Test
    void neverRetriesPassthrough() {
        int seen = 0;
        for (String command : commands()) {
            if (!Contract.isPassthrough(command)) {
                continue;
            }
            seen++;
            Throwable failure = RetryFailures.failed(command, true);
            assertFalse(POLICY.shouldRetry(failure), command);
            assertFalse(OPT_IN.shouldRetry(failure), command);
        }
        assertTrue(seen >= 5, "the contract has passthrough commands: " + seen);
    }

    @Test
    void neverRetriesAnUnknownOrEmptyCommand() {
        for (String command : List.of("", "no such command", "package  push", "Package Push")) {
            Throwable failure = RetryFailures.failed(command, true);
            assertFalse(POLICY.shouldRetry(failure), command);
            assertFalse(OPT_IN.shouldRetry(failure), command);
        }
        assertFalse(OPT_IN.shouldRetry(RetryFailures.cancelled()));
    }

    @Test
    void everyCommandFollowsItsSet() {
        for (String command : commands()) {
            boolean passthrough = Contract.isPassthrough(command);
            boolean mutating = Contract.isMutating(command);
            Throwable failure = RetryFailures.failed(command, true);
            assertEquals(!passthrough && !mutating, POLICY.shouldRetry(failure), command);
            assertEquals(!passthrough, OPT_IN.shouldRetry(failure), command);
            assertFalse(POLICY.shouldRetry(RetryFailures.failed(command, false)), command);
            assertFalse(OPT_IN.shouldRetry(RetryFailures.failed(command, false)), command);
        }
    }

    @Test
    void classificationReadsNoMessage() {
        for (String command : commands()) {
            Throwable one = RetryFailures.failed(command, true, "one");
            Throwable other =
                    RetryFailures.failed(command, true, "connection refused, retry later");
            assertEquals(POLICY.shouldRetry(one), POLICY.shouldRetry(other), command);
            assertEquals(OPT_IN.shouldRetry(one), OPT_IN.shouldRetry(other), command);
        }
    }

    @Test
    void exitedFollowsItsExitCode() {
        String command = readOnly();
        assertTrue(POLICY.shouldRetry(RetryFailures.exited(command, 75)));
        assertFalse(POLICY.shouldRetry(RetryFailures.exited(command, 1)));
        assertFalse(POLICY.shouldRetry(RetryFailures.exited(mutating(), 75)));
        assertTrue(OPT_IN.shouldRetry(RetryFailures.exited(mutating(), 75)));
    }

    @Test
    void timedOutAndCancelledAreNotRetried() {
        for (String command : commands()) {
            assertFalse(OPT_IN.shouldRetry(RetryFailures.timedOut(command)), command);
        }
        assertFalse(OPT_IN.shouldRetry(RetryFailures.cancelled()));
    }

    @Test
    void otherThrowablesAreNotRetried() {
        assertFalse(OPT_IN.shouldRetry(new IllegalStateException("x")));
        assertFalse(
                OPT_IN.shouldRetry(new java.io.UncheckedIOException(new java.io.IOException("x"))));
        assertFalse(OPT_IN.shouldRetry(new OutOfMemoryError()));
    }

    @Test
    void defaultsMatchTheSharedSchedule() {
        assertEquals(3, POLICY.getAttempts());
        assertEquals(Duration.ofSeconds(1), POLICY.getInitialDelay());
        assertEquals(Duration.ofSeconds(30), POLICY.getMaxDelay());
        assertTrue(POLICY.isJitter());
        assertFalse(POLICY.isMutating());
    }

    @Test
    void delayWithoutJitterIsTheBound() {
        RetryPolicy exact = POLICY.withJitter(false);
        long[] seconds = {1, 2, 4, 8, 16, 30, 30, 30};
        for (int retry = 1; retry <= seconds.length; retry++) {
            assertEquals(
                    Duration.ofSeconds(seconds[retry - 1]), exact.delay(retry), "retry " + retry);
        }
    }

    @Test
    void delayWithJitterStaysInsideTheBound() {
        long max = Duration.ofSeconds(4).toNanos();
        long below = 0;
        for (int i = 0; i < 10_000; i++) {
            long nanos = POLICY.delay(3).toNanos();
            assertTrue(nanos >= 0 && nanos <= max, "draw " + nanos);
            if (nanos < max) {
                below++;
            }
        }
        assertTrue(below > 0, "the draws are spread, not pinned to the bound");
    }

    @Test
    void extremeValuesSaturate() {
        RetryPolicy exact = POLICY.withJitter(false);
        assertEquals(exact.delay(1), exact.delay(0));
        assertEquals(exact.delay(1), exact.delay(-1));
        assertEquals(exact.delay(1), exact.delay(Integer.MIN_VALUE));
        Duration huge = Duration.ofDays(200_000);
        for (boolean jitter : new boolean[] {false, true}) {
            RetryPolicy wide = POLICY.withJitter(jitter).withInitialDelay(huge).withMaxDelay(huge);
            for (int retry : new int[] {1, 2, 63, 64, 1000, Integer.MAX_VALUE}) {
                long nanos = wide.delay(retry).toNanos();
                assertTrue(nanos >= 0, "jitter " + jitter + " retry " + retry + ": " + nanos);
            }
        }
        RetryPolicy capped = exact.withMaxDelay(huge);
        assertEquals(Long.MAX_VALUE, capped.delay(Integer.MAX_VALUE).toNanos());
        assertEquals(Duration.ofSeconds(30), exact.delay(Integer.MAX_VALUE));
        assertEquals(
                Duration.ofSeconds(5),
                exact.withInitialDelay(Duration.ofSeconds(60))
                        .withMaxDelay(Duration.ofSeconds(5))
                        .delay(1));
        assertEquals(Duration.ZERO, exact.withInitialDelay(Duration.ZERO).delay(Integer.MAX_VALUE));
    }

    @Test
    void attemptsAreKeptAsGiven() {
        assertEquals(0, POLICY.withAttempts(0).getAttempts());
        assertEquals(-5, POLICY.withAttempts(-5).getAttempts());
    }

    private static final class Recorder implements Sleeper {
        final List<Duration> waits = new java.util.ArrayList<>();

        @Override
        public void sleep(Duration delay) {
            waits.add(delay);
        }
    }

    private static RetryPolicy recorded(Recorder rec) {
        return POLICY.withJitter(false).withSleeper(rec);
    }

    @Test
    void returnsTheSameInstanceWhenAttemptsRunOut() {
        String command = readOnly();
        Recorder rec = new Recorder();
        List<OcxException> thrown = new java.util.ArrayList<>();
        OcxException seen =
                assertThrows(
                        OcxException.class,
                        () ->
                                recorded(rec)
                                        .call(() -> {
                                            OcxException e = RetryFailures.failed(command, true);
                                            thrown.add(e);
                                            throw e;
                                        }));
        assertEquals(3, thrown.size());
        assertSame(thrown.get(2), seen);
        assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), rec.waits);
    }

    @Test
    void nonOcxExceptionPropagatesAtOnce() {
        Recorder rec = new Recorder();
        AtomicInteger calls = new AtomicInteger();
        IllegalStateException boom = new IllegalStateException("x");
        IllegalStateException seen =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                recorded(rec)
                                        .call(() -> {
                                            calls.incrementAndGet();
                                            throw boom;
                                        }));
        assertSame(boom, seen);
        assertEquals(1, calls.get());
        assertTrue(rec.waits.isEmpty());
    }

    @Test
    void nonRetryableFailureIsRethrownAtOnce() {
        Recorder rec = new Recorder();
        AtomicInteger calls = new AtomicInteger();
        OcxException failure = RetryFailures.failed(readOnly(), false);
        assertSame(
                failure,
                assertThrows(
                        OcxException.class,
                        () ->
                                recorded(rec)
                                        .call(() -> {
                                            calls.incrementAndGet();
                                            throw failure;
                                        })));
        assertEquals(1, calls.get());
        assertTrue(rec.waits.isEmpty());
    }

    @Test
    void waitsOnlyBetweenAttempts() {
        String command = readOnly();
        for (int total : new int[] {1, 2, 4}) {
            Recorder rec = new Recorder();
            AtomicInteger calls = new AtomicInteger();
            assertThrows(
                    OcxException.class,
                    () ->
                            recorded(rec)
                                    .withAttempts(total)
                                    .call(() -> {
                                        calls.incrementAndGet();
                                        throw RetryFailures.failed(command, true);
                                    }));
            assertEquals(total, calls.get());
            assertEquals(total - 1, rec.waits.size(), "attempts " + total);
        }
        Recorder rec = new Recorder();
        assertThrows(
                OcxException.class,
                () ->
                        recorded(rec)
                                .withAttempts(0)
                                .call(() -> {
                                    throw RetryFailures.failed(command, true);
                                }));
        assertTrue(rec.waits.isEmpty(), "attempts below 1 count as 1");
    }

    @Test
    void returnsTheValueAfterARetry() {
        String command = readOnly();
        Recorder rec = new Recorder();
        AtomicInteger calls = new AtomicInteger();
        String value =
                recorded(rec)
                        .call(() -> {
                            if (calls.incrementAndGet() < 3) {
                                throw RetryFailures.failed(command, true);
                            }
                            return "ok";
                        });
        assertEquals("ok", value);
        assertEquals(3, calls.get());
        assertEquals(2, rec.waits.size());
    }

    @Test
    void executeBehavesAsCallForARunnable() {
        String command = readOnly();
        Recorder rec = new Recorder();
        AtomicInteger calls = new AtomicInteger();
        recorded(rec)
                .execute(() -> {
                    if (calls.incrementAndGet() < 2) {
                        throw RetryFailures.failed(command, true);
                    }
                });
        assertEquals(2, calls.get());
        assertEquals(1, rec.waits.size());
        OcxException failure = RetryFailures.failed(command, false);
        assertSame(
                failure,
                assertThrows(
                        OcxException.class,
                        () ->
                                recorded(rec)
                                        .execute(() -> {
                                            throw failure;
                                        })));
    }

    @Test
    void aCancelledTokenStartsNoWait() {
        String command = readOnly();
        CancelToken token = new CancelToken();
        token.cancel();
        Recorder rec = new Recorder();
        AtomicInteger calls = new AtomicInteger();
        assertThrows(
                OcxCancelledException.class,
                () ->
                        recorded(rec)
                                .withCancel(token)
                                .call(() -> {
                                    calls.incrementAndGet();
                                    throw RetryFailures.failed(command, true);
                                }));
        assertEquals(1, calls.get());
        assertTrue(rec.waits.isEmpty());
    }

    @Test
    @Timeout(60)
    void cancelDuringWaitEndsWithin50ms() throws Exception {
        String command = readOnly();
        CancelToken token = new CancelToken();
        RetryPolicy policy =
                POLICY.withJitter(false).withInitialDelay(Duration.ofSeconds(30)).withCancel(token);
        // warm the exception and wait paths so class loading is not part of the measurement
        CancelToken warm = new CancelToken();
        warm.cancel();
        assertThrows(
                OcxCancelledException.class,
                () ->
                        policy.withCancel(warm)
                                .call(() -> {
                                    throw RetryFailures.failed(command, true);
                                }));
        CountDownLatch firstAttempt = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        long[] endedAt = new long[1];
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<Throwable> result =
                    pool.submit(() -> {
                        try {
                            policy.call(() -> {
                                calls.incrementAndGet();
                                firstAttempt.countDown();
                                throw RetryFailures.failed(command, true);
                            });
                            return null;
                        } catch (Throwable t) {
                            endedAt[0] = System.nanoTime();
                            return t;
                        }
                    });
            assertTrue(firstAttempt.await(30, TimeUnit.SECONDS));
            long cancelledAt = System.nanoTime();
            token.cancel();
            Throwable thrown = result.get(30, TimeUnit.SECONDS);
            assertTrue(thrown instanceof OcxCancelledException, String.valueOf(thrown));
            assertEquals(1, calls.get(), "no further attempt");
            long millis = TimeUnit.NANOSECONDS.toMillis(endedAt[0] - cancelledAt);
            assertTrue(millis < 50, "ended " + millis + " ms after the cancel");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Timeout(60)
    void interruptDuringWaitSetsTheFlag() {
        String command = readOnly();
        try {
            Thread.currentThread().interrupt();
            OcxCancelledException thrown =
                    assertThrows(
                            OcxCancelledException.class,
                            () ->
                                    POLICY.call(() -> {
                                        throw RetryFailures.failed(command, true);
                                    }));
            assertTrue(thrown.getCause() instanceof InterruptedException);
            assertTrue(Thread.currentThread().isInterrupted(), "the flag is set again");
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void interruptFromASleeperSetsTheFlag() {
        String command = readOnly();
        try {
            assertThrows(
                    OcxCancelledException.class,
                    () ->
                            POLICY.withSleeper(
                                            d -> {
                                                throw new InterruptedException("stop");
                                            })
                                    .call(() -> {
                                        throw RetryFailures.failed(command, true);
                                    }));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }
}
