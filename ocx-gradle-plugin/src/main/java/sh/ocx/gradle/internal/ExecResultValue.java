package sh.ocx.gradle.internal;

import sh.ocx.gradle.OcxExecResult;

/**
 * The content-equal result of a tool run. Gradle compares a recomputed value-source result with the stored one by
 * {@code equals}, so the class overrides {@code equals} and {@code hashCode} by content (P2).
 */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class ExecResultValue implements OcxExecResult {
    private static final long serialVersionUID = 1L;

    private final int exitValue;

    /**
     * Creates the result.
     *
     * @param exitValue the exit value of the tool
     */
    public ExecResultValue(int exitValue) {
        this.exitValue = exitValue;
    }

    /**
     * Returns the exit value of the tool.
     *
     * @return the exit value
     */
    public int exitValue() {
        return exitValue;
    }

    @Override
    public int getExitValue() {
        return exitValue;
    }

    @Override
    public OcxExecResult assertNormalExitValue() {
        throw new UnsupportedOperationException("not implemented: P2");
    }
}
