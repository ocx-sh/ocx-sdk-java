package sh.ocx.gradle.internal;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.MapProperty;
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
@DisableCachingByDefault(because = "the check is pure, offline and takes milliseconds")
public abstract class OcxVerifyTask extends DefaultTask {
    /** Creates the task; Gradle instantiates it. */
    // Gradle only instantiates a generated subclass, so the conventions can be set here.
    @SuppressWarnings("this-escape")
    public OcxVerifyTask() {
        getDeclarations().from((Callable<List<File>>) this::declarations);
        getMarker().convention(getProject().getLayout().getBuildDirectory().file("ocx/verify.ok"));
    }

    /** The inputs: {@code ocx.toml} when it exists, and the sibling {@code ocx.lock} when it exists. */
    private List<File> declarations() {
        if (!getProjectFile().isPresent()) {
            return List.of();
        }
        File toml = getProjectFile().get().getAsFile();
        if (!toml.isFile()) {
            return List.of();
        }
        File lock = new File(toml.getParentFile(), "ocx.lock");
        return lock.isFile() ? List.of(toml, lock) : List.of(toml);
    }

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

    /** Runs the check. */
    @TaskAction
    public void verify() {
        getOcxService()
                .get()
                .internalState()
                .lockCheck(getProjectFile().get().getAsFile(), getSession().get());
        Path marker = getMarker().get().getAsFile().toPath();
        try {
            Files.createDirectories(marker.getParent());
            Files.writeString(marker, "ok\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
