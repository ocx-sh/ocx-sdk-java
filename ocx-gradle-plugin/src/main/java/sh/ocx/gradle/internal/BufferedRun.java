package sh.ocx.gradle.internal;

/** The outcome of a buffered tool run: both streams as bytes, and the exit value. */
public final class BufferedRun {
    private final byte[] stdout;
    private final byte[] stderr;
    private final int exitValue;

    /**
     * Creates the outcome. The arrays are copied.
     *
     * @param stdout the standard output
     * @param stderr the standard error
     * @param exitValue the exit value of the tool
     */
    public BufferedRun(byte[] stdout, byte[] stderr, int exitValue) {
        this.stdout = stdout.clone();
        this.stderr = stderr.clone();
        this.exitValue = exitValue;
    }

    /**
     * The standard output.
     *
     * @return a copy of the bytes
     */
    public byte[] stdout() {
        return stdout.clone();
    }

    /**
     * The standard error.
     *
     * @return a copy of the bytes
     */
    public byte[] stderr() {
        return stderr.clone();
    }

    /**
     * The exit value of the tool.
     *
     * @return the exit value
     */
    public int exitValue() {
        return exitValue;
    }
}
