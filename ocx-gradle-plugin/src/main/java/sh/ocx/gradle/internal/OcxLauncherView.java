package sh.ocx.gradle.internal;

import java.io.File;
import java.io.Serializable;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/**
 * The ambient-free view of a launcher: mode, bindings, groups, identifier, project file and the session values, with no
 * ambient {@code OCX_*} variable. Value sources and the service build their {@code ocx} calls from it.
 */
public interface OcxLauncherView extends Serializable {
    /**
     * The mode, {@code "project"} or {@code "package"}.
     *
     * @return the mode
     */
    String getMode();

    /**
     * The bindings; empty in package mode.
     *
     * @return the bindings
     */
    List<String> getBindings();

    /**
     * The groups; empty means the default group.
     *
     * @return the groups
     */
    List<String> getGroups();

    /**
     * The digest-pinned identifier; package mode only.
     *
     * @return the identifier, or null
     */
    @Nullable String getIdentifier();

    /**
     * The absolute path of {@code ocx.toml}; project mode only.
     *
     * @return the file, or null
     */
    @Nullable File getProjectFile();

    /**
     * The binding name when there is exactly one, else null.
     *
     * @return the default executable
     */
    @Nullable String getDefaultExecutable();

    /**
     * A short text for messages.
     *
     * @return the display name
     */
    String getDisplayName();

    /**
     * The session values by variable name, in the order they were set; secrets and owned names never appear.
     *
     * @return the values
     */
    Map<String, String> getSessionValues();

    /**
     * The directory of the project whose extension created the launcher. It seeds the working directory of a service
     * run and is no part of the key.
     *
     * @return the directory, or null when the launcher knows none
     */
    default @Nullable File getProjectDir() {
        return null;
    }
}
