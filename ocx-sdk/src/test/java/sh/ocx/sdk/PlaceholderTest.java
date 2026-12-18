package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class PlaceholderTest {
    @Test
    void namesTheSdk() {
        assertEquals("ocx-sdk", Placeholder.name());
    }
}
