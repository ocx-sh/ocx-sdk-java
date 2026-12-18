import org.jspecify.annotations.NullMarked;

/** The OCX SDK for Java. */
@NullMarked
module sh.ocx.sdk {
    requires static org.jspecify;

    exports sh.ocx.sdk;
    exports sh.ocx.sdk.json;
    exports sh.ocx.sdk.types;
}
