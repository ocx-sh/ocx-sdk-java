package sh.ocx.gradle;

import org.gradle.api.provider.Provider;
import sh.ocx.sdk.EnvName;

/** Session settings: {@code OCX_*} values that every {@code ocx} call of the build carries. */
public interface OcxSession {
    /**
     * Sets a value. It passes to {@code ocx} unparsed. A secret name and the names the plugin owns are refused. A
     * session value is stored in the configuration cache entry and is part of the launcher's equality, so a
     * credential never belongs in a non-secret name: a mirror or index URL with user info is the example.
     *
     * @param name the generated name of the variable
     * @param value the value
     */
    void put(EnvName name, String value);

    /**
     * Sets a value that is read when the launcher is read. It passes to {@code ocx} unparsed.
     *
     * @param name the generated name of the variable
     * @param value the provider of the value
     */
    void put(EnvName name, Provider<String> value);
}
