package sh.ocx.gradle.internal;

import org.gradle.api.provider.Provider;
import sh.ocx.gradle.OcxExtension;
import sh.ocx.gradle.OcxLauncher;

/** Builds launchers for an extension and remembers the ambient-free view of each provider it returns. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class LauncherFactory {
    LauncherFactory() {}

    /**
     * Returns the factory of an extension, creating it on first use. The factory lives with the extension and is shared
     * by nothing else.
     *
     * @param extension the extension
     * @return its factory
     */
    public static LauncherFactory of(OcxExtension extension) {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    /**
     * Returns the ambient-free view of a launcher provider this factory created.
     *
     * @param launcher a provider returned by the extension's {@code launcherFor} methods
     * @return the view
     * @throws IllegalArgumentException when the provider is not one the extension created
     */
    public OcxLauncherView viewOf(Provider<OcxLauncher> launcher) {
        throw new UnsupportedOperationException("not implemented: P1");
    }
}
