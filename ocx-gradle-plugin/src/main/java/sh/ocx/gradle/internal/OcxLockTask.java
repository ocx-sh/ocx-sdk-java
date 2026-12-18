package sh.ocx.gradle.internal;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;
import sh.ocx.gradle.OcxService;

/** {@code ocxLock}: runs {@code ocx lock}, which resolves and writes {@code ocx.lock}. */
@UntrackedTask(because = "the lock is written in the source tree and is never implicit")
public abstract class OcxLockTask extends DefaultTask {
    /** Creates the task; Gradle instantiates it. */
    public OcxLockTask() {}

    /**
     * The absolute path of {@code ocx.toml}.
     *
     * @return the property
     */
    @Internal
    public abstract RegularFileProperty getProjectFile();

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
    public void lock() {
        getOcxService()
                .get()
                .internalState()
                .lock(getProjectFile().get().getAsFile(), getSession().get());
    }
}
