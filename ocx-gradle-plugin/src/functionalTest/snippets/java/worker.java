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
