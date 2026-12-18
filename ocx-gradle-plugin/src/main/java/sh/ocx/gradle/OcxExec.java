package sh.ocx.gradle;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.CommandLineArgumentProvider;
import org.gradle.work.DisableCachingByDefault;

/**
 * Runs a tool that {@code ocx} composes, the counterpart of Gradle's {@code Exec}. Caching is opt in: declare the inputs
 * and outputs of the tool, then call {@code outputs.cacheIf}.
 */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
@DisableCachingByDefault(
        because = "declare the tool's inputs and outputs, then opt in with outputs.cacheIf")
public abstract class OcxExec extends DefaultTask {
    /** Creates the task; Gradle instantiates it. */
    public OcxExec() {}

    /**
     * The launcher that composes the tool.
     *
     * @return the property
     */
    @Nested
    public abstract Property<OcxLauncher> getLauncher();

    /**
     * The executable name, looked up in the composed {@code PATH}. The convention is the default executable of the launcher.
     *
     * @return the property
     */
    @Input
    public abstract Property<String> getExecutable();

    /**
     * The literal arguments. Files go through the argument providers.
     *
     * @return the property
     */
    @Input
    public abstract ListProperty<String> getArgs();

    /**
     * Appends arguments.
     *
     * @param args the arguments, each rendered with {@code String.valueOf}; a file renders as its path
     * @return this task
     */
    public OcxExec args(Object... args) {
        throw new UnsupportedOperationException("not implemented: P3");
    }

    /**
     * Appends arguments.
     *
     * @param args the arguments, each rendered with {@code String.valueOf}; a file renders as its path
     * @return this task
     */
    public OcxExec args(Iterable<?> args) {
        throw new UnsupportedOperationException("not implemented: P3");
    }

    /**
     * The argument providers, the relocatable way to pass files.
     *
     * @return the property
     */
    @Nested
    public abstract ListProperty<CommandLineArgumentProvider> getArgumentProviders();

    /**
     * The variables of the child, tracked as inputs.
     *
     * @return the property
     */
    @Input
    public abstract MapProperty<String, String> getEnvironment();

    /**
     * Sets one variable of the child.
     *
     * @param name the name; a name that starts with {@code OCX_} and {@code PATH} are refused
     * @param value the value
     * @return this task
     */
    public OcxExec environment(String name, Object value) {
        throw new UnsupportedOperationException("not implemented: P3");
    }

    /**
     * The names of the daemon variables the child inherits. The values are not tracked.
     *
     * @return the property
     */
    @Input
    public abstract SetProperty<String> getPassEnvironment();

    /**
     * Adds names of daemon variables the child inherits.
     *
     * @param names the names
     * @return this task
     */
    public OcxExec passEnvironment(String... names) {
        throw new UnsupportedOperationException("not implemented: P3");
    }

    /**
     * The working directory. The convention is the project directory.
     *
     * @return the property
     */
    @Internal
    public abstract DirectoryProperty getWorkingDir();

    /**
     * The file that feeds the standard input. Unset means an empty input.
     *
     * @return the property
     */
    @InputFile
    @Optional
    @PathSensitive(PathSensitivity.NONE)
    public abstract RegularFileProperty getStandardInputFile();

    /**
     * The file that receives the standard output.
     *
     * @return the property
     */
    @OutputFile
    @Optional
    public abstract RegularFileProperty getStandardOutputFile();

    /**
     * The file that receives the error output.
     *
     * @return the property
     */
    @OutputFile
    @Optional
    public abstract RegularFileProperty getErrorOutputFile();

    /**
     * Whether a non-zero exit value of the tool is tolerated. The convention is false.
     *
     * @return the property
     */
    @Input
    public abstract Property<Boolean> getIgnoreExitValue();

    /**
     * The result of the run, available after the task ran.
     *
     * @return the provider
     */
    @Internal
    public Provider<OcxExecResult> getExecutionResult() {
        throw new UnsupportedOperationException("not implemented: P3");
    }

    /**
     * The shared service. It is absent when the plugin is not applied; the action then fails naming {@code sh.ocx}.
     *
     * @return the property
     */
    @ServiceReference(OcxService.NAME)
    @Optional
    public abstract Property<OcxService> getOcxService();

    /** Runs the tool. */
    @TaskAction
    protected void exec() {
        throw new UnsupportedOperationException("not implemented: P3");
    }
}
