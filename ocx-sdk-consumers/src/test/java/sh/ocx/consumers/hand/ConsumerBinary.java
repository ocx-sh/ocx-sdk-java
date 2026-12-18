package sh.ocx.consumers.hand;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The binary a consumer test starts. The SDK's own test fixtures live in the SDK test source set, which this module
 * cannot see, so the three languages of the consumer tests share this one guard.
 */
public final class ConsumerBinary {
    private ConsumerBinary() {}

    /**
     * Returns the binary named by {@code OCX_SDK_TEST_BINARY}.
     *
     * @return the path of an existing file
     * @throws AssertionError when the variable is unset, empty or names no file; the message names
     *     {@code task test:integration}
     */
    public static Path binary() {
        String value = System.getenv("OCX_SDK_TEST_BINARY");
        String hint =
                "OCX_SDK_TEST_BINARY is not set. Run this test through `task test:integration`, which sets it from the"
                        + " ocx.toml binding.";
        if (value == null || value.isEmpty()) {
            throw new AssertionError(hint);
        }
        Path path = Path.of(value);
        if (!Files.isRegularFile(path)) {
            throw new AssertionError("OCX_SDK_TEST_BINARY names no file: " + path + ". " + hint);
        }
        return path;
    }
}
