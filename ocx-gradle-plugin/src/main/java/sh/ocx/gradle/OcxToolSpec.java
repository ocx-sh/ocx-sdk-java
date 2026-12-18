package sh.ocx.gradle;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;

/** The block of {@link OcxExtension#launcherFor(org.gradle.api.Action)}: bindings, groups and the host key of one launcher. */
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
     * Whether the launcher leaves the host out of its key; the convention is the extension's value.
     *
     * @return the flag
     */
    Property<Boolean> getHostIndependent();
}
