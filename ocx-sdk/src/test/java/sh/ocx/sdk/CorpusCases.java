package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonObject;

/** The decode cases of the conformance corpus: one directory per case, read from {@code SDKGEN_CORPUS}. */
final class CorpusCases {
    /** One case: its name, the stdout text and the parsed {@code expect.json}. */
    record Case(String name, String instance, JsonObject expect) {}

    private CorpusCases() {}

    /** The corpus root. An unset variable fails the test; there is no fallback. */
    static Path root() {
        String value = System.getenv("SDKGEN_CORPUS");
        if (value == null || value.isEmpty()) {
            fail("SDKGEN_CORPUS is not set");
        }
        return Path.of(value);
    }

    /** Every directory below the corpus root that holds an {@code expect.json}, sorted by name. */
    static List<Case> load() throws IOException {
        Path root = root();
        try (Stream<Path> entries = Files.list(root)) {
            List<Path> dirs =
                    entries.filter(d -> Files.isRegularFile(d.resolve("expect.json")))
                            .sorted()
                            .toList();
            return dirs.stream().map(CorpusCases::read).toList();
        }
    }

    private static Case read(Path dir) {
        try {
            String instance =
                    Files.readString(
                            dir.resolve("instance.json"), java.nio.charset.StandardCharsets.UTF_8);
            JsonObject expect =
                    (JsonObject) Json.parseUtf8(Files.readAllBytes(dir.resolve("expect.json")));
            return new Case(dir.getFileName().toString(), instance, expect);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(dir + ": " + e.getMessage(), e);
        }
    }
}
