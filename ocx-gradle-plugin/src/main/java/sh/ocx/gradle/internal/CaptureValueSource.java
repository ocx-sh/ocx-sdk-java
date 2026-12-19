package sh.ocx.gradle.internal;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxToolException;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.OcxProvisionException;

/**
 * Runs a tool at configuration time and returns one part of its output; the part is a parameter. It adopts a binary and
 * never downloads or hashes one, and it reads no build service. Gradle compares the returned value with the stored one,
 * so a part that is not read never invalidates the configuration cache.
 */
public abstract class CaptureValueSource
        implements ValueSource<Serializable, CaptureValueSource.Parameters> {
    private static final String TASK = "ocx.capture";
    private static final String NO_OCX_FOUND =
            "No ocx found. Install ocx 0.7, set sh.ocx.binary, or set sh.ocx.download=true.";
    private static final String OFFLINE_NO_OCX =
            "Gradle is offline and no ocx is installed. Run ./gradlew ocxProvision online once.";
    private static final String RUN_PROVISION =
            "No ocx found. Run ./gradlew ocxProvision to download it, or install ocx and set sh.ocx.binary.";

    /** Creates the value source; Gradle instantiates it. */
    public CaptureValueSource() {}

    /** The part of the run this value source returns. */
    public enum Part {
        /** The standard output, as {@link CapturedBytes}. */
        STDOUT,
        /** The standard error, as {@link CapturedBytes}. */
        STDERR,
        /** The exit value, as {@link ExecResultValue}. */
        RESULT
    }

    /** The parameters of the value source. */
    public interface Parameters extends ValueSourceParameters {
        /**
         * The value of {@code sh.ocx.binary}.
         *
         * @return the property
         */
        Property<String> getBinary();

        /**
         * The cache directory of {@code ocxProvision}.
         *
         * @return the property
         */
        Property<String> getCacheDir();

        /**
         * Whether Gradle runs with {@code --offline}.
         *
         * @return the property
         */
        Property<Boolean> getOffline();

        /**
         * The value of {@code sh.ocx.download}; it only shapes the message of a missing binary, because a capture
         * never downloads.
         *
         * @return the property
         */
        Property<Boolean> getDownload();

        /**
         * The {@code sh.ocx.download.*} properties by name.
         *
         * @return the property
         */
        MapProperty<String, String> getDownloadSettings();

        /**
         * The ambient-free view of the launcher.
         *
         * @return the property
         */
        Property<OcxLauncherView> getLauncher();

        /**
         * The executable name.
         *
         * @return the property
         */
        Property<String> getExecutable();

        /**
         * The arguments.
         *
         * @return the property
         */
        ListProperty<String> getArgs();

        /**
         * The variables of the child.
         *
         * @return the property
         */
        MapProperty<String, String> getEnvironment();

        /**
         * The names of the daemon variables the child inherits.
         *
         * @return the property
         */
        SetProperty<String> getPassEnvironment();

        /**
         * Whether a non-zero exit value is tolerated.
         *
         * @return the property
         */
        Property<Boolean> getIgnoreExitValue();

        /**
         * The part this value source returns.
         *
         * @return the property
         */
        Property<Part> getPart();
    }

    @Override
    public @Nullable Serializable obtain() {
        Parameters parameters = getParameters();
        boolean offline = parameters.getOffline().getOrElse(false);
        OcxLauncherView launcher = parameters.getLauncher().get();
        DownloadSettings settings = settings(parameters);
        Found found = adopt(parameters, settings, offline, launcher.getDisplayName());
        String source = BinarySource.describe(found.getSource());
        Ocx client;
        try {
            client = BinarySource.clientFor(found, settings, name -> System.getenv(name));
        } catch (RuntimeException failure) {
            throw ExecRunner.classify(failure, launcher.getDisplayName(), TASK, offline, source);
        }
        ExecInputs inputs =
                new ExecInputs(
                        parameters.getExecutable().get(),
                        parameters.getArgs().getOrElse(List.of()),
                        parameters.getEnvironment().getOrElse(Map.of()),
                        parameters.getPassEnvironment().getOrElse(Set.of()));
        // The daemon PATH is read here, inside the value source, so no provider of the build
        // records it.
        BufferedRun run =
                ExecRunner.buffered(
                        client,
                        launcher,
                        inputs,
                        new ExecRunner.Context(offline, TASK, System.getenv("PATH"), source));
        if (run.exitValue() != 0 && !parameters.getIgnoreExitValue().getOrElse(false)) {
            throw failed(launcher, inputs, run);
        }
        return switch (parameters.getPart().get()) {
            case STDOUT -> new CapturedBytes(run.stdout());
            case STDERR -> new CapturedBytes(run.stderr());
            case RESULT -> new ExecResultValue(run.exitValue());
        };
    }

    private static DownloadSettings settings(Parameters parameters) {
        return OcxServiceState.downloadSettings(
                parameters.getDownloadSettings().getOrElse(Map.of()), TASK);
    }

    private static Found adopt(
            Parameters parameters, DownloadSettings settings, boolean offline, String display) {
        String cacheDir = parameters.getCacheDir().getOrNull();
        try {
            return BinarySource.adopt(
                    parameters.getBinary().getOrNull(),
                    null,
                    cacheDir == null ? null : Path.of(cacheDir),
                    null,
                    settings);
        } catch (OcxProvisionException failure) {
            if (failure.getKind() != OcxProvisionException.Kind.NOT_FOUND) {
                throw ExecRunner.classify(failure, display, TASK, offline, null);
            }
            String hint =
                    !parameters.getDownload().getOrElse(false)
                            ? NO_OCX_FOUND
                            : offline ? OFFLINE_NO_OCX : RUN_PROVISION;
            throw new OcxCommandException(
                    "Could not run ocx tool '"
                            + display
                            + "' for task '"
                            + TASK
                            + "': no ocx binary was found.\n"
                            + hint,
                    failure,
                    null,
                    -1,
                    null,
                    null,
                    false);
        }
    }

    private static OcxToolException failed(
            OcxLauncherView launcher, ExecInputs inputs, BufferedRun run) {
        String stderr = new String(run.stderr(), StandardCharsets.UTF_8).strip();
        return new OcxToolException(
                "Tool '"
                        + launcher.getDisplayName()
                        + "' (via ocx "
                        + ("package".equals(launcher.getMode()) ? "package exec" : "exec")
                        + ") finished with non-zero exit value "
                        + run.exitValue()
                        + "."
                        + (stderr.isEmpty() ? "" : "\n" + stderr),
                run.exitValue(),
                inputs.getExecutable(),
                launcher.getDisplayName());
    }
}
