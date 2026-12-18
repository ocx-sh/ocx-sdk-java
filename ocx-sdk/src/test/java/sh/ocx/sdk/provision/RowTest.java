package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** The archive URL of a row: its own URL, or the mirror with the tag and the file name. */
class RowTest {
    private static final Row ROW =
            new Row(
                    "1.0.0",
                    "x86_64-unknown-linux-gnu",
                    "https://dl.example/v1.0.0/ocx.tar.gz",
                    "ab".repeat(32),
                    "v1.0.0",
                    "ocx.tar.gz");

    @Test
    void withoutAMirrorTheRowUrlIsUsed() {
        assertEquals("https://dl.example/v1.0.0/ocx.tar.gz", ROW.archiveUrl(null));
    }

    @Test
    void theMirrorGetsTheTagAndTheFilenameAndLosesTrailingSlashes() {
        String expected = "https://m.example/base/v1.0.0/ocx.tar.gz";
        assertEquals(expected, ROW.archiveUrl("https://m.example/base"));
        assertEquals(expected, ROW.archiveUrl("https://m.example/base//"));
    }

    @Test
    void aQueryOrFragmentOfTheMirrorStaysAfterThePath() {
        assertEquals(
                "https://m.example/ocx/v1.0.0/ocx.tar.gz?sig=abc",
                ROW.archiveUrl("https://m.example/ocx?sig=abc"));
        assertEquals(
                "https://m.example/ocx/v1.0.0/ocx.tar.gz?sig=a/b#frag",
                ROW.archiveUrl("https://m.example/ocx/?sig=a/b#frag"));
        assertEquals(
                "https://m.example/ocx/v1.0.0/ocx.tar.gz#frag",
                ROW.archiveUrl("https://m.example/ocx#frag"));
    }
}
