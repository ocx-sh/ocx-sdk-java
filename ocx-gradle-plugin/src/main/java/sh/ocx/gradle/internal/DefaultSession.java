package sh.ocx.gradle.internal;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import sh.ocx.gradle.OcxSession;
import sh.ocx.sdk.EnvName;

/**
 * The session settings of an extension. A secret name and the names the plugin owns are refused when they are put.
 * A provider is not queried until the launcher is read.
 */
public class DefaultSession implements OcxSession {
    private final ProviderFactory providers;
    private final Map<String, Provider<String>> values = new LinkedHashMap<>();

    /**
     * Creates the session.
     *
     * @param providers the provider factory of the build
     */
    public DefaultSession(ProviderFactory providers) {
        this.providers = providers;
    }

    @Override
    public void put(EnvName name, String value) {
        put(name, providers.provider(new Constant(value)));
    }

    @Override
    public void put(EnvName name, Provider<String> value) {
        String key = name.getName();
        switch (SettingClasses.classify(key)) {
            case SECRET ->
                    throw new InvalidUserDataException(
                            key
                                    + " is a secret: it cannot be a session setting."
                                    + " ocx reads it from the inherited environment.");
            case OWNED ->
                    throw new InvalidUserDataException(
                            key
                                    + " is set by the plugin from the launcher: it cannot be a session"
                                    + " setting.");
            default -> values.put(key, value);
        }
    }

    /**
     * The values by variable name. The provider reads each value provider when it is read, and a value without a
     * result is left out.
     *
     * @return the provider of the map
     */
    public Provider<Map<String, String>> values() {
        return providers.provider(new Collect(values));
    }

    private record Constant(String value) implements Callable<String> {
        @Override
        public String call() {
            return value;
        }
    }

    private record Collect(Map<String, Provider<String>> values)
            implements Callable<Map<String, String>> {
        @Override
        public Map<String, String> call() {
            Map<String, String> result = new LinkedHashMap<>();
            values.forEach((name, value) -> {
                String text = value.getOrNull();
                if (text != null) {
                    result.put(name, text);
                }
            });
            return result;
        }
    }
}
