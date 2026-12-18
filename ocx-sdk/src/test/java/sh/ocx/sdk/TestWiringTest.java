package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * C-165: the build hands the tests the conformance corpus and splits the tests that need a real {@code ocx} binary from
 * the others. The build passes the corpus directory as the variable {@code SDKGEN_CORPUS} and states in the property
 * {@code ocx.real-binary.included} whether the running task includes the tag {@code real-binary}.
 */
class TestWiringTest {
    @Test
    void theCorpusDirectoryHoldsTheSpawnCases() {
        String value = System.getenv("SDKGEN_CORPUS");
        assertTrue(value != null && !value.isEmpty(), "SDKGEN_CORPUS is not set by the build");
        Path corpus = Path.of(value);
        assertTrue(Files.isDirectory(corpus), corpus + " is not a directory");
        assertTrue(
                Files.isRegularFile(corpus.resolve("spawn/cases.json")),
                corpus + " holds no spawn/cases.json");
    }

    @Test
    void everyOtherTaskExcludesTheRealBinaryTag() {
        assertEquals("false", System.getProperty("ocx.real-binary.included"));
    }

    @Test
    @Tag("real-binary")
    void onlyTheRealBinaryTaskRunsTheTaggedTests() {
        assertEquals("true", System.getProperty("ocx.real-binary.included"));
    }
}
