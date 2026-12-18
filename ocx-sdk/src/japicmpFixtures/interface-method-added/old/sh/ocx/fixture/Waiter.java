package sh.ocx.fixture;

/** A functional interface that callers implement. */
@FunctionalInterface
public interface Waiter {
    /**
     * Waits.
     *
     * @param millis how long
     * @throws InterruptedException when interrupted
     */
    void sleep(long millis) throws InterruptedException;
}
