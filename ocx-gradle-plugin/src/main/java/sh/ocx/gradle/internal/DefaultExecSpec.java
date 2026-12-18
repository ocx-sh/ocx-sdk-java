package sh.ocx.gradle.internal;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxExecSpec;

/**
 * The mutable settings of one service call. The collections it returns are live, as the ones of Gradle's {@code
 * ExecSpec} are, so {@link ExecRunner} checks the variable names again when it runs the call.
 */
public final class DefaultExecSpec implements OcxExecSpec {
    private @Nullable String executable;
    private final List<String> args = new ArrayList<>();
    private final Map<String, String> environment = new LinkedHashMap<>();
    private final Set<String> passEnvironment = new LinkedHashSet<>();
    private @Nullable File workingDir;
    private InputStream standardInput = InputStream.nullInputStream();
    private OutputStream standardOutput = OutputStream.nullOutputStream();
    private OutputStream errorOutput = OutputStream.nullOutputStream();
    private boolean ignoreExitValue;

    /** Creates an empty spec. */
    public DefaultExecSpec() {}

    @Override
    public String getExecutable() {
        String name = executable;
        if (name == null) {
            throw new IllegalStateException(
                    "executable is not set: set it in the spec, or use a launcher with exactly one binding");
        }
        return name;
    }

    @Override
    public void setExecutable(String executable) {
        this.executable = Objects.requireNonNull(executable, "executable");
    }

    @Override
    public List<String> getArgs() {
        return args;
    }

    @Override
    public OcxExecSpec args(Object... args) {
        return args(List.of(args));
    }

    @Override
    public OcxExecSpec args(Iterable<?> args) {
        for (Object arg : args) {
            this.args.add(String.valueOf(Objects.requireNonNull(arg, "an argument")));
        }
        return this;
    }

    @Override
    public Map<String, String> getEnvironment() {
        return environment;
    }

    @Override
    public OcxExecSpec environment(String name, Object value) {
        EnvRules.checkEnvironmentName(name);
        environment.put(name, String.valueOf(Objects.requireNonNull(value, "value")));
        return this;
    }

    @Override
    public Set<String> getPassEnvironment() {
        return passEnvironment;
    }

    @Override
    public OcxExecSpec passEnvironment(String... names) {
        for (String name : names) {
            EnvRules.checkPassName(name);
            passEnvironment.add(name);
        }
        return this;
    }

    @Override
    public File getWorkingDir() {
        File dir = workingDir;
        if (dir == null) {
            throw new IllegalStateException(
                    "workingDir is not set: set the workingDir property of the spec, or use a launcher"
                            + " from ocx.launcherFor or ocx.launcherForPackage, which brings the project directory");
        }
        return dir;
    }

    @Override
    public void setWorkingDir(File dir) {
        this.workingDir = Objects.requireNonNull(dir, "dir").getAbsoluteFile();
    }

    @Override
    public InputStream getStandardInput() {
        return standardInput;
    }

    @Override
    public void setStandardInput(InputStream in) {
        this.standardInput = Objects.requireNonNull(in, "in");
    }

    @Override
    public OutputStream getStandardOutput() {
        return standardOutput;
    }

    @Override
    public void setStandardOutput(OutputStream out) {
        this.standardOutput = Objects.requireNonNull(out, "out");
    }

    @Override
    public OutputStream getErrorOutput() {
        return errorOutput;
    }

    @Override
    public void setErrorOutput(OutputStream err) {
        this.errorOutput = Objects.requireNonNull(err, "err");
    }

    @Override
    public boolean isIgnoreExitValue() {
        return ignoreExitValue;
    }

    @Override
    public void setIgnoreExitValue(boolean ignore) {
        this.ignoreExitValue = ignore;
    }
}
