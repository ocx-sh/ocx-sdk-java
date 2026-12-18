package sh.ocx.gradle.internal;

import java.io.File;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.work.NormalizeLineEndings;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxLauncher;

/**
 * The immutable, serializable value behind {@link OcxLauncher}. It holds the key of a tool task and, apart from it, the
 * values the plugin passes to {@code ocx}. Two launchers are equal when all their content is equal.
 */
public final class LauncherImpl implements OcxLauncher, OcxLauncherView {
    private static final long serialVersionUID = 1L;

    private final String mode;
    private final List<String> bindings;
    private final List<String> groups;
    private final @Nullable String identifier;
    private final List<File> declarationFiles;
    private final List<File> patchSnapshot;
    private final String host;
    private final Map<String, String> settings;
    private final Map<String, String> transportSettings;
    private final @Nullable File projectFile;
    private final String displayName;
    private final Map<String, String> sessionValues;

    LauncherImpl(
            String mode,
            List<String> bindings,
            List<String> groups,
            @Nullable String identifier,
            List<File> declarationFiles,
            List<File> patchSnapshot,
            String host,
            Map<String, String> settings,
            Map<String, String> transportSettings,
            @Nullable File projectFile,
            String displayName,
            Map<String, String> sessionValues) {
        this.mode = mode;
        this.bindings = List.copyOf(bindings);
        this.groups = List.copyOf(groups);
        this.identifier = identifier;
        this.declarationFiles = List.copyOf(declarationFiles);
        this.patchSnapshot = List.copyOf(patchSnapshot);
        this.host = host;
        this.settings = Collections.unmodifiableMap(new TreeMap<>(settings));
        this.transportSettings = Collections.unmodifiableMap(new TreeMap<>(transportSettings));
        this.projectFile = projectFile;
        this.displayName = displayName;
        this.sessionValues = Collections.unmodifiableMap(new LinkedHashMap<>(sessionValues));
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
        return patchSnapshot;
    }

    @Override
    @Input
    public String getHost() {
        return host;
    }

    @Override
    @Input
    public Map<String, String> getSettings() {
        return settings;
    }

    @Override
    @Internal
    public @Nullable String getDefaultExecutable() {
        return mode.equals("project") && bindings.size() == 1 ? bindings.get(0) : null;
    }

    @Override
    @Internal
    public Map<String, String> getTransportSettings() {
        return transportSettings;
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
    public boolean equals(@Nullable Object other) {
        return other instanceof LauncherImpl that
                && mode.equals(that.mode)
                && bindings.equals(that.bindings)
                && groups.equals(that.groups)
                && Objects.equals(identifier, that.identifier)
                && declarationFiles.equals(that.declarationFiles)
                && patchSnapshot.equals(that.patchSnapshot)
                && host.equals(that.host)
                && settings.equals(that.settings)
                && transportSettings.equals(that.transportSettings)
                && Objects.equals(projectFile, that.projectFile)
                && displayName.equals(that.displayName)
                && sessionValues.equals(that.sessionValues);
    }

    @Override
    public int hashCode() {
        return Objects.hash(
                mode,
                bindings,
                groups,
                identifier,
                declarationFiles,
                patchSnapshot,
                host,
                settings,
                transportSettings,
                projectFile,
                displayName,
                sessionValues);
    }

    @Override
    public String toString() {
        return displayName;
    }
}
