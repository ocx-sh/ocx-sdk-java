package sh.ocx.gradle;

import java.io.Serializable;

/** The result of a tool run. */
public interface OcxExecResult extends Serializable {
    /**
     * Returns the exit value of the tool.
     *
     * @return the exit value
     */
    int getExitValue();

    /**
     * Throws when the exit value is not zero.
     *
     * @return this result
     * @throws OcxToolException when the exit value is not zero
     */
    OcxExecResult assertNormalExitValue();
}
