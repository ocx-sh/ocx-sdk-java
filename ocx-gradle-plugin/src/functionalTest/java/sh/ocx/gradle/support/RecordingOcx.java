package sh.ocx.gradle.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

/**
 * An {@code ocx} stand-in that appends its arguments as one line to a log and then runs the real binary, so the
 * handshake and every answer are the real ones. It is a {@code sh} script and therefore runs on Linux and macOS only.
 */
public final class RecordingOcx {

    private final Path script;
    private final Path log;
    private final Path environmentLog;

    private RecordingOcx(Path script, Path log, Path environmentLog) {
        this.script = script;
        this.log = log;
        this.environmentLog = environmentLog;
    }

    /**
     * Writes the script and an empty log below a directory.
     *
     * @param dir an existing directory the script and the log are created in
     * @param realBinary the binary the script hands every call to
     * @return the recording binary
     */
    public static RecordingOcx create(Path dir, Path realBinary) {
        return create(dir, realBinary, List.of());
    }

    /**
     * Writes the script as {@link #create(Path, Path)} does, and also records, once per call, the value each given
     * variable has in the environment of the call ({@code unset} when it has none).
     *
     * @param dir an existing directory the script and the logs are created in
     * @param realBinary the binary the script hands every call to
     * @param variables the names of the variables to record, plain identifiers
     * @return the recording binary
     */
    public static RecordingOcx create(Path dir, Path realBinary, List<String> variables) {
        Path script = dir.resolve("ocx-recording");
        Path log = dir.resolve("ocx-calls.log");
        Path environmentLog = dir.resolve("ocx-environments.log");
        StringBuilder format = new StringBuilder();
        StringBuilder values = new StringBuilder();
        for (String name : variables) {
            format.append(name).append("=%s ");
            values.append(" \"${").append(name).append("-unset}\"");
        }
        String text =
                "#!/bin/sh\n"
                        + "printf '%s\\n' \"$*\" >> "
                        + quote(log)
                        + "\n"
                        + (variables.isEmpty()
                                ? ""
                                : "printf '"
                                        + format.toString().stripTrailing()
                                        + "\\n'"
                                        + values
                                        + " >> "
                                        + quote(environmentLog)
                                        + "\n")
                        + "exec "
                        + quote(realBinary)
                        + " \"$@\"\n";
        try {
            Files.writeString(script, text, StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
            Files.writeString(log, "", StandardCharsets.UTF_8);
            Files.writeString(environmentLog, "", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write the recording ocx below " + dir, e);
        }
        return new RecordingOcx(script, log, environmentLog);
    }

    /** Returns the script, which a build names as its ocx binary. */
    public Path binary() {
        return script;
    }

    /** Returns one entry per call, in order: the arguments joined by single spaces. */
    public List<String> calls() {
        try {
            return Files.readAllLines(log, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + log, e);
        }
    }

    /**
     * Returns one entry per call, in the order of {@link #calls()}: the recorded variables as {@code NAME=value}
     * pairs; empty when none were asked for.
     */
    public List<String> environments() {
        try {
            return Files.readAllLines(environmentLog, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + environmentLog, e);
        }
    }

    /** Forgets the calls so far. */
    public void clear() {
        try {
            Files.write(log, new byte[0], StandardOpenOption.TRUNCATE_EXISTING);
            Files.write(environmentLog, new byte[0], StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot empty " + log, e);
        }
    }

    private static String quote(Path path) {
        return "'" + path.toAbsolutePath().toString().replace("'", "'\\''") + "'";
    }
}
