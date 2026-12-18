package docs.library;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docs.DocExample;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * C-408: the three provide-adopt examples print the source and the version of the adopted binary. The test environment
 * sets OCX_BINARY_PIN, so the source word is PIN.
 */
@Tag("docs")
class ProvideTest {

    private static final Pattern LINE = Pattern.compile("PIN 0\\.7\\.\\d+.*");

    private static void assertAdopted(String output) {
        assertTrue(LINE.matcher(output.strip()).matches(), "unexpected output: " + output);
    }

    @Test
    void java() {
        DocExample.run("provide-adopt-java", () -> assertAdopted(DocExample.capture("java", "ProvideAdopt")));
    }

    @Test
    void kotlin() {
        DocExample.run("provide-adopt-kotlin", () -> assertAdopted(DocExample.capture("kotlin", "ProvideAdoptKt")));
    }

    @Test
    void groovy() {
        DocExample.run("provide-adopt-groovy", () -> assertAdopted(DocExample.capture("groovy", "ProvideAdopt")));
    }
}
