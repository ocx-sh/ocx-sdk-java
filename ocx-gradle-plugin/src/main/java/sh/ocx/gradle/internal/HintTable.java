package sh.ocx.gradle.internal;

import org.jspecify.annotations.Nullable;

/** Maps a failure of {@code ocx} to a hint line: the detail slug first, then the exit category. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class HintTable {
    private HintTable() {}

    /**
     * Returns the hint of a failure. It never reads a message.
     *
     * @param slug the detail slug, or null
     * @param exitCode the exit code of {@code ocx}
     * @param category the exit category
     * @param offline whether Gradle runs with {@code --offline}
     * @return the hint line
     */
    public static String hint(
            @Nullable String slug, int exitCode, String category, boolean offline) {
        throw new UnsupportedOperationException("not implemented: P2");
    }
}
