<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Run a tool from a Gradle worker {#worker}

This page shows how to run a tool from a worker action instead of the task
thread.

The plugin needs Gradle 8.14.9 or later and Java 17 or later. The worker
reuses the launcher and the service of the task class in [Use a tool from your
own task or worker](custom-task.mdx).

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

The first part declares four parameters: the service, the launcher, the source
and the target. The second part is the body of the task action. It uses the
`WorkerExecutor` of the injected getter `@Inject protected abstract
WorkerExecutor getWorkerExecutor()`. `FormatAction` is a class you
write: an abstract class that implements `WorkAction<FormatParams>`. Its
`execute` method reads `getParameters()` and calls `exec` on the service, as the
task class does.
