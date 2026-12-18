package sh.ocx.gradle;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.logging.LogLevel;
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
import sh.ocx.gradle.internal.EnvRules;
import sh.ocx.gradle.internal.LineLogStream;

/**
 * Runs a tool that {@code ocx} composes, the counterpart of Gradle's {@code Exec}. Caching is opt in: declare the inputs
 * and outputs of the tool, then call {@code outputs.cacheIf}.
 */
@DisableCachingByDefault(
        because = "declare the tool's inputs and outputs, then opt in with outputs.cacheIf")
public abstract class OcxExec extends DefaultTask {
    private final Property<OcxExecResult> result;

    /** Creates the task; Gradle instantiates it. */
    @SuppressWarnings("this-escape")
    public OcxExec() {
        Project project = getProject();
        result = project.getObjects().property(OcxExecResult.class);
        getExecutable().convention(getLauncher().map(OcxLauncher::getDefaultExecutable));
        getWorkingDir().convention(project.getLayout().getProjectDirectory());
        getIgnoreExitValue().convention(false);
    }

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
        return args(Arrays.asList(args));
    }

    /**
     * Appends arguments.
     *
     * @param args the arguments, each rendered with {@code String.valueOf}; a file renders as its path
     * @return this task
     */
    public OcxExec args(Iterable<?> args) {
        for (Object arg : args) {
            getArgs().add(arg instanceof File file ? file.getPath() : String.valueOf(arg));
        }
        return this;
    }

    /**
     * The argument providers, the relocatable way to pass files.
     *
     * @return the property
     */
    @Nested
    public abstract ListProperty<CommandLineArgumentProvider> getArgumentProviders();

    /**
     * The variables of the child, tracked as inputs. The values are part of the up-to-date and build cache key and
     * are stored in the configuration cache entry, so a credential belongs in {@link #getPassEnvironment()} and not
     * here.
     *
     * @return the property
     */
    @Input
    public abstract MapProperty<String, String> getEnvironment();

    /**
     * Sets one variable of the child. The value is tracked and stored in the configuration cache entry; pass a
     * credential with {@link #passEnvironment(String...)} instead.
     *
     * @param name the name; an empty name, a name with {@code =}, {@code :} or a NUL, a name that starts with
     *     {@code OCX_} and {@code PATH} are refused
     * @param value the value
     * @return this task
     */
    public OcxExec environment(String name, Object value) {
        EnvRules.checkEnvironmentName(name);
        getEnvironment().put(name, String.valueOf(value));
        return this;
    }

    /**
     * The names of the daemon variables the child inherits. The values are not tracked.
     *
     * @return the property
     */
    @Input
    public abstract SetProperty<String> getPassEnvironment();

    /**
     * Adds names of daemon variables the child inherits. The values are not tracked.
     *
     * @param names the names; an empty name, a name with {@code =}, {@code :} or a NUL and a name that starts with
     *     {@code OCX_} are refused
     * @return this task
     */
    public OcxExec passEnvironment(String... names) {
        for (String name : names) {
            EnvRules.checkPassName(name);
        }
        getPassEnvironment().addAll(names);
        return this;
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
        return result;
    }

    /**
     * The shared service. It is absent when the plugin is not applied; the action then fails naming {@code sh.ocx}.
     *
     * @return the property
     */
    @ServiceReference(OcxService.NAME)
    @Optional
    public abstract Property<OcxService> getOcxService();

    private static OutputStream open(Closer closer, RegularFileProperty file, OutputStream fallback)
            throws IOException {
        if (!file.isPresent()) {
            return closer.add(fallback);
        }
        File target = file.get().getAsFile();
        Files.createDirectories(target.getParentFile().toPath());
        return closer.add(new FileOutputStream(target));
    }

    /** Closes what the action opened, also on failure. */
    private static final class Closer implements AutoCloseable {
        private final List<Closeable> opened = new ArrayList<>();

        <T extends Closeable> T add(T stream) {
            opened.add(stream);
            return stream;
        }

        @Override
        public void close() throws IOException {
            IOException failure = null;
            for (Closeable stream : opened) {
                try {
                    stream.close();
                } catch (IOException e) {
                    if (failure == null) {
                        failure = e;
                    } else {
                        failure.addSuppressed(e);
                    }
                }
            }
            if (failure != null) {
                throw failure;
            }
        }
    }

    /** Runs the tool. */
    @TaskAction
    protected void exec() {
        // The property setters check the names; a put on the map or the set skips them.
        getEnvironment().get().keySet().forEach(EnvRules::checkEnvironmentName);
        getPassEnvironment().get().forEach(EnvRules::checkPassName);
        OcxService service = getOcxService().getOrNull();
        if (service == null) {
            throw new GradleException(
                    "OcxExec needs the sh.ocx plugin. Apply it with pluginManager.apply(\"sh.ocx\").");
        }
        List<String> arguments = new ArrayList<>(getArgs().get());
        for (CommandLineArgumentProvider provider : getArgumentProviders().get()) {
            provider.asArguments().forEach(arg -> arguments.add(String.valueOf(arg)));
        }
        try (Closer closer = new Closer()) {
            InputStream in =
                    getStandardInputFile().isPresent()
                            ? closer.add(
                                    new FileInputStream(getStandardInputFile().get().getAsFile()))
                            : null;
            OutputStream out =
                    open(
                            closer,
                            getStandardOutputFile(),
                            new LineLogStream(getLogger(), LogLevel.QUIET));
            OutputStream err =
                    open(
                            closer,
                            getErrorOutputFile(),
                            new LineLogStream(getLogger(), LogLevel.ERROR));
            result.set(
                    service.internalState()
                            .exec(
                                    getLauncher().get(),
                                    spec -> {
                                        spec.setExecutable(getExecutable().get());
                                        spec.args(arguments);
                                        getEnvironment().get().forEach(spec::environment);
                                        spec.passEnvironment(
                                                getPassEnvironment().get().toArray(String[]::new));
                                        spec.setWorkingDir(getWorkingDir().get().getAsFile());
                                        if (in != null) {
                                            spec.setStandardInput(in);
                                        }
                                        spec.setStandardOutput(out);
                                        spec.setErrorOutput(err);
                                        spec.setIgnoreExitValue(getIgnoreExitValue().get());
                                    },
                                    getPath()));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
