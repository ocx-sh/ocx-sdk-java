package fx;

/** A box refused a number. */
public class BoxException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception.
     *
     * @param message what went wrong
     */
    public BoxException(String message) {
        super(message);
    }
}
