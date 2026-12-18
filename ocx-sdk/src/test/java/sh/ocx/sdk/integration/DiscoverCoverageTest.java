package sh.ocx.sdk.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.FakeOcx;

/**
 * {@code Ocx.discover()} reads the environment of its own process, so each case starts a JVM with the environment it
 * needs. The JaCoCo agent of this JVM, when there is one, goes on to the child so that the run counts.
 */
@Timeout(300) // a hang guard for every test
class DiscoverCoverageTest {
    @TempDir Path dir;

    private String probe(Map<String, String> set, String... remove) throws Exception {
        List<String> line = new ArrayList<>();
        line.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        for (String argument : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (argument.startsWith("-javaagent:") && argument.contains("jacoco")) {
                line.add(argument);
            }
        }
        line.addAll(
                List.of(
                        "-cp",
                        System.getProperty("java.class.path"),
                        DiscoverProbe.class.getName()));
        ProcessBuilder builder = new ProcessBuilder(line).redirectErrorStream(true);
        for (String name : remove) {
            builder.environment().remove(name);
        }
        builder.environment().putAll(set);
        Process process = builder.start();
        return new String(FakeOcx.boundedOutput(process, 60), StandardCharsets.UTF_8).strip();
    }

    private Path binary() throws IOException {
        return ScriptBinary.in(dir).path();
    }

    @Test
    void theBinaryPinWins() throws Exception {
        Path binary = binary();
        String output = probe(Map.of("OCX_BINARY_PIN", binary.toString(), "PATH", "/nowhere"));
        assertEquals("OK " + binary, output);
    }

    @Test
    void aPinThatNamesNoFileIsRefused() throws Exception {
        String output = probe(Map.of("OCX_BINARY_PIN", dir.resolve("absent.exe").toString()));
        assertTrue(output.startsWith("OcxSpawnException "), output);
    }

    @Test
    void anEmptyPinFallsBackToThePathAndRelativeEntriesAreSkipped() throws Exception {
        Path binary = binary();
        Files.createDirectory(dir.resolve("sub"));
        String path =
                String.join(
                        File.pathSeparator,
                        "",
                        "relative",
                        dir.resolve("sub").toString(),
                        dir.toString());
        String output = probe(Map.of("OCX_BINARY_PIN", "", "PATH", path));
        assertEquals("OK " + binary, output);
    }

    @Test
    void aPathWithoutTheBinaryNamesItself() throws Exception {
        String output =
                probe(
                        Map.of("PATH", dir.toString() + File.pathSeparator + "relative"),
                        "OCX_BINARY_PIN");
        assertTrue(output.startsWith("OcxBinaryNotFoundException "), output);
        assertTrue(output.contains(dir.toString()), output);
    }

    @Test
    void anUnsetPathIsSaid() throws Exception {
        String output = probe(Map.of(), "PATH", "OCX_BINARY_PIN");
        assertTrue(output.startsWith("OcxBinaryNotFoundException "), output);
        assertTrue(output.contains("PATH (not set)"), output);
    }
}
