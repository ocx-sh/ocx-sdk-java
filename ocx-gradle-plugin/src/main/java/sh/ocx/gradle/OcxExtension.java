package sh.ocx.gradle;

import java.util.List;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.file.ProjectLayout;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import sh.ocx.gradle.internal.ConfigTime;
import sh.ocx.gradle.internal.DefaultSession;
import sh.ocx.gradle.internal.LauncherFactory;

/** The {@code ocx} extension: where {@code ocx.toml} is, which groups to use, and the factories of launchers. */
public abstract class OcxExtension {
    private final ObjectFactory objects;
    private final DefaultSession session;
    private final LauncherFactory factory;

    /**
     * Creates the extension; Gradle instantiates it and sets the conventions.
     *
     * @param layout the project layout
     * @param providers the provider factory
     * @param objects the object factory
     */
    // Gradle injects the constructor of the generated subclass from this one, and its getters are
    // managed.
    @SuppressWarnings({"InjectOnConstructorOfAbstractClass", "this-escape"})
    @Inject
    public OcxExtension(ProjectLayout layout, ProviderFactory providers, ObjectFactory objects) {
        this.objects = objects;
        this.session = new DefaultSession(providers);
        this.factory =
                LauncherFactory.register(
                        this, providers, objects, layout.getProjectDirectory().getAsFile());
        getProjectFile().convention(layout.getSettingsDirectory().file("ocx.toml"));
        getGroups().convention(List.of());
        getHostIndependent().convention(false);
    }

    /**
     * The project file. The convention is {@code ocx.toml} in the settings directory. It is passed as {@code --project},
     * and {@code ocx.lock} is always its sibling. Every launcher of this project reads it unless its own
     * {@link OcxToolSpec#getProjectFile() projectFile} is set. The lifecycle tasks of the root project handle only the
     * file of the root extension.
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
     * The session settings. The object is created with the extension, because Gradle cannot make a managed property
     * of {@link OcxSession}.
     *
     * @return the session
     */
    public OcxSession getSession() {
        return session;
    }

    /**
     * Configures the session settings.
     *
     * @param action the block
     */
    public void session(Action<? super OcxSession> action) {
        action.execute(session);
    }

    /**
     * Project mode: the named bindings of {@code ocx.toml}, composed together, in the extension's groups.
     *
     * @param bindings the bindings
     * @return the provider of the launcher
     */
    public Provider<OcxLauncher> launcherFor(String... bindings) {
        return project(List.of(bindings), getProjectFile(), getGroups(), getHostIndependent());
    }

    /**
     * Project mode with per-launcher groups and project file.
     *
     * @param action the block
     * @return the provider of the launcher
     */
    public Provider<OcxLauncher> launcherFor(Action<? super OcxToolSpec> action) {
        OcxToolSpec spec = objects.newInstance(OcxToolSpec.class);
        spec.getProjectFile().convention(getProjectFile());
        spec.getGroups().convention(getGroups());
        spec.getHostIndependent().convention(getHostIndependent());
        action.execute(spec);
        return project(
                spec.getBindings().getOrElse(List.of()),
                spec.getProjectFile(),
                spec.getGroups(),
                spec.getHostIndependent());
    }

    /**
     * Ad-hoc mode: one identifier pinned by digest. The shape is checked in this call, before the provider exists.
     *
     * @param identifier the identifier with its {@code @sha256:} digest
     * @return the provider of the launcher
     */
    public Provider<OcxLauncher> launcherForPackage(String identifier) {
        return factory.pinned(identifier, getHostIndependent(), session.values());
    }

    private Provider<OcxLauncher> project(
            List<String> bindings,
            RegularFileProperty projectFile,
            Provider<List<String>> groups,
            Provider<Boolean> hostIndependent) {
        if (bindings.isEmpty()) {
            throw new InvalidUserDataException(
                    "ocx.launcherFor needs at least one binding: name the bindings of ocx.toml in 'bindings'.");
        }
        return factory.project(
                projectFile.getAsFile(),
                groups,
                List.copyOf(bindings),
                hostIndependent,
                session.values());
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
