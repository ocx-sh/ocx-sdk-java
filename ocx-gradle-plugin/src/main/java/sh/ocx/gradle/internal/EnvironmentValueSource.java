package sh.ocx.gradle.internal;

import org.gradle.api.provider.Property;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.jspecify.annotations.Nullable;

/** Reads the {@code env --pinned} or {@code package env} report at configuration time (P4). */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public abstract class EnvironmentValueSource
        implements ValueSource<EnvironmentValue, EnvironmentValueSource.Parameters> {
    /** Creates the value source; Gradle instantiates it. */
    public EnvironmentValueSource() {}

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
    }

    @Override
    public @Nullable EnvironmentValue obtain() {
        throw new UnsupportedOperationException("not implemented: P4");
    }
}
