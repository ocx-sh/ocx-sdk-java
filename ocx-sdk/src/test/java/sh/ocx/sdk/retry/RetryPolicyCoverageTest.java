package sh.ocx.sdk.retry;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** C-208: a negative wait bound is refused by both setters that take one. */
class RetryPolicyCoverageTest {
    @Test
    void aNegativeInitialDelayIsRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> RetryPolicy.defaults().withInitialDelay(Duration.ofMillis(-1)));
    }

    @Test
    void aNegativeMaxDelayIsRefused() {
        assertThrows(
                IllegalArgumentException.class,
                () -> RetryPolicy.defaults().withMaxDelay(Duration.ofNanos(-1)));
    }
}
