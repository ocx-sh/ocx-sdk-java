package sh.ocx.gradle;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The settings of one {@link OcxService#exec} call. The environment rules are those of {@link OcxExec}. */
public interface OcxExecSpec {
    /**
     * Returns the executable name, looked up in the composed {@code PATH}.
     *
     * @return the name
     */
    String getExecutable();

    /**
     * Sets the executable name.
     *
     * @param executable the name
     */
    void setExecutable(String executable);

    /**
     * Returns the arguments.
     *
     * @return the arguments
     */
    List<String> getArgs();

    /**
     * Appends arguments.
     *
     * @param args the arguments, each rendered with {@code String.valueOf}
     * @return this spec
     */
    OcxExecSpec args(Object... args);

    /**
     * Appends arguments.
     *
     * @param args the arguments, each rendered with {@code String.valueOf}
     * @return this spec
     */
    OcxExecSpec args(Iterable<?> args);

    /**
     * Returns the variables of the child.
     *
     * @return the variables
     */
    Map<String, String> getEnvironment();

    /**
     * Sets one variable of the child.
     *
     * @param name the name; a name that starts with {@code OCX_} and {@code PATH} are refused
     * @param value the value
     * @return this spec
     */
    OcxExecSpec environment(String name, Object value);

    /**
     * Returns the names of the daemon variables the child inherits.
     *
     * @return the names
     */
    Set<String> getPassEnvironment();

    /**
     * Adds names of daemon variables the child inherits.
     *
     * @param names the names
     * @return this spec
     */
    OcxExecSpec passEnvironment(String... names);

    /**
     * Returns the working directory. {@link OcxService#exec} sets it to the directory of the project whose extension
     * created the launcher, never to the directory Gradle was started in. A relative argument resolves against it.
     *
     * @return the directory
     * @throws IllegalStateException when no working directory is set
     */
    File getWorkingDir();

    /**
     * Sets the working directory.
     *
     * @param dir the directory
     */
    void setWorkingDir(File dir);

    /**
     * Returns the standard input; the default is empty.
     *
     * @return the stream
     */
    InputStream getStandardInput();

    /**
     * Sets the standard input.
     *
     * @param in the stream
     */
    void setStandardInput(InputStream in);

    /**
     * Returns the standard output; the default is the task logger.
     *
     * @return the stream
     */
    OutputStream getStandardOutput();

    /**
     * Sets the standard output.
     *
     * @param out the stream
     */
    void setStandardOutput(OutputStream out);

    /**
     * Returns the error output; the default is the task logger.
     *
     * @return the stream
     */
    OutputStream getErrorOutput();

    /**
     * Sets the error output.
     *
     * @param err the stream
     */
    void setErrorOutput(OutputStream err);

    /**
     * Returns whether a non-zero exit value of the tool is tolerated.
     *
     * @return the flag
     */
    boolean isIgnoreExitValue();

    /**
     * Sets whether a non-zero exit value of the tool is tolerated.
     *
     * @param ignore the flag
     */
    void setIgnoreExitValue(boolean ignore);
}
