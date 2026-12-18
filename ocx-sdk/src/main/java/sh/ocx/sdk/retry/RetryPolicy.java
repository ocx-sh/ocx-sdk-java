package sh.ocx.sdk.retry;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.OcxException;

/**
 * How often, and how long apart, a failed {@code ocx} call is retried. Immutable and thread-safe.
 *
 * <p>The defaults are the family's shared schedule: 3 attempts in total, a 1 s first wait that doubles up to a 30 s cap,
 * full jitter, no retry of a mutating command, no cancel token, real waiting.
 */
public final class RetryPolicy {
    private static final long SLICE_MILLIS = 10;
    private static final RetryPolicy DEFAULTS =
            new RetryPolicy(
                    3, Duration.ofSeconds(1), Duration.ofSeconds(30), true, false, null, null);

    private final int attempts;
    private final Duration initialDelay;
    private final Duration maxDelay;
    private final boolean jitter;
    private final boolean mutating;
    private final @Nullable CancelToken cancel;
    private final @Nullable Sleeper sleeper;

    private RetryPolicy(
            int attempts,
            Duration initialDelay,
            Duration maxDelay,
            boolean jitter,
            boolean mutating,
            @Nullable CancelToken cancel,
            @Nullable Sleeper sleeper) {
        this.attempts = attempts;
        this.initialDelay = initialDelay;
        this.maxDelay = maxDelay;
        this.jitter = jitter;
        this.mutating = mutating;
        this.cancel = cancel;
        this.sleeper = sleeper;
    }

    /**
     * Returns the shared default schedule.
     *
     * @return the default policy
     */
    public static RetryPolicy defaults() {
        return DEFAULTS;
    }

    /**
     * Sets the total attempts, the first call included. A value below 1 counts as 1 when the policy runs; the getter
     * returns the value as given.
     *
     * @param attempts the total attempts
     * @return a new policy
     */
    public RetryPolicy withAttempts(int attempts) {
        return new RetryPolicy(attempts, initialDelay, maxDelay, jitter, mutating, cancel, sleeper);
    }

    /**
     * Sets the wait bound before the first retry.
     *
     * @param delay the bound
     * @return a new policy
     * @throws IllegalArgumentException when the delay is negative
     */
    public RetryPolicy withInitialDelay(Duration delay) {
        return new RetryPolicy(
                attempts, nonNegative(delay), maxDelay, jitter, mutating, cancel, sleeper);
    }

    /**
     * Sets the largest wait bound.
     *
     * @param delay the bound
     * @return a new policy
     * @throws IllegalArgumentException when the delay is negative
     */
    public RetryPolicy withMaxDelay(Duration delay) {
        return new RetryPolicy(
                attempts, initialDelay, nonNegative(delay), jitter, mutating, cancel, sleeper);
    }

    /**
     * Sets whether a wait is drawn from [0, bound] (true) or is exactly the bound (false).
     *
     * @param jitter true for full jitter
     * @return a new policy
     */
    public RetryPolicy withJitter(boolean jitter) {
        return new RetryPolicy(attempts, initialDelay, maxDelay, jitter, mutating, cancel, sleeper);
    }

    /**
     * Sets whether a command the contract classes as mutating may be retried. A passthrough command is never retried.
     *
     * @param mutating true to retry mutating commands
     * @return a new policy
     */
    public RetryPolicy withMutating(boolean mutating) {
        return new RetryPolicy(attempts, initialDelay, maxDelay, jitter, mutating, cancel, sleeper);
    }

    /**
     * Sets a token that ends a wait early.
     *
     * @param token the generated cancel token
     * @return a new policy
     */
    public RetryPolicy withCancel(CancelToken token) {
        return new RetryPolicy(attempts, initialDelay, maxDelay, jitter, mutating, token, sleeper);
    }

    /**
     * Replaces the real wait, so a test runs without delay and can record the waits.
     *
     * @param sleeper the replacement
     * @return a new policy
     */
    public RetryPolicy withSleeper(Sleeper sleeper) {
        return new RetryPolicy(attempts, initialDelay, maxDelay, jitter, mutating, cancel, sleeper);
    }

    private static Duration nonNegative(Duration delay) {
        if (delay.isNegative()) {
            throw new IllegalArgumentException("a delay must not be negative");
        }
        return delay;
    }

    /**
     * Returns the total attempts as set.
     *
     * @return the attempts, the first call included
     */
    public int getAttempts() {
        return attempts;
    }

