package sh.ocx.gradle.internal;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.sdk.ColorChoice;
import sh.ocx.sdk.EnvArgs;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.LazyModeChoice;
import sh.ocx.sdk.LogLevelChoice;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.PackageEnvArgs;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.Roots;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.retry.RetryPolicy;
import sh.ocx.sdk.types.ErrorCategory;
import sh.ocx.sdk.types.ExitCode;

/**
 * Reads the {@code env --pinned} or {@code package env} report at configuration time. It adopts a binary and never
 * downloads or hashes one, and it reads no build service. Gradle compares the returned report with the stored one, so
 * an unchanged report keeps the configuration cache entry.
 */
public abstract class EnvironmentValueSource
        implements ValueSource<EnvironmentValue, EnvironmentValueSource.Parameters> {
    private static final String TASK = "ocx.environment";
    private static final Logger LOGGER = Logging.getLogger(EnvironmentValueSource.class);
    private static final String NO_OCX_FOUND =
            "No ocx found. Install ocx 0.7, set sh.ocx.binary, or set sh.ocx.download=true.";
    private static final String OFFLINE_NO_OCX =
            "Gradle is offline and no ocx is installed. Run ./gradlew ocxProvision online once.";
    private static final String RUN_PROVISION =
            "No ocx found. Run ./gradlew ocxProvision to download it, or install ocx and set sh.ocx.binary.";

    /** Creates the value source; Gradle instantiates it. */
    public EnvironmentValueSource() {}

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
         * The value of {@code sh.ocx.download}; it only shapes the message of a missing binary, because this value
         * source never downloads.
         *
         * @return the property
         */
        Property<Boolean> getDownload();

        /**
         * The {@code sh.ocx.download.*} properties by name; only the version values reach discovery, because this value
         * source runs no command that touches the network.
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
    }

    @Override
    public @Nullable EnvironmentValue obtain() {
        Parameters parameters = getParameters();
        boolean offline = parameters.getOffline().getOrElse(false);
        OcxLauncherView view = parameters.getLauncher().get();
        String display = view.getDisplayName();
        Found found = adopt(parameters, offline, display);
        String source = BinarySource.describe(found.getSource());
        GlobalOptions globals =
                new GlobalOptions().withLogLevel(LogLevelChoice.WARN).withColor(ColorChoice.NEVER);
        if (offline) {
            globals = globals.withOffline(true);
        }
        Raw done;
        try {
            Ocx client = BinarySource.clientFor(found);
            Ocx child =
                    ExecRunner.childClient(client, view, Map.of())
                            .withStderrHandler((command, stderr) -> {
                                String text = new String(stderr, StandardCharsets.UTF_8).strip();
                                if (!text.isEmpty()) {
                                    LOGGER.warn(text);
                                }
                            });
            if ("package".equals(view.getMode())) {
                String identifier = view.getIdentifier();
                if (identifier == null) {
                    throw new IllegalStateException("a package launcher has no identifier");
                }
                PackageEnvArgs args =
                        new PackageEnvArgs(List.of(identifier)).withLazyMode(LazyModeChoice.NEVER);
                Ocx configured = child.withGlobals(globals);
                done = RetryPolicy.defaults().call(() -> configured.packageEnv(args));
            } else {
                java.io.File projectFile = view.getProjectFile();
                if (projectFile == null) {
                    throw new IllegalStateException("a project launcher has no project file");
                }
                EnvArgs args =
                        new EnvArgs()
                                .withGroups(view.getGroups())
                                .withLazyMode(LazyModeChoice.NEVER)
                                .withPinned(true);
                Ocx configured = child.withGlobals(globals.withProject(projectFile.toPath()));
                done = RetryPolicy.defaults().call(() -> configured.env(args));
            }
        } catch (RuntimeException failure) {
            throw ExecRunner.classify(failure, display, TASK, offline, source);
        }
        if (!done.getExitCode().isSuccess()) {
            throw failed(done, display, offline);
        }
        return EnvironmentValue.fromReport(done.decode(Roots.ENV_VARS));
    }

    private static Found adopt(Parameters parameters, boolean offline, String display) {
        String cacheDir = parameters.getCacheDir().getOrNull();
        DownloadSettings settings =
                OcxServiceState.downloadSettings(
                        parameters.getDownloadSettings().getOrElse(Map.of()), TASK);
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

    private static OcxCommandException failed(Raw done, String display, boolean offline) {
        int exit = (int) done.getExitCode().getValue();
        ErrorCategory known = ExitCode.of(exit).getCategory();
        String category = known == null ? "unknown" : known.getValue();
        return new OcxCommandException(
                HintTable.message(
                        display,
                        TASK,
                        null,
                        exit,
                        category,
                        HintTable.hint(null, exit, category, offline),
                        new String(done.getStderr(), StandardCharsets.UTF_8).strip()),
                null,
                done.getCommand(),
                exit,
                null,
                category,
                false);
    }
}
