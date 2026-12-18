package sh.ocx.gradle.internal;

import java.io.Serializable;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.jspecify.annotations.Nullable;

/** Runs a tool at configuration time and returns one part of its output; the part is a parameter (P4). */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public abstract class CaptureValueSource
        implements ValueSource<Serializable, CaptureValueSource.Parameters> {
    /** Creates the value source; Gradle instantiates it. */
    public CaptureValueSource() {}

    /** The part of the run this value source returns. */
    public enum Part {
        /** The standard output, as {@link CapturedBytes}. */
        STDOUT,
        /** The standard error, as {@link CapturedBytes}. */
        STDERR,
        /** The exit value, as {@link ExecResultValue}. */
        RESULT
    }

    /** The parameters of the value source. */
    public interface Parameters extends ValueSourceParameters {
        /**
         * The value of {@code sh.ocx.binary}.
         *
         * @return the property
         */
        Property<String> getBinary();

        /**
         * The cache directory of {@code ocxProvision}.
         *
         * @return the property
         */
        Property<String> getCacheDir();

        /**
         * Whether Gradle runs with {@code --offline}.
         *
         * @return the property
         */
        Property<Boolean> getOffline();

        /**
         * The ambient-free view of the launcher.
         *
         * @return the property
         */
        Property<OcxLauncherView> getLauncher();

        /**
         * The executable name.
         *
         * @return the property
         */
        Property<String> getExecutable();

        /**
         * The arguments.
         *
         * @return the property
         */
        ListProperty<String> getArgs();

        /**
         * The variables of the child.
         *
         * @return the property
         */
        MapProperty<String, String> getEnvironment();

        /**
         * The names of the daemon variables the child inherits.
         *
         * @return the property
         */
        SetProperty<String> getPassEnvironment();

        /**
         * Whether a non-zero exit value is tolerated.
         *
         * @return the property
         */
        Property<Boolean> getIgnoreExitValue();

        /**
         * The part this value source returns.
         *
         * @return the property
         */
        Property<Part> getPart();
    }

    @Override
    public @Nullable Serializable obtain() {
        throw new UnsupportedOperationException("not implemented: P4");
    }
}
