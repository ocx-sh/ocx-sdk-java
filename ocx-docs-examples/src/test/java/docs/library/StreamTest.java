package docs.library;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docs.DocExample;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * C-408: the stream-bound examples show that an output limit and a cancelled token each stop the call, with the
 * exception type of each.
 */
@Tag("docs")
class StreamTest {

    private static final String STOP =
            "stopped: stdout passed 4 bytes\nstopped: cancelled before the call";

    private static void assertOutput(String output) {
        assertEquals(STOP, output.strip().replace("\r\n", "\n"));
    }

    @Test
    void java() {
        DocExample.run("stream-bound-java", () -> assertOutput(DocExample.capture("java", "StreamBound")));
    }

    @Test
    void kotlin() {
        DocExample.run("stream-bound-kotlin", () -> assertOutput(DocExample.capture("kotlin", "StreamBoundKt")));
    }

    @Test
    void groovy() {
        DocExample.run("stream-bound-groovy", () -> assertOutput(DocExample.capture("groovy", "StreamBound")));
    }
}
