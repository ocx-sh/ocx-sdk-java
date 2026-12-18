package sh.ocx.gradle;

import org.gradle.api.Action;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import sh.ocx.gradle.internal.OcxServiceState;

/**
 * The shared {@code ocx} service of a build, and the operations object for custom tasks and workers. Reach it with
 * {@code @ServiceReference(OcxService.NAME)}. The plugin sets the parameters.
 */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public abstract class OcxService implements BuildService<OcxService.Parameters>, AutoCloseable {
    /** The name of the service. */
    public static final String NAME = "sh.ocx";

    /** Creates the service; Gradle instantiates it. */
    public OcxService() {}

    /**
     * Runs a tool through {@code ocx exec} or {@code ocx package exec}. Thread-safe.
     *
     * @param launcher the launcher that composes the tool
     * @param spec the settings of the run
     * @return the result of the run
     * @throws OcxToolException when the tool exits non-zero and the exit value is not ignored
     * @throws OcxCommandException when {@code ocx} fails
     */
    public OcxExecResult exec(OcxLauncher launcher, Action<? super OcxExecSpec> spec) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Reads the {@code ocx env --pinned} or {@code ocx package env} report at execution time.
     *
     * @param launcher the launcher
     * @return the report
     */
    public OcxEnvironment environment(OcxLauncher launcher) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Internal: for the plugin's own lifecycle tasks; not API.
     *
     * @return the state of the service
     */
    public OcxServiceState internalState() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /** Cancels every running child. */
    @Override
    public void close() {
        throw new UnsupportedOperationException("not implemented: P2");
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
