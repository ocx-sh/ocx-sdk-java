package sh.ocx.gradle;

import org.gradle.api.provider.Provider;
import sh.ocx.sdk.EnvName;

/** Session settings: {@code OCX_*} values that every {@code ocx} call of the build carries. */
public interface OcxSession {
    /**
     * Sets a value. It passes to {@code ocx} unparsed. A secret name and the names the plugin owns are refused.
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
