package sh.ocx.gradle.internal;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Map;
import java.util.Set;
import sh.ocx.gradle.OcxExecSpec;

/** The mutable settings of one service call. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class DefaultExecSpec implements OcxExecSpec {
    /** Creates an empty spec. */
    public DefaultExecSpec() {}

    @Override
    public String getExecutable() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public void setExecutable(String executable) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public List<String> getArgs() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public OcxExecSpec args(Object... args) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public OcxExecSpec args(Iterable<?> args) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public Map<String, String> getEnvironment() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public OcxExecSpec environment(String name, Object value) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public Set<String> getPassEnvironment() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public OcxExecSpec passEnvironment(String... names) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public File getWorkingDir() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public void setWorkingDir(File dir) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public InputStream getStandardInput() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public void setStandardInput(InputStream in) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public OutputStream getStandardOutput() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public void setStandardOutput(OutputStream out) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public OutputStream getErrorOutput() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public void setErrorOutput(OutputStream err) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public boolean isIgnoreExitValue() {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    @Override
    public void setIgnoreExitValue(boolean ignore) {
        throw new UnsupportedOperationException("not implemented: P2");
    }
}
