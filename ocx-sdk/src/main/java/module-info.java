import org.jspecify.annotations.NullMarked;

/** The OCX SDK for Java. */
@NullMarked
module sh.ocx.sdk {
    requires java.net.http;
    requires jdk.security.auth;
    requires static org.jspecify;

    exports sh.ocx.sdk;
    exports sh.ocx.sdk.json;
    exports sh.ocx.sdk.provision;
    exports sh.ocx.sdk.retry;
    exports sh.ocx.sdk.session;
    exports sh.ocx.sdk.types;
}
