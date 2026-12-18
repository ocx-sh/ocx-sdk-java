package sh.ocx.gradle.internal;

import java.util.List;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import sh.ocx.gradle.OcxService;

/** {@code ocxPull}: runs {@code ocx pull}, which warms the store. */
@UntrackedTask(because = "its state is the ocx store, outside Gradle")
public abstract class OcxPullTask extends DefaultTask {
    /** Creates the task; Gradle instantiates it. */
    public OcxPullTask() {}

    /**
     * The absolute path of {@code ocx.toml}.
     *
     * @return the property
     */
    @Internal
    public abstract RegularFileProperty getProjectFile();

    /**
     * The groups to pull; empty means the default group.
     *
     * @return the property
     */
    @Internal
    public abstract ListProperty<String> getGroups();

    /**
     * The session values by variable name, the same values a tool run carries. A secret and an owned name never
     * appear.
     *
     * @return the property
     */
    @Internal
    public abstract MapProperty<String, String> getSession();

    /**
     * The shared service.
     *
     * @return the property
     */
    @ServiceReference(OcxService.NAME)
    @Optional
    public abstract Property<OcxService> getOcxService();

    /** Runs the command. */
    @TaskAction
    public void pull() {
        getOcxService()
                .get()
                .internalState()
                .pull(
                        getProjectFile().get().getAsFile(),
                        getGroups().getOrElse(List.of()),
                        getSession().get());
    }
}
