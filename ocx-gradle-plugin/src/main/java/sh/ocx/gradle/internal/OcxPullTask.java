package sh.ocx.gradle.internal;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import sh.ocx.gradle.OcxService;

/** {@code ocxPull}: runs {@code ocx pull}, which warms the store. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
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
        throw new UnsupportedOperationException("not implemented: P3");
    }
}
