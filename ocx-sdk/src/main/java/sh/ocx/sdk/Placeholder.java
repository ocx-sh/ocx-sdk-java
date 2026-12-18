package sh.ocx.sdk;

/**
 * Keeps the module compiling until the generated layer and the hand-written API land.
 * The T3 and T4 tracks delete this class.
 */
public final class Placeholder {
    private Placeholder() {}

    /**
     * Returns the SDK name.
     *
     * @return the constant {@code "ocx-sdk"}
     */
    public static String name() {
        return "ocx-sdk";
    }
}
