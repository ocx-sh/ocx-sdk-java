package sh.ocx.fixture;

/** A functional interface that callers implement. */
public interface Waiter {
    /**
     * Waits.
     *
     * @param millis how long
     * @throws InterruptedException when interrupted
     */
    void sleep(long millis) throws InterruptedException;

    /** Cancels a wait; a second abstract method that breaks every implementor. */
    void cancel();
}
