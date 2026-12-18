package fx;

/** A type whose field and method share the anchor {@code size}. */
public class Bad {
    /** The field. */
    public int size;

    /**
     * The method.
     *
     * @return the size
     */
    public int size() {
        return size;
    }
}
