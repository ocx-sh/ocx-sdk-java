package sh.ocx.gradle.internal;

import java.util.List;
import sh.ocx.gradle.OcxEnvironment;

/** The content-equal, serializable copy of the {@code EnvVars} report (P4). */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class EnvironmentValue implements OcxEnvironment {
    private static final long serialVersionUID = 1L;

    /** Creates an empty value. */
    public EnvironmentValue() {}

    @Override
    public List<Entry> getEntries() {
        throw new UnsupportedOperationException("not implemented: P4");
    }

    @Override
    public List<String> getBinaries() {
        throw new UnsupportedOperationException("not implemented: P4");
    }

    @Override
    public List<String> getEntrypoints() {
        throw new UnsupportedOperationException("not implemented: P4");
    }
}
