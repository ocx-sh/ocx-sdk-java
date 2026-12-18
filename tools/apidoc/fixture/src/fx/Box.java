package fx;

import fxsupport.Nullable;

/** A box that holds numbers. */
public final class Box {
    /** The largest count a box holds. */
    public static final int LIMIT = 8;

    /** Creates an empty box. */
    public Box() {}

    /**
     * Adds a number.
     *
     * @param value the number
     * @return this box
     * @throws BoxException when the box is full
     */
    public Box add(int value) throws BoxException {
        return this;
    }

    /**
     * Adds a wide number.
     *
     * @param value the number
     * @return this box
     */
    public Box add(long value) {
        return this;
    }

    /**
     * Finds the mode of a name.
     *
     * @param name the name, or {@code null}
     * @return the mode, or {@code null} for an unknown name
     */
    public @Nullable Mode find(@Nullable String name) {
        return null;
    }

    /**
     * Shows the fill mode.
     *
     * @deprecated use {@link #find(String)}
     * @since 2.0
     */
    @Deprecated
    public Mode mode() {
        return Mode.EAGER;
    }
}
