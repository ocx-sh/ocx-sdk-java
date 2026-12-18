package fx;

/** How a box is filled. */
public enum Mode {
    /** Fills at once. */
    EAGER,
    /** Fills on first use. */
    LAZY;

    /**
     * Tells whether the mode defers work.
     *
     * @return {@code true} for {@link #LAZY}
     */
    public boolean deferred() {
        return this == LAZY;
    }
}
