package sh.ocx.consumers.hand;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** C-250: {@code consumerTest} always finds a test, and with no binary it ends in the message that names the task. */
@Tag("consumer")
class ConsumerBinaryTest {
    @Test
    void theBinaryVariableNamesAFile() {
        Path binary = ConsumerBinary.binary();
        assertTrue(Files.isRegularFile(binary), binary.toString());
    }
}
