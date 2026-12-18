package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** C-129 and S-146: the head scanner holds stdout while it can still be one error document. */
class PumpTest {
    private static final int BOUND = 65_536;

    /** Feeds the bytes one at a time and returns the 1-based index of the byte that released, or 0 if none did. */
    private static int releasedAt(byte[] bytes) {
        Pump.HeadScanner scanner = new Pump.HeadScanner();
        for (int index = 0; index < bytes.length; index++) {
            scanner.feed(bytes[index]);
            if (scanner.isReleased()) {
                return index + 1;
            }
        }
        return 0;
    }

    private static int releasedAt(String text) {
        return releasedAt(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void headScannerReleasesOnlyWhenTheShapeBreaks() {
        assertEquals(0, releasedAt(" \t\r\n {"), "whitespace then an open brace is held");
        assertEquals(
                0,
                releasedAt("{\"a\":\"}{][\\\"\"}"),
                "braces and escaped quotes in a string are held");
        assertEquals(0, releasedAt("{\"a\":[[1],[{\"b\":[]}]]}"), "nested arrays are held");
        assertEquals(0, releasedAt("{\"a\":1}\n"), "an object then a newline is held");
        assertEquals(
                0,
                releasedAt("{\"a\":\"h\u00e9\u20ac\ud83d\ude00}\\\"\"}"),
                "a multi-byte string holding } and an escaped quote is held");
        assertEquals(
                9,
                releasedAt("{\"a\":1}\n{"),
                "an object then an open brace releases at the second brace");
        assertEquals(1, releasedAt("[1]"), "an array first releases at the bracket");
        assertEquals(1, releasedAt("x"), "any other first byte releases at once");
        assertEquals(3, releasedAt(" \n#"), "a stray byte after whitespace releases at once");

        byte[] held = new byte[BOUND + 1];
        java.util.Arrays.fill(held, (byte) ' ');
        held[0] = '{';
        assertEquals(BOUND + 1, releasedAt(held), "the 65,537th held byte releases");
        assertEquals(
                0, releasedAt(java.util.Arrays.copyOf(held, BOUND)), "65,536 held bytes are held");
    }
}
