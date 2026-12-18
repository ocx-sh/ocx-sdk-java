package sh.ocx.sdk.retry;

import java.time.Duration;

/** The wait between two attempts. The one hand interface a caller implements; it has one method forever. */
@FunctionalInterface
public interface Sleeper {
    /**
     * Waits for the given time.
     *
     * @param delay how long to wait
     * @throws InterruptedException when the thread is interrupted during the wait
     */
    void sleep(Duration delay) throws InterruptedException;
}
