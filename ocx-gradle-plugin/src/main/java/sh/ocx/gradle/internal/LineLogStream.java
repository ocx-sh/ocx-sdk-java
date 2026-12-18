package sh.ocx.gradle.internal;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.gradle.api.logging.LogLevel;
import org.gradle.api.logging.Logger;

/**
 * A line-buffering {@link OutputStream} over a Gradle logger. Each complete line goes to the logger at the given level
 * without its line break. A partial line stays buffered until its break arrives or the stream closes. A line longer
 * than {@link #MAX_LINE} bytes goes to the logger in pieces, so the buffer stays bounded.
 */
public final class LineLogStream extends OutputStream {
    /** The most bytes the stream holds before it logs them as one piece of a long line. */
    static final int MAX_LINE = 64 * 1024;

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
            if (line.size() >= MAX_LINE) {
                emitPiece();
            }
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

    // A piece ends before a UTF-8 sequence the cap cut, which stays in the buffer for the next
    // piece.
    private void emitPiece() {
        byte[] bytes = line.toByteArray();
        int end = bytes.length;
        int start = end - 1;
        while (start > 0 && end - start < 4 && (bytes[start] & 0xC0) == 0x80) {
            start--;
        }
        int lead = bytes[start] & 0xFF;
        int needed = lead >= 0xF0 ? 4 : lead >= 0xE0 ? 3 : lead >= 0xC0 ? 2 : 1;
        if (end - start < needed) {
            end = start;
        }
        line.reset();
        line.write(bytes, end, bytes.length - end);
        logger.log(level, new String(bytes, 0, end, StandardCharsets.UTF_8));
    }

    private void emit() {
        String text = line.toString(StandardCharsets.UTF_8);
        line.reset();
        logger.log(level, text.endsWith("\r") ? text.substring(0, text.length() - 1) : text);
    }
}
