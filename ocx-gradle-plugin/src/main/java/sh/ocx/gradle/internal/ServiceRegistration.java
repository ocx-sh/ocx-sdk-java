package sh.ocx.gradle.internal;

import org.gradle.api.Project;

/** Registers the shared service and fails when two classloaders hold the plugin. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class ServiceRegistration {
    private ServiceRegistration() {}

    /**
     * Registers the service once per build from build-wide parameters.
     *
     * @param project the project the plugin is applied to
     */
    public static void register(Project project) {
        throw new UnsupportedOperationException("not implemented: P3");
    }
}
