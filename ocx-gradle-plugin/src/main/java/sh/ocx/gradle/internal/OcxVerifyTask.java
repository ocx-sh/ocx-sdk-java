package sh.ocx.gradle.internal;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.services.ServiceReference;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.SkipWhenEmpty;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.work.NormalizeLineEndings;
import sh.ocx.gradle.OcxService;

/** {@code ocxVerify}: runs {@code ocx lock --check}. Up to date while {@code ocx.toml} and {@code ocx.lock} are unchanged. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
@DisableCachingByDefault(because = "the check is pure, offline and takes milliseconds")
public abstract class OcxVerifyTask extends DefaultTask {
    /** Creates the task; Gradle instantiates it. */
    public OcxVerifyTask() {}

    /**
     * {@code ocx.toml} and its sibling {@code ocx.lock}.
     *
     * @return the files
     */
    @InputFiles
    @SkipWhenEmpty
    @PathSensitive(PathSensitivity.NAME_ONLY)
    @NormalizeLineEndings
    public abstract ConfigurableFileCollection getDeclarations();

    /**
     * The marker file a green check writes.
     *
     * @return the property
     */
    @OutputFile
    public abstract RegularFileProperty getMarker();

    /**
     * The absolute path of {@code ocx.toml}.
     *
     * @return the property
     */
    @Internal
    public abstract RegularFileProperty getProjectFile();

    /**
     * The shared service.
     *
     * @return the property
     */
    @ServiceReference(OcxService.NAME)
    @Optional
    public abstract Property<OcxService> getOcxService();

    /** Runs the check. */
    @TaskAction
    public void verify() {
        throw new UnsupportedOperationException("not implemented: P3");
    }
}
