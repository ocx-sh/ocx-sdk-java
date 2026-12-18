package docs.library;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docs.DocExample;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * C-408: the errors-call examples take the branch of the exit code on a call that fails because {@code OCX_OFFLINE} is
 * set, and the errors-retry examples show that {@code RetryPolicy.defaults()} ran the failed call once.
 */
@Tag("docs")
class ErrorsTest {

    private static final String CALL = "offline, exit code 81\ncategory permission_denied, retryable false";
    private static final String RETRY = "ran 1 time, retryable false";

    private static void assertOutput(String expected, String output) {
        assertEquals(expected, output.strip().replace("\r\n", "\n"));
    }

    @Test
    void callJava() {
        DocExample.run("errors-call-java", () -> assertOutput(CALL, DocExample.capture("java", "ErrorsCall")));
    }

    @Test
    void callKotlin() {
        DocExample.run("errors-call-kotlin", () -> assertOutput(CALL, DocExample.capture("kotlin", "ErrorsCallKt")));
    }

    @Test
    void callGroovy() {
        DocExample.run("errors-call-groovy", () -> assertOutput(CALL, DocExample.capture("groovy", "ErrorsCall")));
    }

    @Test
    void retryJava() {
        DocExample.run("errors-retry-java", () -> assertOutput(RETRY, DocExample.capture("java", "ErrorsRetry")));
    }

    @Test
    void retryKotlin() {
        DocExample.run("errors-retry-kotlin", () ->
                assertOutput(RETRY, DocExample.capture("kotlin", "ErrorsRetryKt")));
    }

    @Test
    void retryGroovy() {
        DocExample.run("errors-retry-groovy", () ->
                assertOutput(RETRY, DocExample.capture("groovy", "ErrorsRetry")));
    }
}
