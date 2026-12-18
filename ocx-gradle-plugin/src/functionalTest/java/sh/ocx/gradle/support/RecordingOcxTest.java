package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/** The recording script logs each call and hands it to the real binary unchanged. */
@DisabledOnOs(value = OS.WINDOWS, disabledReason = "the recording ocx is a sh script")
@Timeout(120)
class RecordingOcxTest {

    @TempDir Path temp;

    private String run(RecordingOcx ocx, String... arguments)
            throws IOException, InterruptedException {
        Path out = temp.resolve("out.txt");
        Process process =
                new ProcessBuilder(concat(ocx.binary().toString(), arguments))
                        .redirectOutput(out.toFile())
                        .start();
        assertTrue(process.waitFor(60, TimeUnit.SECONDS), "the recording ocx did not end");
        assertEquals(0, process.exitValue());
        return Files.readString(out, StandardCharsets.UTF_8);
    }

    private static List<String> concat(String first, String[] rest) {
        List<String> all = new ArrayList<>();
        all.add(first);
        all.addAll(List.of(rest));
        return all;
    }

    private Path realBinary() throws IOException {
        Path real = temp.resolve("it's real");
        Files.writeString(real, "#!/bin/sh\necho \"real:$*\"\n", StandardCharsets.UTF_8);
        Files.setPosixFilePermissions(real, PosixFilePermissions.fromString("rwxr-xr-x"));
        return real;
    }

    @Test
    void everyCallIsLoggedAndAnsweredByTheRealBinary() throws Exception {
        RecordingOcx ocx = RecordingOcx.create(temp, realBinary());

        String first = run(ocx, "lock", "--check");
        String second = run(ocx, "exec", "jq");

        assertEquals("real:lock --check\n", first);
        assertEquals("real:exec jq\n", second);
        assertEquals(List.of("lock --check", "exec jq"), ocx.calls());
    }

    @Test
    void clearForgetsTheCallsSoFar() throws Exception {
        RecordingOcx ocx = RecordingOcx.create(temp, realBinary());
        run(ocx, "one");

        ocx.clear();
        run(ocx, "two");

        assertEquals(List.of("two"), ocx.calls());
    }
}
