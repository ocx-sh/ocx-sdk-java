package sh.ocx.gradle;

import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.SetProperty;

/** The settings of one {@link OcxExtension#capture} call. */
public interface OcxCaptureSpec {
    /**
     * The launcher; required.
     *
     * @return the property
     */
    Property<OcxLauncher> getLauncher();

    /**
     * The executable; the convention is the default executable of the launcher.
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
     * The variables of the child. The values become stored parameters of the capture, so never put a secret here.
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
     * Whether a non-zero exit value is tolerated; the convention is false.
     *
     * @return the property
     */
    Property<Boolean> getIgnoreExitValue();
}
