package docs.start;

import static org.junit.jupiter.api.Assertions.assertTrue;

import docs.DocExample;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** C-405: the three quickstart examples print the version of the binary (C-408 shape: one line, `ocx <version>`). */
@Tag("docs")
class StartLibraryTest {

    private static final Pattern LINE = Pattern.compile("ocx 0\\.7\\.\\d+.*");

    private static void assertVersionLine(String output) {
        assertTrue(LINE.matcher(output.strip()).matches(), "unexpected output: " + output);
    }

    @Test
    void java() {
        DocExample.run("start-library-java", () -> assertVersionLine(DocExample.capture("java", "StartLibrary")));
    }

    @Test
    void kotlin() {
        DocExample.run("start-library-kotlin", () -> assertVersionLine(DocExample.capture("kotlin", "StartLibraryKt")));
    }

    @Test
    void groovy() {
        DocExample.run("start-library-groovy", () -> assertVersionLine(DocExample.capture("groovy", "StartLibrary")));
    }
}
