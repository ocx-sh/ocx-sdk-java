package sh.ocx.gradle.internal;

import org.gradle.api.Action;
import org.gradle.api.provider.Provider;
import sh.ocx.gradle.OcxCapture;
import sh.ocx.gradle.OcxCaptureSpec;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.gradle.OcxExtension;
import sh.ocx.gradle.OcxLauncher;

/** The configuration-time features of the extension: {@code capture} and {@code environment}. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class ConfigTime {
    private ConfigTime() {}

    /**
     * Builds a capture: three providers, one value source per part read.
     *
     * @param extension the extension
     * @param action the block that fills the spec
     * @return the capture
     */
    public static OcxCapture capture(
            OcxExtension extension, Action<? super OcxCaptureSpec> action) {
        throw new UnsupportedOperationException("not implemented: P4");
    }

    /**
     * Builds the provider of an environment report.
     *
     * @param extension the extension
     * @param launcher a launcher provider the extension created
     * @return the provider of the report
     */
    public static Provider<OcxEnvironment> environment(
            OcxExtension extension, Provider<OcxLauncher> launcher) {
        throw new UnsupportedOperationException("not implemented: P4");
    }
}
