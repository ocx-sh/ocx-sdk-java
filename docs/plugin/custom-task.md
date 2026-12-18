<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Use a tool from your own task or worker

This page shows how to run a tool from a custom task class and from a worker.

The plugin needs Gradle 8.14.9 or later and Java 17 or later. For the first
working task, see [Run a pinned tool from a Gradle build](../start/plugin.mdx).
For the ready-made task type, see [Run a tool as a cacheable build
task](exec-task.md).

## Write the task class

A custom task takes the launcher as a nested input and reaches the tool through
the shared build service. This task formats a JSON file with `jq`.

Three parts matter:

- `@Nested` on the launcher property. The launcher is an input of the task, so a
  change to the tool makes the task run again.
- `@ServiceReference(OcxService.NAME)` on the service property.
  `OcxService.NAME` is `sh.ocx`. The plugin registers the service, and Gradle
  fills the property.
- `exec(launcher, spec)` on the service, in the task action. It runs the tool
  and returns the result.

Declare the source with `@InputFile` and the target with `@OutputFile`, as in
any cacheable task.

Kotlin:

<!-- markdownlint-disable MD013 -->
```kotlin-run
// doc: custom-task.kotlin
import sh.ocx.gradle.OcxLauncher
import sh.ocx.gradle.OcxService

@CacheableTask
abstract class FormatJson : DefaultTask() {
    @get:Nested abstract val tool: Property<OcxLauncher>
    @get:ServiceReference(OcxService.NAME) abstract val ocxService: Property<OcxService>
    @get:InputFile @get:PathSensitive(PathSensitivity.RELATIVE) abstract val source: RegularFileProperty
    @get:OutputFile abstract val target: RegularFileProperty

    @TaskAction fun format() = target.get().asFile.outputStream().use { out ->
        ocxService.get().exec(tool.get()) {
            args("-S", ".", source.get().asFile.path)
            standardOutput = out
        }
    }
}
tasks.register<FormatJson>("formatJson") {
    tool = ocx.launcherFor("jq")
    source = layout.projectDirectory.file("src/data.json")
    target = layout.buildDirectory.file("data.json")
}
```
<!-- markdownlint-enable MD013 -->

Groovy:

<!-- markdownlint-disable MD013 -->
```groovy-run
// doc: custom-task.groovy
import sh.ocx.gradle.OcxLauncher
import sh.ocx.gradle.OcxService

@CacheableTask
abstract class FormatJson extends DefaultTask {
    @Nested abstract Property<OcxLauncher> getTool()
    @ServiceReference('sh.ocx') abstract Property<OcxService> getOcxService()
    @InputFile @PathSensitive(PathSensitivity.RELATIVE) abstract RegularFileProperty getSource()
    @OutputFile abstract RegularFileProperty getTarget()

    @TaskAction void format() {
        target.get().asFile.withOutputStream { out ->
            ocxService.get().exec(tool.get()) { spec ->
                spec.args('-S', '.', source.get().asFile.path)
                spec.standardOutput = out
            }
        }
    }
}
tasks.register('formatJson', FormatJson) {
    tool = ocx.launcherFor('jq')
    source = layout.projectDirectory.file('src/data.json')
    target = layout.buildDirectory.file('data.json')
}
```
<!-- markdownlint-enable MD013 -->

Java, for a task class in `build-logic` or a plugin:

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

`OcxService.exec` throws `OcxToolException` when the tool exits with a non-zero
value, and `OcxCommandException` when `ocx` itself fails. Set `ignoreExitValue`
on the spec to tolerate a non-zero exit value.

## Run the tool from a worker

A worker runs the tool off the task thread. Pass the service and the launcher as
worker parameters, and submit the action with `noIsolation()`. A worker with
classpath or process isolation runs in another class loader or process. The
service and launcher of the build do not reach it.

```java-run
// doc: worker.java
public interface FormatParams extends WorkParameters {
    Property<OcxService> getOcxService();
    Property<OcxLauncher> getTool();
    RegularFileProperty getSource();
    RegularFileProperty getTarget();
}
// in the task action:
workerExecutor.noIsolation().submit(FormatAction.class, p -> {
    p.getOcxService().set(getOcxService()); p.getTool().set(getTool());
    p.getSource().set(getSource()); p.getTarget().set(getTarget());
});
```

The first part declares the parameters. The second part is the body of the task
action. The worker action reads the two parameters and calls `exec`, as the task
above does.

## Cancel a build

A cancelled build ends the tool. Gradle interrupts the task thread on a cancel,
and the plugin ends the child process. A test shows this on Gradle 8.14.9 and
9.9.4, so this page states no cancellation limitation.
