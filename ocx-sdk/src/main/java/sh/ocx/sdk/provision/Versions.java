package sh.ocx.sdk.provision;

import java.util.Comparator;
import org.jspecify.annotations.Nullable;

/**
 * Versions of the form {@code X.Y.Z[-pre][+build]}. Two versions have the same core when their numbers agree; a
 * pre-release and a build part are parsed and then ignored.
 */
final class Versions {
    /** The three numbers of a version. */
    record Core(long major, long minor, long patch) implements Comparable<Core> {
        @Override
        public int compareTo(Core other) {
            int byMajor = Long.compare(major, other.major);
            if (byMajor != 0) {
                return byMajor;
            }
            int byMinor = Long.compare(minor, other.minor);
            return byMinor != 0 ? byMinor : Long.compare(patch, other.patch);
        }
    }

    private Versions() {}

    /**
     * Parses the core of a version.
     *
     * @param version a version such as {@code 0.7.0-canary+x}
     * @return the core, or null when the text is no version
     */
    static @Nullable Core core(String version) {
        int plus = version.indexOf('+');
        String main = plus < 0 ? version : version.substring(0, plus);
        if (plus >= 0 && !identifiers(version.substring(plus + 1))) {
            return null;
        }
        int dash = main.indexOf('-');
        if (dash >= 0 && !identifiers(main.substring(dash + 1))) {
            return null;
        }
        String numbers = dash < 0 ? main : main.substring(0, dash);
        int firstDot = numbers.indexOf('.');
        int secondDot = firstDot < 0 ? -1 : numbers.indexOf('.', firstDot + 1);
        if (secondDot < 0 || numbers.indexOf('.', secondDot + 1) >= 0) {
            return null;
        }
        long major = number(numbers.substring(0, firstDot));
        long minor = number(numbers.substring(firstDot + 1, secondDot));
        long patch = number(numbers.substring(secondDot + 1));
        if (major < 0 || minor < 0 || patch < 0) {
            return null;
        }
        return new Core(major, minor, patch);
    }

    /** A number without a leading zero and of at most 18 digits, or -1. */
    private static long number(String text) {
        if (text.isEmpty() || text.length() > 18 || (text.length() > 1 && text.charAt(0) == '0')) {
            return -1;
        }
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) < '0' || text.charAt(i) > '9') {
                return -1;
            }
        }
        return Long.parseLong(text);
    }

    /** Dot-separated, non-empty identifiers of letters, digits and hyphens. */
    private static boolean identifiers(String text) {
        if (text.isEmpty()) {
            return false;
        }
        boolean emptyIdentifier = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '.') {
                if (emptyIdentifier) {
                    return false;
                }
                emptyIdentifier = true;
            } else if ((c >= '0' && c <= '9')
                    || (c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || c == '-') {
                emptyIdentifier = false;
            } else {
                return false;
            }
        }
        return !emptyIdentifier;
    }

    /**
     * Tells whether two versions have the same core.
     *
     * @param first one version
     * @param second the other version
     * @return true when both parse and their cores are equal
     */
    static boolean sameCore(String first, String second) {
        Core a = core(first);
        Core b = core(second);
        return a != null && a.equals(b);
    }

    /**
     * Tells whether a version is at least a minimum core.
     *
     * @param version the version to test
     * @param minimum the lowest acceptable core, {@code X.Y.Z}
     * @return true when both parse and the version's core is not below the minimum
     */
    static boolean atLeast(String version, String minimum) {
        Core a = core(version);
        Core b = core(minimum);
        return a != null && b != null && a.compareTo(b) >= 0;
    }

    /**
     * Orders directory names newest first: by core descending, then by the whole name descending. A name that is no version
     * sorts after every version.
     *
     * @return the comparator
     */
    static Comparator<String> newestFirst() {
        Comparator<@Nullable Core> byCore =
                Comparator.nullsLast(Comparator.<Core>naturalOrder().reversed());
        return Comparator.<String, @Nullable Core>comparing(Versions::core, byCore)
                .thenComparing(Comparator.<String>naturalOrder().reversed());
    }
}
