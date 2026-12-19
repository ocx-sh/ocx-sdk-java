package sh.ocx.gradle;

import org.gradle.api.Action;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.internal.OcxServiceState;

/**
 * The shared {@code ocx} service of a build, and the operations object for custom tasks and workers. Reach it with
 * {@code @ServiceReference(OcxService.NAME)}. The plugin sets the parameters.
 */
public abstract class OcxService implements BuildService<OcxService.Parameters>, AutoCloseable {
    /** The name of the service. */
    public static final String NAME = "sh.ocx";

    private final Object stateLock = new Object();
    private @Nullable OcxServiceState state;

    /** Creates the service; Gradle instantiates it. */
    public OcxService() {}

    /**
     * Runs a tool through {@code ocx exec} or {@code ocx package exec}. Thread-safe. The working directory of the spec
     * starts as the directory of the project whose extension created the launcher, so the run does not depend on the
     * directory Gradle was started in. A failure names no task path, because this call has none; {@link OcxExec} names
     * its own.
     *
     * @param launcher the launcher that composes the tool
     * @param spec the settings of the run
     * @return the result of the run
     * @throws OcxToolException when the tool exits non-zero and the exit value is not ignored
     * @throws OcxCommandException when {@code ocx} fails
     */
    public OcxExecResult exec(OcxLauncher launcher, Action<? super OcxExecSpec> spec) {
        return internalState().exec(launcher, spec, null);
    }

    /**
     * Reads the {@code ocx env --pinned} or {@code ocx package env} report at execution time.
     *
     * @param launcher the launcher
     * @return the report
     */
    public OcxEnvironment environment(OcxLauncher launcher) {
        return internalState().environment(launcher);
    }

    /**
     * Internal: for the plugin's own lifecycle tasks; not API.
     *
     * @return the state of the service
     */
    public OcxServiceState internalState() {
        synchronized (stateLock) {
            OcxServiceState ready = state;
            if (ready == null) {
                ready = new OcxServiceState(getParameters());
                state = ready;
            }
            return ready;
        }
    }

    /** Cancels every running child. */
    @Override
    public void close() {
        OcxServiceState ready;
        synchronized (stateLock) {
            ready = state;
        }
        if (ready != null) {
            ready.cancelAll();
        }
    }

    /** Internal: set by the plugin; not for callers. */
    public interface Parameters extends BuildServiceParameters {
        /**
         * The Gradle property {@code sh.ocx.binary}.
         *
         * @return the property
         */
        Property<String> getBinary();

        /**
         * The Gradle property {@code sh.ocx.download}.
         *
         * @return the property
         */
        Property<Boolean> getDownload();

        /**
         * The Gradle properties {@code sh.ocx.download.version}, {@code .channel}, {@code .minVersion}, {@code
         * .distUrl}, {@code .mirrorUrl}, {@code .caBundle} and {@code .force}, by property name; a property that is not
         * set has no entry.
         *
         * @return the property
         */
        MapProperty<String, String> getDownloadSettings();

        /**
         * Whether Gradle runs with {@code --offline}.
         *
         * @return the property
         */
        Property<Boolean> getOffline();

        /**
         * The cache directory, {@code <gradleUserHome>/caches/sh.ocx}.
         *
         * @return the property
         */
        DirectoryProperty getCacheDir();
    }
}
