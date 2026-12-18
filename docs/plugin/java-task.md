<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Write the tool task in Java {#java-task}

This page shows the task class that runs a tool, written in Java for
`build-logic` or a plugin.

The task has the same three parts as the Kotlin and Groovy classes. They are a
nested launcher, the shared build service and a call to `exec`. [Use a tool from
your own task or worker](custom-task.mdx) explains each part.

## The task class {#class}

The fence shows the class without its imports of the Gradle and JDK types.
Register the task in the convention plugin or the build script. Set `tool` to
`ocx.launcherFor("jq")`, and set `source` and `target`. The Kotlin and Groovy
forms on [Use a tool from your own task or worker](custom-task.mdx) do the same.

<!-- markdownlint-disable MD013 -->
```java-run
// doc: custom-task.java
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
```
<!-- markdownlint-enable MD013 -->
