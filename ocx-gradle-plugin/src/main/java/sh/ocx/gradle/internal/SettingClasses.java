package sh.ocx.gradle.internal;

import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import sh.ocx.sdk.EnvName;
import sh.ocx.sdk.EnvPattern;
import sh.ocx.sdk.PublicEnv;

/**
 * The class of every {@code OCX_*} name, which decides how the plugin tracks and passes it. The secret set comes
 * from the generated {@link PublicEnv#isSecret(String)}; the other classes are the explicit rows of the design.
 * A name no row matches is a result setting, so a new name can cause a cache miss but never a wrong hit. An ambient
 * result name that the manifest does not list is keyed by the SHA-256 of its value and never by the value, because it
 * may be a credential of a newer {@code ocx}.
 */
public final class SettingClasses {
    /** The class of a name. */
    public enum Kind {
        /** A credential: never stored, inherited only, refused in the session. */
        SECRET,
        /** Set or removed by the library and the plugin: never stored. */
        OWNED,
        /** Changes whether a fetch succeeds, not which bytes the tool sees: passed, never tracked. */
        TRANSPORT,
        /** Names the patch snapshot: tracked by the content of the file. */
        RESULT_FILE,
        /** Changes what the tool sees: tracked by value. */
        RESULT
    }

    private static final String INSTALL_PREFIX = "OCX_INSTALL_";

    private static final Set<String> OWNED =
            names(PublicEnv.OCX_BINARY_PIN, PublicEnv.OCX_PROJECT, PublicEnv.OCX_NO_PROJECT);

    private static final Set<String> TRANSPORT =
            names(
                    PublicEnv.OCX_HOME,
                    PublicEnv.OCX_BLOB_DIR,
                    PublicEnv.OCX_BLOB_CACHE_DIR,
                    PublicEnv.OCX_INDEX,
                    PublicEnv.OCX_MIRRORS,
                    PublicEnv.OCX_DEFAULT_REGISTRY,
                    PublicEnv.OCX_INSECURE_REGISTRIES,
                    PublicEnv.OCX_EXTRA_CA_CERTS,
                    PublicEnv.OCX_SIGSTORE_TRUSTED_ROOT,
                    PublicEnv.OCX_NO_VERIFY,
                    PublicEnv.OCX_JOBS,
                    PublicEnv.OCX_REMOTE,
                    PublicEnv.OCX_OFFLINE,
                    PublicEnv.OCX_FROZEN,
                    PublicEnv.OCX_LOG_CONSOLE,
                    PublicEnv.OCX_LOG_LEVEL,
                    PublicEnv.OCX_QUIET,
                    PublicEnv.OCX_RECORDS_DIR,
                    PublicEnv.OCX_RECORDS_NAME,
                    PublicEnv.OCX_TELEMETRY,
                    PublicEnv.OCX_NO_UPDATE_CHECK,
                    PublicEnv.OCX_UPDATE_CHECK_INTERVAL,
                    PublicEnv.OCX_NO_CONSENT,
                    PublicEnv.OCX_CONSENT_NAMESPACES,
                    PublicEnv.OCX_CONSENT_PATHS,
                    PublicEnv.OCX_LAZY_MODE,
                    PublicEnv.OCX_TOOLCHAIN_PINNED,
                    PublicEnv.OCX_TOOLCHAIN_DIR,
                    PublicEnv.OCX_TOOLCHAIN_ACTIVATE,
                    PublicEnv.OCX_TOOLCHAIN_UPDATE,
                    PublicEnv.OCX_CEILING_PATH,
                    PublicEnv.OCX_NO_HOOK,
                    PublicEnv.OCX_NO_MODIFY_PATH,
                    PublicEnv.OCX_NO_COMPLETION,
                    PublicEnv.OCX_SELF_UPDATE,
                    PublicEnv.OCX_ANNOUNCE_GIT_USERNAME);

    private static final Set<EnvPattern> TRANSPORT_PATTERNS =
            Set.of(PublicEnv.OCX_AUTH_REGISTRY_TYPE, PublicEnv.OCX_AUTH_REGISTRY_USER);

    private SettingClasses() {}

    /**
     * Classifies a name, the ambient or the session one, as a string.
     *
     * @param name the variable name, a filled pattern name included
     * @return its class
     */
    public static Kind classify(String name) {
        if (PublicEnv.isSecret(name)) {
            return Kind.SECRET;
        }
        if (OWNED.contains(name)) {
            return Kind.OWNED;
        }
        if (TRANSPORT.contains(name)
                || name.startsWith(INSTALL_PREFIX)
                || TRANSPORT_PATTERNS.stream()
                        .anyMatch(p -> matchesPattern(p.getPattern(), name))) {
            return Kind.TRANSPORT;
        }
        if (name.equals(PublicEnv.OCX_PATCH_SNAPSHOT.getName())) {
            return Kind.RESULT_FILE;
        }
        return Kind.RESULT;
    }

    /**
     * Folds the case of an ambient variable name where the operating system does: on Windows the name is upper-cased,
     * elsewhere it stays as it is.
     *
     * @param name the variable name
     * @param caseInsensitive whether the operating system treats names without regard to case
     * @return the canonical name
     */
    static String foldCase(String name, boolean caseInsensitive) {
        return caseInsensitive ? name.toUpperCase(Locale.ROOT) : name;
    }

    // A pattern holds one {segment}: the name must carry the head and the tail around at least one
    // character.
    private static boolean matchesPattern(String pattern, String name) {
        int open = pattern.indexOf('{');
        int close = pattern.indexOf('}', open);
        String head = pattern.substring(0, open);
        String tail = pattern.substring(close + 1);
        return name.length() > head.length() + tail.length()
                && name.toUpperCase(Locale.ROOT).startsWith(head)
                && name.toUpperCase(Locale.ROOT).endsWith(tail);
    }

    private static Set<String> names(EnvName... names) {
        return Stream.of(names).map(EnvName::getName).collect(Collectors.toUnmodifiableSet());
    }
}
