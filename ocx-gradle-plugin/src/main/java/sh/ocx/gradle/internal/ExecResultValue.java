package sh.ocx.gradle.internal;

import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxExecResult;
import sh.ocx.gradle.OcxToolException;

/**
 * The content-equal result of a tool run. Gradle compares a recomputed value-source result with the stored one by
 * {@code equals}, so the class overrides {@code equals} and {@code hashCode} by content.
 */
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

    /**
     * Throws when the exit value is not zero. The result holds the exit value only, so the exception carries an empty
     * executable and an empty display name, and its message names neither.
     *
     * @return this result
     * @throws OcxToolException when the exit value is not zero
     */
    @Override
    public OcxExecResult assertNormalExitValue() {
        if (exitValue != 0) {
            throw new OcxToolException(
                    "The tool finished with non-zero exit value " + exitValue + ".",
                    exitValue,
                    "",
                    "");
        }
        return this;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof ExecResultValue result && result.exitValue == exitValue;
    }

    @Override
    public int hashCode() {
        return Integer.hashCode(exitValue);
    }

    @Override
    public String toString() {
        return "ExecResultValue[exitValue=" + exitValue + "]";
    }
}
