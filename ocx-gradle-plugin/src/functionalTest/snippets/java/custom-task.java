import sh.ocx.gradle.OcxLauncher;
import sh.ocx.gradle.OcxService;

@CacheableTask
public abstract class FormatJson extends DefaultTask {
    @Nested
    public abstract Property<OcxLauncher> getTool();

    @ServiceReference(OcxService.NAME)
    public abstract Property<OcxService> getOcxService();

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getSource();

    @OutputFile
    public abstract RegularFileProperty getTarget();

    @TaskAction
    void format() throws IOException {
        try (OutputStream out = Files.newOutputStream(getTarget().get().getAsFile().toPath())) {
            getOcxService()
                    .get()
                    .exec(
                            getTool().get(),
                            spec -> {
                                spec.args("-S", ".", getSource().get().getAsFile().getPath());
                                spec.setStandardOutput(out);
                            });
        }
    }
}
