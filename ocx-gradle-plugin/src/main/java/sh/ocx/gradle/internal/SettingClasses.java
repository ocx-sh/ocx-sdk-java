package sh.ocx.gradle.internal;

/** The class of every {@code OCX_*} name, which decides how a value reaches {@code ocx} and the key (design section 7). */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class SettingClasses {
    /** The class of a setting. */
    public enum Kind {
        /** A secret: never stored, inherited only, refused in the session. */
        SECRET,
        /** A name the library or the plugin owns: never stored. */
        OWNED,
        /** A setting that changes where bytes come from, never which bytes. */
        TRANSPORT,
        /** {@code OCX_PATCH_SNAPSHOT}: keyed by the content of the file it names. */
        RESULT_FILE,
        /** Any other name: keyed by its value. */
        RESULT
    }

    private SettingClasses() {}

    /**
     * Classifies a name.
     *
     * @param name the variable name
     * @return its class
     */
    public static Kind classify(String name) {
        throw new UnsupportedOperationException("not implemented: P1");
    }
}
