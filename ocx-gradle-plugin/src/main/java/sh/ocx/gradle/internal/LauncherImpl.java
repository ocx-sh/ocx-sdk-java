package sh.ocx.gradle.internal;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.Supplier;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.work.NormalizeLineEndings;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.sdk.PublicEnv;

/**
 * The immutable, serializable value behind {@link OcxLauncher}. It holds declared state only: no ambient {@code OCX_*}
 * value is a field, so the value is safe to read while the build is configured and to store in the configuration
 * cache. The ambient part of the key is read from the process environment each time Gradle calls the getter.
 * {@link #getSettings()} reads the whole environment, and Gradle calls it when it fingerprints a task.
 * {@link #getPatchSnapshot()} reads one name, because Gradle also calls it while it builds the task graph, and a read
 * of the whole environment there would store every variable in the configuration cache. {@link
 * #getTransportSettings()} reads no environment. {@link #getProjectDir()} is internal state: no getter of the key
 * returns it, so the key stays the same when the project moves. Two launchers are equal when all their declared content is equal.
 */
public final class LauncherImpl implements OcxLauncher, OcxLauncherView {
    private static final long serialVersionUID = 3L;
    private static final String PREFIX = "OCX_";
    private static final String PATCH_SNAPSHOT = PublicEnv.OCX_PATCH_SNAPSHOT.getName();
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    private final String mode;
    private final List<String> bindings;
    private final List<String> groups;
    private final @Nullable String identifier;
    private final List<File> declarationFiles;
    private final String host;
    private final @Nullable File projectFile;
    private final String displayName;
    private final Map<String, String> sessionValues;
    private final @Nullable File projectDir;

    LauncherImpl(
            String mode,
            List<String> bindings,
            List<String> groups,
            @Nullable String identifier,
            List<File> declarationFiles,
            String host,
            @Nullable File projectFile,
            String displayName,
            Map<String, String> sessionValues,
            @Nullable File projectDir) {
        this.mode = mode;
        this.bindings = frozen(bindings);
        this.groups = frozen(groups);
        this.identifier = identifier;
        this.declarationFiles = frozen(declarationFiles);
        this.host = host;
        this.projectFile = projectFile;
        this.displayName = displayName;
        this.sessionValues = Collections.unmodifiableMap(new LinkedHashMap<>(sessionValues));
        this.projectDir = projectDir;
    }

    // Gradle 8.14 cannot load a List.copyOf list from the configuration cache ("null array"), so
    // the lists are ArrayList copies behind an unmodifiable view.
    private static <T> List<T> frozen(List<T> list) {
        return Collections.unmodifiableList(new ArrayList<>(list));
    }

    @Override
    @Input
    public String getMode() {
        return mode;
    }

    @Override
    @Input
    public List<String> getBindings() {
        return bindings;
    }

    @Override
    @Input
    public List<String> getGroups() {
        return groups;
    }

    @Override
    @Input
    @Optional
    public @Nullable String getIdentifier() {
        return identifier;
    }

    @Override
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    @NormalizeLineEndings
    public List<File> getDeclarationFiles() {
        return declarationFiles;
    }

    @Override
    @InputFiles
    @PathSensitive(PathSensitivity.NONE)
    public List<File> getPatchSnapshot() {
        return patchSnapshotFrom(() -> System.getenv(PATCH_SNAPSHOT));
    }

    @Override
    @Input
    public String getHost() {
        return host;
    }

    @Override
    @Input
    public Map<String, String> getSettings() {
        return settingsFrom(System.getenv(), WINDOWS);
    }

    @Override
    @Internal
    public @Nullable String getDefaultExecutable() {
        return mode.equals("project") && bindings.size() == 1 ? bindings.get(0) : null;
    }

    @Override
    @Internal
    public Map<String, String> getTransportSettings() {
        return select(Map.of(), SettingClasses.Kind.TRANSPORT, WINDOWS);
    }

    @Override
    @Internal
    public @Nullable File getProjectFile() {
        return projectFile;
    }

    @Override
    @Internal
    public String getDisplayName() {
        return displayName;
    }

    @Override
    @Internal
    public Map<String, String> getSessionValues() {
        return sessionValues;
    }

    @Override
    @Internal
    public @Nullable File getProjectDir() {
        return projectDir;
    }

    /**
     * The result-class values of an environment with the session values laid over it.
     *
     * @param ambient the environment, such as {@link System#getenv()}
     * @return the settings, sorted by name
     */
    Map<String, String> settingsFrom(Map<String, String> ambient) {
        return settingsFrom(ambient, WINDOWS);
    }

    /**
     * The result-class values of an environment with the session values laid over it.
     *
     * @param ambient the environment
     * @param windows whether the environment folds the case of a name, as on Windows
     * @return the settings, sorted by name
     */
    Map<String, String> settingsFrom(Map<String, String> ambient, boolean windows) {
        return select(ambient, SettingClasses.Kind.RESULT, windows);
    }

    /**
     * The file {@code OCX_PATCH_SNAPSHOT} names, with the session value laid over the ambient one. The ambient value
     * is read only when the session holds none, so a change of the ambient variable is no configuration input while
     * the session value decides.
     *
     * @param ambient reads the ambient value of {@code OCX_PATCH_SNAPSHOT}, which is null when it is unset
     * @return the file, or empty when the name is unset or empty
     */
    List<File> patchSnapshotFrom(Supplier<@Nullable String> ambient) {
        String value = sessionValues.get(PATCH_SNAPSHOT);
        if (value == null) {
            value = ambient.get();
        }
        return value == null || value.isEmpty() ? List.of() : List.of(new File(value));
    }

    private Map<String, String> select(
            Map<String, String> ambient, SettingClasses.Kind kind, boolean windows) {
        Map<String, String> merged = new TreeMap<>();
        ambient.forEach((name, value) -> {
            String folded = SettingClasses.foldCase(name, windows);
            if (folded.startsWith(PREFIX)) {
                merged.put(folded, ExecRunner.isListed(folded) ? value : "sha256:" + sha256(value));
            }
        });
        merged.putAll(sessionValues);
        merged.keySet().removeIf(name -> SettingClasses.classify(name) != kind);
        return Collections.unmodifiableMap(merged);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("every JDK has SHA-256", e);
        }
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof LauncherImpl that
                && mode.equals(that.mode)
                && bindings.equals(that.bindings)
                && groups.equals(that.groups)
                && Objects.equals(identifier, that.identifier)
                && declarationFiles.equals(that.declarationFiles)
                && host.equals(that.host)
                && Objects.equals(projectFile, that.projectFile)
                && displayName.equals(that.displayName)
                && sessionValues.equals(that.sessionValues)
                && Objects.equals(projectDir, that.projectDir);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mode,
                bindings,
                groups,
                identifier,
                declarationFiles,
                host,
                projectFile,
                displayName,
                sessionValues,
                projectDir);
    }

    @Override
    public String toString() {
        return displayName;
    }
}
