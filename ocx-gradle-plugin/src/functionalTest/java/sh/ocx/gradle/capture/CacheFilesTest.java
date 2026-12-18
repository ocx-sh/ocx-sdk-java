package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The byte search of {@link CacheFiles} finds a planted value, wherever it sits, and finds nothing else. */
class CacheFilesTest {
    @TempDir Path tmp;

    @Test
    void aPlantedValueIsFoundInTheFileThatHoldsItOnly() throws IOException {
        Path nested = Files.createDirectories(tmp.resolve("a/b"));
        byte[] binary = {0, 1, 2, (byte) 0xff, 's', 'e', 'c', 'r', 'e', 't', 0, 7};
        Files.write(nested.resolve("holds.bin"), binary);
        Files.write(tmp.resolve("other.bin"), "secre".getBytes(StandardCharsets.UTF_8));
        Files.write(tmp.resolve("empty.bin"), new byte[0]);

        assertEquals(List.of(nested.resolve("holds.bin")), CacheFiles.filesHolding(tmp, "secret"));
        assertEquals(List.of(), CacheFiles.filesHolding(tmp, "absent"));
        assertEquals(3, CacheFiles.files(tmp).size());
    }

    @Test
    void aStringWithTheHighBitOnItsLastByteIsFound() throws IOException {
        byte[] text = "token-1".getBytes(StandardCharsets.US_ASCII);
        text[text.length - 1] |= (byte) 0x80;
        Files.write(tmp.resolve("strings.bin"), text);

        assertEquals(List.of(tmp.resolve("strings.bin")), CacheFiles.filesHolding(tmp, "token-1"));
        assertEquals(List.of(), CacheFiles.filesHolding(tmp, "token-2"));
    }

    @Test
    void aNeedleThatIsNotAsciiIsRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> CacheFiles.indexOf(new byte[1], "\u00e9".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void anEmptyNeedleIsRefused() {
        assertThrows(
                IllegalArgumentException.class, () -> CacheFiles.indexOf(new byte[1], new byte[0]));
    }
}
