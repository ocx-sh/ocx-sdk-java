package sh.ocx.gradle;

import org.gradle.api.GradleException;

/** The tool ran and exited non-zero. */
public class OcxToolException extends GradleException {
    private static final long serialVersionUID = 1L;

    private final int exitValue;
    private final String executable;
    private final String toolDisplayName;

    /**
     * Creates the exception.
     *
     * @param message the message
     * @param exitValue the exit value of the tool
     * @param executable the executable name
     * @param toolDisplayName the display name of the launcher
     */
    public OcxToolException(
            String message, int exitValue, String executable, String toolDisplayName) {
        super(message);
        this.exitValue = exitValue;
        this.executable = executable;
        this.toolDisplayName = toolDisplayName;
    }

    /**
     * Returns the exit value of the tool.
     *
     * @return the exit value
     */
    public int getExitValue() {
        return exitValue;
    }

    /**
     * Returns the executable name.
     *
     * @return the name
     */
    public String getExecutable() {
        return executable;
    }

    /**
     * Returns the display name of the launcher.
     *
     * @return the display name
     */
    public String getToolDisplayName() {
        return toolDisplayName;
    }
}
