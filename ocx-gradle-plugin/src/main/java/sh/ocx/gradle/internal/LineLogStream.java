package sh.ocx.gradle.internal;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.Logger;

/**
 * A line-buffering {@link OutputStream} over a Gradle logger. Each complete line goes to the logger at the given level
 * without its line break. A partial line stays buffered until its break arrives or the stream closes.
 */
public final class LineLogStream extends OutputStream {
    private final Logger logger;
    private final LogLevel level;
    private final ByteArrayOutputStream line = new ByteArrayOutputStream();

    /**
     * Creates the stream.
     *
     * @param logger the logger that receives the lines
     * @param level the level of every line
     */
    public LineLogStream(Logger logger, LogLevel level) {
        this.logger = logger;
        this.level = level;
    }

    @Override
    public synchronized void write(int b) {
        if (b == '\n') {
            emit();
        } else {
            line.write(b);
        }
    }

    @Override
    public synchronized void write(byte[] bytes, int offset, int length) {
        for (int i = offset; i < offset + length; i++) {
            write(bytes[i]);
        }
    }

    /** Logs the buffered partial line, if any. */
    @Override
    public synchronized void close() {
        if (line.size() > 0) {
            emit();
        }
    }

    private void emit() {
        String text = line.toString(StandardCharsets.UTF_8);
        line.reset();
        logger.log(level, text.endsWith("\r") ? text.substring(0, text.length() - 1) : text);
    }
}
