package sh.ocx.sdk.provision;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

/**
 * The one reader of the process environment in the hand-written layer. It copies only the names of its allowlist at the
 * moment of the call and answers nothing else: asking for an unlisted name is a programming error. On Windows a name is
 * looked up ignoring letter case, as the process environment is.
 */
final class ProvisionEnvironment {
    /** The honoured environment names: the knobs of the vendored knob files whose class is honoured and that are variables. */
    static final Set<String> NAMES =
            Set.of(
                    "OCX_INSTALL_VERSION",
                    "OCX_INSTALL_DIST_URL",
                    "OCX_INSTALL_MIRROR_URL",
                    "OCX_INSTALL_CA_BUNDLE",
                    "OCX_INSTALL_FORCE",
                    "OCX_EXTRA_CA_CERTS",
                    "OCX_BINARY_PIN",
                    "PATH",
                    "Path",
                    "XDG_CACHE_HOME",
                    "HOME",
                    "LOCALAPPDATA",
                    "HTTPS_PROXY",
                    "https_proxy",
                    "ALL_PROXY",
                    "all_proxy",
                    "NO_PROXY",
                    "no_proxy");

    private final Map<String, String> values;

    private ProvisionEnvironment(Map<String, String> values) {
        this.values = values;
    }

    /**
     * Takes the snapshot of the options: the caller's map, or the process environment at this moment.
     *
     * @param options the options that may carry a caller map and a platform name
     * @return the snapshot
     */
    static ProvisionEnvironment snapshot(ProvisionOptions options) {
        Map<String, String> source = options.environment();
        return of(
                source != null ? source : System.getenv(), options.osName().startsWith("Windows"));
    }

    /**
     * Builds a snapshot from a map, keeping only the allowlisted names.
     *
     * @param source the variables to read from
     * @param windows true when names compare ignoring letter case
     * @return the snapshot
     */
    static ProvisionEnvironment of(Map<String, String> source, boolean windows) {
        Map<String, String> copy =
                windows ? new TreeMap<>(String.CASE_INSENSITIVE_ORDER) : new HashMap<>();
        for (Map.Entry<String, String> entry : source.entrySet()) {
            if (isListed(entry.getKey(), windows)) {
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        return new ProvisionEnvironment(copy);
    }

    private static boolean isListed(String name, boolean windows) {
        if (!windows) {
            return NAMES.contains(name);
        }
        for (String listed : NAMES) {
            if (sameIgnoringCase(listed, name)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Compares two texts ignoring the case of ASCII letters, with no locale or Unicode mapping.
     *
     * @param first one text
     * @param second the other text
     * @return true when both have the same length and equal letters apart from ASCII case
     */
    static boolean sameIgnoringCase(String first, String second) {
        return first.length() == second.length() && startsWithIgnoringCase(first, second);
    }

    /**
     * Tells whether a text starts with a prefix, ignoring the case of ASCII letters.
     *
     * @param text the text
     * @param prefix the prefix
     * @return true when the text starts with the prefix apart from ASCII case
     */
    static boolean startsWithIgnoringCase(String text, String prefix) {
        if (text.length() < prefix.length()) {
            return false;
        }
        for (int i = 0; i < prefix.length(); i++) {
            if (fold(text.charAt(i)) != fold(prefix.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static char fold(char c) {
        return c >= 'A' && c <= 'Z' ? (char) (c + ('a' - 'A')) : c;
    }

    /**
     * Returns the value of a variable as the environment holds it.
     *
     * @param name an allowlisted name
     * @return the value, possibly empty, or null when the variable is absent
     * @throws IllegalArgumentException when the name is not on the allowlist
     */
    @Nullable String get(String name) {
        if (!NAMES.contains(name)) {
            throw new IllegalArgumentException("not a variable this layer reads: " + name);
        }
        return values.get(name);
    }

    /**
     * Returns the value of a variable, treating an empty value as unset.
     *
     * @param name an allowlisted name
     * @return the value, or null when the variable is absent or empty
     * @throws IllegalArgumentException when the name is not on the allowlist
     */
    @Nullable String value(String name) {
        String value = get(name);
        return value == null || value.isEmpty() ? null : value;
    }
}
