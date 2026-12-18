package sh.ocx.gradle;

import org.gradle.api.Action;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import sh.ocx.gradle.internal.ConfigTime;

/** The {@code ocx} extension: where {@code ocx.toml} is, which groups to use, and the factories of launchers. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public abstract class OcxExtension {
    /** Creates the extension; Gradle instantiates it. */
    public OcxExtension() {}

    /**
     * The project file. The convention is {@code ocx.toml} in the settings directory. It is passed as {@code --project},
     * and {@code ocx.lock} is always its sibling.
     *
     * @return the property
     */
    public abstract RegularFileProperty getProjectFile();

    /**
     * The groups of {@code ocx.toml}. The convention is empty, which means the default group.
     *
     * @return the property
     */
    public abstract ListProperty<String> getGroups();

    /**
     * Whether launchers leave {@code os.name} and {@code os.arch} out of their key. The convention is false.
     *
     * @return the property
     */
    public abstract Property<Boolean> getHostIndependent();

    /**
     * The session settings.
     *
     * @return the session
     */
    public abstract OcxSession getSession();

    /**
     * Configures the session settings.
     *
     * @param action the block
     */
    public void session(Action<? super OcxSession> action) {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    /**
     * Project mode: the named bindings of {@code ocx.toml}, composed together, in the extension's groups.
     *
     * @param bindings the bindings
     * @return the provider of the launcher
     */
    public Provider<OcxLauncher> launcherFor(String... bindings) {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    /**
     * Project mode with per-launcher groups.
     *
     * @param action the block
     * @return the provider of the launcher
     */
    public Provider<OcxLauncher> launcherFor(Action<? super OcxToolSpec> action) {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    /**
     * Ad-hoc mode: one identifier pinned by digest. The shape is checked in this call, before the provider exists.
     *
     * @param identifier the identifier with its {@code @sha256:} digest
     * @return the provider of the launcher
     */
    public Provider<OcxLauncher> launcherForPackage(String identifier) {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    /**
     * A configuration-time run, backed by one value source per part read.
     *
     * @param action the block
     * @return the capture
     */
    public OcxCapture capture(Action<? super OcxCaptureSpec> action) {
        return ConfigTime.capture(this, action);
    }

    /**
     * A configuration-time {@code ocx env --pinned} report, backed by a value source.
     *
     * @param launcher a launcher this extension created
     * @return the provider of the report
     */
    public Provider<OcxEnvironment> environment(Provider<OcxLauncher> launcher) {
        return ConfigTime.environment(this, launcher);
    }
}
