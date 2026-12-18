package fixture;

import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.workers.WorkerExecutor;
import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;

/** The worker variant: the task action only submits a noIsolation work item. */
@CacheableTask
public abstract class FormatWorkerTask extends DefaultTask {
    @Nested
    public abstract Property<OcxLauncher> getTool();

    @ServiceReference(OcxService.NAME)
    public abstract Property<OcxService> getOcxService();

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getSource();

    @OutputFile
    public abstract RegularFileProperty getTarget();

    @Inject
    protected abstract WorkerExecutor getWorkerExecutor();

    @TaskAction
    void format() {
        WorkerExecutor workerExecutor = getWorkerExecutor();
        //@snippet worker-submit
    }
}
