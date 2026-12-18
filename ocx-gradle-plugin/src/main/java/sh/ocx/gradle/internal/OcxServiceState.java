package sh.ocx.gradle.internal;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.gradle.api.Action;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.gradle.OcxExecResult;
import sh.ocx.gradle.OcxExecSpec;
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;
import sh.ocx.sdk.Ocx;

/**
 * The state of the shared service: the lazy client, the handshake and the live cancel token, built once per build on
 * first use.
 */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class OcxServiceState {
    /**
     * Creates the state from the service parameters. It starts nothing.
     *
     * @param parameters the parameters the plugin set
     */
    public OcxServiceState(OcxService.Parameters parameters) {}

    /**
     * Returns the client for a launcher: the session values applied, the owned names removed, the cancel token set.
     *
     * @param launcher the ambient-free view of the launcher
     * @return the client
     */
    public Ocx client(OcxLauncherView launcher) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Runs a tool and streams its output.
     *
     * @param launcher the launcher
     * @param spec the settings of the run
     * @param taskPath the path of the calling task, or null
     * @return the result
     */
    public OcxExecResult exec(
            OcxLauncher launcher, Action<? super OcxExecSpec> spec, @Nullable String taskPath) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Reads the environment report of a launcher.
     *
     * @param launcher the launcher
     * @return the report
     */
    public OcxEnvironment environment(OcxLauncher launcher) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Runs {@code ocx lock --check}.
     *
     * @param projectFile the {@code ocx.toml}
     */
    public void lockCheck(File projectFile) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Runs {@code ocx lock}.
     *
     * @param projectFile the {@code ocx.toml}
     */
    public void lock(File projectFile) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Runs {@code ocx pull}.
     *
     * @param projectFile the {@code ocx.toml}
     * @param groups the groups to pull; empty means the default group
     */
    public void pull(File projectFile, List<String> groups) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Downloads {@code ocx} into the cache directory; only when {@code sh.ocx.download} is true.
     *
     * @return the path of the installed binary
     */
    public Path provision() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /** Cancels every running child. */
    public void cancelAll() {
        throw new UnsupportedOperationException("not implemented: P2");
    }
}
