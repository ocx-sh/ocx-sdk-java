package sh.ocx.gradle.internal;

import org.gradle.api.provider.Provider;
import sh.ocx.gradle.OcxSession;
import sh.ocx.sdk.EnvName;

/** The session settings of an extension. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public abstract class DefaultSession implements OcxSession {
    /** Creates the session; Gradle instantiates it. */
    public DefaultSession() {}

    @Override
    public void put(EnvName name, String value) {
        throw new UnsupportedOperationException("not implemented: P1");
    }

    @Override
    public void put(EnvName name, Provider<String> value) {
        throw new UnsupportedOperationException("not implemented: P1");
    }
}
