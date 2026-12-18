package sh.ocx.gradle;

import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/**
 * The block of {@link OcxExtension#launcherFor(org.gradle.api.Action)}: bindings, groups, the project file and the host
 * key of one launcher.
 */
public interface OcxToolSpec {
    /**
     * The bindings of {@code ocx.toml} to compose; at least one is required.
     *
     * @return the bindings
     */
    ListProperty<String> getBindings();

    /**
     * The groups of {@code ocx.toml}; the convention is the extension's groups.
     *
     * @return the groups
     */
    ListProperty<String> getGroups();

    /**
     * The project file this launcher reads; the convention is the project file of the extension.
     *
     * <p>Set it to run tools of another {@code ocx.toml}. Its sibling {@code ocx.lock} must exist: the plugin never
     * writes it, so run {@code ocx lock} for that file. The plugin passes the file to {@code ocx} as {@code --project}.
     * The launcher key holds the content of both files and never their path. A value set here changes only this
     * launcher; {@code ocxLock}, {@code ocxPull} and {@code ocxVerify} keep handling the project file of the root
     * extension. The value is read when the launcher is read, so a later assignment to the extension's file reaches a
     * launcher that did not set its own.
     *
     * @return the property
     */
    RegularFileProperty getProjectFile();

    /**
     * Whether the launcher leaves the host out of its key; the convention is the extension's value.
     *
     * @return the flag
     */
    Property<Boolean> getHostIndependent();
}
