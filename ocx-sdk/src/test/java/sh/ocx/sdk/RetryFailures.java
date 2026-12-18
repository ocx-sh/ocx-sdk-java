package sh.ocx.sdk;

import java.time.Duration;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.types.ErrorDocument;

/** Builds the generated failures a retry test needs; their constructors are package-private. */
public final class RetryFailures {
    private RetryFailures() {}

    /** A failure that carries an error document of {@code command}. */
    public static OcxException failed(String command, boolean retryable) {
        return failed(command, retryable, "boom");
    }

    /** As {@link #failed(String, boolean)}, with the message the document carries. */
    public static OcxException failed(String command, boolean retryable, String message) {
        String json =
                ("{\"schema_version\":2,\"command\":\"%s\",\"exit_code\":75,"
                                + "\"error\":{\"kind\":\"temp_fail\",\"message\":\"%s\",\"retryable\":%b,"
                                + "\"context\":{}}}")
                        .formatted(command, message, retryable);
        return OcxFailedException.of(ErrorDocument.fromJson(Json.parse(json)));
    }

    /** A failure of a process that ended with {@code status}. */
    public static OcxException exited(String command, int status) {
        return new OcxExitedException(status, new byte[0], command);
    }

    /** A failure of a call that ran past its timeout. */
    public static OcxException timedOut(String command) {
        return new OcxTimedOutException(Duration.ofSeconds(1), command);
    }

    /** A cancelled call; it names no command. */
    public static OcxException cancelled() {
        return OcxCancelledException.of(null);
    }
}
