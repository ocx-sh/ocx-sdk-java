package docs.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docs.DocExample;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * C-408: the three session-config examples print the session with the secret redacted, then the version that an
 * offline call returns. The token is a fixed fake string that the test hands over in a system property, and no line of
 * the output may contain it.
 */
@Tag("docs")
class SessionTest {

    private static final String TOKEN = "fake-token-4f2a9c71";
    private static final Pattern VERSION = Pattern.compile("ocx 0\\.7\\.\\d+.*");

    @BeforeEach
    void setToken() {
        System.setProperty("docs.token", TOKEN);
    }

    @AfterEach
    void clearToken() {
        System.clearProperty("docs.token");
    }

    private static void assertSession(String output) {
        assertFalse(output.contains(TOKEN), "the output holds the token: " + output);
        String[] lines = output.strip().split("\\R");
        assertEquals(2, lines.length, "unexpected output: " + output);
        assertEquals("[OCX_OFFLINE=1, OCX_IDENTITY_TOKEN=<redacted>]", lines[0]);
        assertTrue(VERSION.matcher(lines[1]).matches(), "unexpected version line: " + lines[1]);
    }

    @Test
    void java() {
        DocExample.run("session-config-java", () -> assertSession(DocExample.capture("java", "SessionConfig")));
    }

    @Test
    void kotlin() {
        DocExample.run("session-config-kotlin", () -> assertSession(DocExample.capture("kotlin", "SessionConfigKt")));
    }

    @Test
    void groovy() {
        DocExample.run("session-config-groovy", () -> assertSession(DocExample.capture("groovy", "SessionConfig")));
    }
}
