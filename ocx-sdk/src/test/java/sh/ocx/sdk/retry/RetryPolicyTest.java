package sh.ocx.sdk.retry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.Contract;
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
}
