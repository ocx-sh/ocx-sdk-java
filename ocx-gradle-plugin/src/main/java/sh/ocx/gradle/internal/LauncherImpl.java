package sh.ocx.gradle.internal;

import java.io.File;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxLauncher;

/** The immutable, serializable value behind {@link OcxLauncher}. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class LauncherImpl implements OcxLauncher, OcxLauncherView {
    private static final long serialVersionUID = 1L;

    LauncherImpl() {}

    @Override
    public String getMode() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public List<String> getBindings() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public List<String> getGroups() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public @Nullable String getIdentifier() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public List<File> getDeclarationFiles() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public List<File> getPatchSnapshot() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public String getHost() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public Map<String, String> getSettings() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public @Nullable String getDefaultExecutable() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public Map<String, String> getTransportSettings() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public @Nullable File getProjectFile() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public String getDisplayName() {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public Map<String, String> getSessionValues() {
        throw new UnsupportedOperationException("not implemented: P1");
    }
}