    /**
     * Returns the wait bound before the first retry.
     *
     * @return the bound
     */
    public Duration getInitialDelay() {
        return initialDelay;
    }

    /**
     * Returns the largest wait bound.
     *
     * @return the bound
     */
    public Duration getMaxDelay() {
        return maxDelay;
    }

    /**
     * Tells whether the wait is drawn with full jitter.
     *
     * @return true for jitter
     */
    public boolean isJitter() {
        return jitter;
    }

    /**
     * Tells whether a mutating command may be retried.
     *
     * @return true when it may
     */
    public boolean isMutating() {
        return mutating;
    }

    /**
     * Decides what {@link #call} decides after a failed attempt. Reads no message.
     *
     * @param failure what the attempt threw
     * @return true when another attempt is allowed by the classification
     */
    public boolean shouldRetry(Throwable failure) {
        Objects.requireNonNull(failure, "failure");
        if (!(failure instanceof OcxException ocx) || !ocx.isRetryable()) {
            return false;
        }
        String command = ocx.getCommand();
        if (command == null
                || !Contract.isKnownCommand(command)
                || Contract.isPassthrough(command)) {
            return false;
        }
        return mutating || !Contract.isMutating(command);
    }

    /**
     * Returns the wait before retry number {@code retry}, counted from 1. A value below 1 counts as 1.
     *
     * @param retry the retry number
     * @return the wait
     */
    public Duration delay(int retry) {
        long bound = boundNanos(retry);
        if (!jitter || bound == 0) {
            return Duration.ofNanos(bound);
        }
        ThreadLocalRandom random = ThreadLocalRandom.current();
        // + 1 would wrap at Long.MAX_VALUE; masking the sign bit is a uniform draw over [0,
        // Long.MAX_VALUE].
        return Duration.ofNanos(
                bound == Long.MAX_VALUE
                        ? random.nextLong() & Long.MAX_VALUE
                        : random.nextLong(0, bound + 1));
    }

    private long boundNanos(int retry) {
        long max = saturatedNanos(maxDelay);
        long start = Math.min(saturatedNanos(initialDelay), max);
        int shift = Math.max(retry, 1) - 1;
        if (start == 0) {
            return 0;
        }
        if (shift >= Long.SIZE - 1 || start > (Long.MAX_VALUE >> shift)) {
            return max;
        }
        return Math.min(start << shift, max);
    }

    private static long saturatedNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException tooLong) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Calls {@code call} until it returns, fails for good, or the attempts are spent.
     *
     * @param <T> the type of the result
     * @param call the call to run
     * @return the value of the first attempt that returns
     * @throws RuntimeException the failure of the last attempt, the same instance, unchanged
     * @throws sh.ocx.sdk.OcxCancelledException when the token fires or the thread is interrupted during a wait
     */
    public <T extends @Nullable Object> T call(Supplier<T> call) {
        Objects.requireNonNull(call, "call");
        int total = Math.max(1, attempts);
        for (int attempt = 1; ; attempt++) {
            try {
                return call.get();
            } catch (OcxException failure) {
                if (attempt >= total || !shouldRetry(failure)) {
                    throw failure;
                }
                pause(delay(attempt));
            }
        }
    }

    /**
     * Runs {@link #call} for a call that returns nothing, such as {@code ocx.init(args)}.
     *
     * @param call the call to run
     */
    public void execute(Runnable call) {
        Objects.requireNonNull(call, "call");
        call(() -> {
            call.run();
            return null;
        });
    }

    private void pause(Duration wait) {
        throwIfCancelled();
        try {
            if (sleeper != null) {
                sleeper.sleep(wait);
            } else {
                if (Thread.interrupted()) {
                    throw new InterruptedException();
                }
                long end = System.nanoTime() + saturatedNanos(wait);
                long left = end - System.nanoTime();
                while (left > 0 && !isCancelled()) {
                    Thread.sleep(Math.min(TimeUnit.NANOSECONDS.toMillis(left) + 1, SLICE_MILLIS));
                    left = end - System.nanoTime();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw OcxCancelledException.of(e);
        }
        throwIfCancelled();
    }

    private boolean isCancelled() {
        return cancel != null && cancel.isCancelled();
    }

    private void throwIfCancelled() {
        if (isCancelled()) {
            throw OcxCancelledException.of(null);
        }
    }
}
