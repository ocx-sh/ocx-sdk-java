<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Run a tool from a Gradle worker {#worker}

This page shows how to run a tool from a worker action instead of the task
thread.

The plugin needs Gradle 8.14.9 or later and Java 17 or later. The worker
reuses the launcher and the service of the task class in [Use a tool from your
own task or worker](custom-task.md).

## Submit the worker {#submit}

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
class does.
