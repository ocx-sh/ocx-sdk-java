package sh.ocx.gradle;

import java.io.File;
import java.util.List;
import java.util.Map;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.work.NormalizeLineEndings;
import org.jspecify.annotations.Nullable;

/**
 * A tool as a task input, the counterpart of a Java launcher. Obtain one from {@link OcxExtension}; do not implement it.
 * The implementation is an immutable, serializable final class of the plugin.
 */
public interface OcxLauncher {
    /**
     * The mode: {@code "project"} or {@code "package"}.
     *
     * @return the mode
     */
    @Input
    String getMode();

    /**
     * The bindings of {@code ocx.toml}; empty in package mode.
     *
     * @return the bindings
     */
    @Input
    List<String> getBindings();

    /**
     * The groups of {@code ocx.toml}; empty means the default group.
     *
     * @return the groups
     */
    @Input
    List<String> getGroups();

    /**
     * The digest-pinned identifier; package mode only.
     *
     * @return the identifier, or null in project mode
     */
    @Input
    @Optional
    @Nullable String getIdentifier();

    /**
     * {@code ocx.toml} and its sibling {@code ocx.lock}; empty in package mode.
     *
     * @return the files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    @NormalizeLineEndings
    List<File> getDeclarationFiles();

    /**
     * The file {@code OCX_PATCH_SNAPSHOT} names, or empty. The session value wins over the process environment. Gradle
     * reads this getter while it builds the task graph, so the plugin reads the one variable by name and no other. Gradle
     * then records that variable as a configuration input, and a change of it configures the build again.
     *
     * @return the files
     */
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    List<File> getPatchSnapshot();

    /**
     * The host as {@code <os.name>/<os.arch>}, or empty when the launcher is host-independent.
     *
     * @return the host key
     */
    @Input
    String getHost();

    /**
     * The result-class {@code OCX_*} values, with the session values laid over the process environment. Gradle reads
     * this getter when it fingerprints a task. A build script that reads it while the build is configured makes Gradle
     * record every environment variable as a configuration input. An ambient name that the generated public
     * environment manifest does not list, which may be a credential a newer {@code ocx} knows, holds {@code sha256:}
     * and the lower-case hex SHA-256 of its value instead of the value, so a change of it still changes the key and
     * the value never reaches the execution history. Listed names and session values keep their plain value.
     *
     * @return the settings
     */
    @Input
    Map<String, String> getSettings();

    /**
     * The binding name when the launcher has exactly one, else null.
     *
     * @return the default executable
     */
    @Internal
    @Nullable String getDefaultExecutable();

    /**
     * The session values of transport class; they change where bytes come from, never which bytes. It reads no
     * environment, because the child process inherits the ambient transport values when it starts. Secrets are never in
     * it.
     *
     * @return the settings
     */
    @Internal
    Map<String, String> getTransportSettings();

    /**
     * The absolute path of {@code ocx.toml}; never a key.
     *
     * @return the file, or null in package mode
     */
    @Internal
    @Nullable File getProjectFile();

    /**
     * A short text for messages, such as {@code jq (ocx.toml, group default)}.
     *
     * @return the display name
     */
    @Internal
    String getDisplayName();
}
