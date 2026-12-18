package fx;

import java.util.List;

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
     * @see Hostile#pick(List, Comparable...)
     */
    public boolean deferred() {
        return this == LAZY;
    }
}
