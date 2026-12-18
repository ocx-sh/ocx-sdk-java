package sh.ocx.sdk.integration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.Assumptions;
import sh.ocx.sdk.Ocx;

/**
 * A stand-in for the {@code ocx} binary written as a shell script, driven through the public API only. The handshake
 * prints the file {@code FAKE_VERSION} and the text {@code FAKE_VERSION_STDERR} on stderr; every other call writes the bytes of {@code FAKE_PROBE} to the file {@code FAKE_PROBE_TO}, copies stdin to {@code FAKE_STDIN_TO}, prints the files
 * {@code FAKE_STDOUT} and {@code FAKE_STDERR}, leaves a background {@code sleep} holding the pipes for
 * {@code FAKE_BACKGROUND} seconds, creates the file {@code FAKE_READY}, waits for the file {@code FAKE_RELEASE} to exist
 * (for at most 20 s), sleeps {@code FAKE_SLEEP} seconds and exits with {@code FAKE_EXIT}. The tests set those variables
 * with {@link Ocx#withEnv}. POSIX only.
 */
final class ScriptBinary {
    private static final String SCRIPT =
            """
            #!/bin/sh
            if [ "$*" = "--format=json version" ]; then
              if [ -n "$FAKE_VERSION" ]; then cat "$FAKE_VERSION"; fi
              if [ -n "$FAKE_VERSION_STDERR" ]; then printf %s "$FAKE_VERSION_STDERR" >&2; fi
              exit "${FAKE_VERSION_EXIT:-0}"
            fi
            if [ -n "$FAKE_PROBE_TO" ]; then printf %s "$FAKE_PROBE" > "$FAKE_PROBE_TO"; fi
            if [ -n "$FAKE_STDIN_TO" ]; then cat > "$FAKE_STDIN_TO"; fi
            if [ -n "$FAKE_STDOUT" ]; then cat "$FAKE_STDOUT"; fi
            if [ -n "$FAKE_STDERR" ]; then cat "$FAKE_STDERR" >&2; fi
            if [ -n "$FAKE_BACKGROUND" ]; then sleep "$FAKE_BACKGROUND" & fi
            if [ -n "$FAKE_READY" ]; then : > "$FAKE_READY"; fi
            if [ -n "$FAKE_RELEASE" ]; then
              n=0
              while [ ! -e "$FAKE_RELEASE" ] && [ "$n" -lt 400 ]; do sleep 0.05; n=$((n+1)); done
            fi
            if [ -n "$FAKE_SLEEP" ]; then sleep "$FAKE_SLEEP"; fi
            exit "${FAKE_EXIT:-0}"
            """;

    private final Path directory;
    private final Path binary;

    private ScriptBinary(Path directory, Path binary) {
        this.directory = directory;
        this.binary = binary;
    }

    /** Writes the script into {@code directory}; skips the test on Windows, which runs no script as an executable. */
    static ScriptBinary in(Path directory) throws IOException {
        Assumptions.assumeFalse(
                System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win"),
                "the stand-in is a shell script");
        Path file = directory.resolve("ocx");
        Files.writeString(file, SCRIPT, StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x"));
        return new ScriptBinary(directory, file);
    }

    Path path() {
        return binary;
    }

    /** A file holding {@code text}, named {@code name} below the script's directory. */
    Path file(String name, String text) throws IOException {
        Path file = directory.resolve(name);
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file;
    }

    /** A file holding the bytes. */
    Path file(String name, byte[] bytes) throws IOException {
        Path file = directory.resolve(name);
        Files.write(file, bytes);
        return file;
    }

    /** A client for the script whose handshake prints {@code version}. */
    Ocx client(String version) throws IOException {
        return Ocx.of(binary).withEnv("FAKE_VERSION", file("version.json", version).toString());
    }

    /** The captured handshake document of the corpus, which the current contract accepts. */
    static String currentVersion() throws IOException {
        return corpus("captured_version/instance.json");
    }

    /** A corpus file below {@code SDKGEN_CORPUS}. */
    static String corpus(String name) throws IOException {
        return Files.readString(
                Path.of(System.getenv("SDKGEN_CORPUS")).resolve(name), StandardCharsets.UTF_8);
    }

    /** A client whose handshake the current contract accepts. */
    Ocx current() throws IOException {
        return client(currentVersion());
    }

    /** {@code ocx} answering any command with {@code stdout}, {@code stderr} and the exit status. */
    Ocx answering(String stdout, String stderr, int exit) throws IOException {
        return current()
                .withEnv("FAKE_STDOUT", file("stdout.txt", stdout).toString())
                .withEnv("FAKE_STDERR", file("stderr.txt", stderr).toString())
                .withEnv("FAKE_EXIT", Integer.toString(exit));
    }

    /** Like {@link #answering(String, String, int)} with a raw stdout. */
    Ocx answering(byte[] stdout, int exit) throws IOException {
        return current()
                .withEnv("FAKE_STDOUT", file("stdout.bin", stdout).toString())
                .withEnv("FAKE_EXIT", Integer.toString(exit));
    }
}
