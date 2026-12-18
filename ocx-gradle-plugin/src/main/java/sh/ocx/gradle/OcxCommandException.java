package sh.ocx.gradle;

import org.gradle.api.GradleException;
import org.jspecify.annotations.Nullable;

/** {@code ocx} itself failed, or no usable {@code ocx} was found. The library exception is the cause. */
public class OcxCommandException extends GradleException {
    private static final long serialVersionUID = 1L;

    private final @Nullable String command;
    private final int exitCode;
    private final @Nullable String detail;
    private final @Nullable String category;
    private final boolean retryable;

    /**
     * Creates the exception.
     *
     * @param message the message
     * @param cause the library exception, or null
     * @param command the {@code ocx} command, or null for a setup failure
     * @param exitCode the exit code of {@code ocx}, or -1 for a setup failure
     * @param detail the detail slug, or null
     * @param category the exit category, or null
     * @param retryable whether the wire marks the error retryable
     */
    public OcxCommandException(
            String message,
            @Nullable Throwable cause,
            @Nullable String command,
            int exitCode,
            @Nullable String detail,
            @Nullable String category,
            boolean retryable) {
        super(message, cause);
        this.command = command;
        this.exitCode = exitCode;
        this.detail = detail;
        this.category = category;
        this.retryable = retryable;
    }

    /**
     * Returns the {@code ocx} command, such as {@code exec} or {@code lock}.
     *
     * @return the command, or null for a setup failure
     */
    public @Nullable String getCommand() {
        return command;
    }

    /**
     * Returns the exit code of {@code ocx}.
     *
     * @return the exit code, or -1 for a setup failure
     */
    public int getExitCode() {
        return exitCode;
    }

    /**
     * Returns the detail slug.
     *
     * @return the slug, or null
     */
    public @Nullable String getDetail() {
        return detail;
    }

    /**
     * Returns the exit category.
     *
     * @return the category, or null
     */
    public @Nullable String getCategory() {
        return category;
    }

    /**
     * Returns whether the wire marks the error retryable.
     *
     * @return the flag
     */
    public boolean isRetryable() {
        return retryable;
    }
}
