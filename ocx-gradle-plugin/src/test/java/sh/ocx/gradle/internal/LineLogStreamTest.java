package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.Logger;
import org.junit.jupiter.api.Test;

/** The line buffering of the stream that turns tool output into log lines. */
class LineLogStreamTest {
    private final List<String> lines = new ArrayList<>();

    private Logger recorder() {
        return (Logger)
                Proxy.newProxyInstance(
                        Logger.class.getClassLoader(),
                        new Class<?>[] {Logger.class},
                        (proxy, method, args) -> {
                            if (method.getName().equals("log")
                                    && args.length == 2
                                    && args[0] instanceof LogLevel level) {
                                lines.add(level + ":" + args[1]);
                            }
                            return null;
                        });
    }

    @Test
    void aCompleteLineIsLoggedOnceAtTheGivenLevelWithoutItsBreak() throws IOException {
        LineLogStream stream = new LineLogStream(recorder(), LogLevel.QUIET);

        stream.write("one\ntwo\n".getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("QUIET:one", "QUIET:two"), lines);
    }

    @Test
    void aPartialLineWaitsForItsBreakAcrossWrites() throws IOException {
        LineLogStream stream = new LineLogStream(recorder(), LogLevel.ERROR);

        stream.write("par".getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of(), lines);
        stream.write("tial\n".getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("ERROR:partial"), lines);
    }

    @Test
    void closeLogsTheLastLineWithNoBreak() throws IOException {
        LineLogStream stream = new LineLogStream(recorder(), LogLevel.LIFECYCLE);

        stream.write("tail".getBytes(StandardCharsets.UTF_8));
        stream.close();

        assertEquals(List.of("LIFECYCLE:tail"), lines);
    }

    @Test
    void closeLogsNothingWhenNoPartialLineIsBuffered() throws IOException {
        LineLogStream stream = new LineLogStream(recorder(), LogLevel.LIFECYCLE);

        stream.write("done\n".getBytes(StandardCharsets.UTF_8));
        stream.close();

        assertEquals(List.of("LIFECYCLE:done"), lines);
    }

    @Test
    void aCarriageReturnBeforeTheBreakIsDropped() throws IOException {
        LineLogStream stream = new LineLogStream(recorder(), LogLevel.INFO);

        stream.write("windows\r\n".getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("INFO:windows"), lines);
    }

    @Test
    void anEmptyLineIsLoggedAsAnEmptyLine() throws IOException {
        LineLogStream stream = new LineLogStream(recorder(), LogLevel.INFO);

        stream.write("\n".getBytes(StandardCharsets.UTF_8));

        assertEquals(List.of("INFO:"), lines);
    }

    @Test
    void multiByteTextSplitAcrossWritesDecodesAsOneLine() throws IOException {
        LineLogStream stream = new LineLogStream(recorder(), LogLevel.INFO);
        byte[] bytes = "grüße\n".getBytes(StandardCharsets.UTF_8);

        stream.write(bytes, 0, 3);
        stream.write(bytes, 3, bytes.length - 3);

        assertEquals(List.of("INFO:grüße"), lines);
    }
}
