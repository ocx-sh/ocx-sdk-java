package docs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** C-405: a failing example names its key and the page that cites it (DOC-EX-07). */
class DocExampleTest {

    @Test
    void aFailingBodyNamesTheKeyAndThePageFoundUnderDocs() {
        // The page of the first example is the quickstart; until it cites the key the message says so.
        AssertionError error =
                assertThrows(
                        AssertionError.class,
                        () ->
                                DocExample.run(
                                        "start-library-java",
                                        () -> {
                                            throw new IllegalStateException("boom");
                                        }));
        assertTrue(error.getMessage().contains("start-library-java"), error.getMessage());
        assertTrue(error.getMessage().contains("boom"), error.getMessage());
        assertTrue(
                error.getMessage().contains("docs/start/library.mdx")
                        || error.getMessage().contains("no page cites this key"),
                error.getMessage());
    }

    @Test
    void aPassingBodyThrowsNothing() {
        DocExample.run("any-key", () -> {});
    }

    @Test
    void thePageIsFoundByTheKeyLineOfAFence(@TempDir Path docs) throws IOException {
        Files.createDirectories(docs.resolve("start"));
        Files.writeString(
                docs.resolve("start/library.mdx"), "# T\n\n```java-run\n// doc: the-key\nx\n```\n");
        Files.writeString(docs.resolve("other.md"), "Mentions // doc: the-key-2 in prose.\n");
        assertEquals(docs.getFileName() + "/start/library.mdx", DocExample.pageOf("the-key", docs));
        assertEquals("no page cites this key", DocExample.pageOf("the-key-2", docs));
        assertEquals("no page cites this key", DocExample.pageOf("absent", docs));
    }
}
