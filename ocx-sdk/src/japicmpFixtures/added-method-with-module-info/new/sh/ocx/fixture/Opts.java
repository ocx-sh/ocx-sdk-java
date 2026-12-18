package sh.ocx.fixture;

/** A value type whose options are copied by withers. */
public final class Opts {
    private final int a;

    private Opts(int a) {
        this.a = a;
    }

    /**
     * Returns the default options.
     *
     * @return the defaults
     */
    public static Opts defaults() {
        return new Opts(0);
    }

    /**
     * Returns a copy with another value.
     *
     * @param a the value
     * @return the copy
     */
    public Opts withA(int a) {
        return new Opts(a);
    }

    /**
     * Returns the value.
     *
     * @return the value
     */
    public int getA() {
        return a;
    }

    /**
     * Returns a copy with a flag.
     *
     * @param flag the flag
     * @return the copy
     */
    public Opts copyWithFlag(boolean flag) {
        return new Opts(flag ? 1 : a);
    }
}
