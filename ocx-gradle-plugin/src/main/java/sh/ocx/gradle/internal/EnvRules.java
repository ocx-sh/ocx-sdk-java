package sh.ocx.gradle.internal;

import java.util.Locale;
import java.util.Set;

/** The rules for the variables of a tool run, shared by the task, the service and the capture. */
public final class EnvRules {
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static final Set<String> WINDOWS_BASE =
            Set.of("TEMP", "TMP", "PATHEXT", "USERPROFILE", "ComSpec");

    private EnvRules() {}

    /**
     * Checks the name of a variable set with {@code environment}. A name that is empty or holds {@code =}, {@code :}
     * or a NUL is refused, because it changes the meaning of the {@code --env} token. A name that starts with
     * {@code OCX_} is refused, because {@code ocx} refuses it in {@code --env}. {@code PATH} is refused, because a
     * bare {@code --env PATH} replaces the composed {@code PATH} and drops every package directory. The names are
     * compared as the operating system compares them.
     *
     * @param name the variable name
     * @throws IllegalArgumentException when the name is refused
     */
    public static void checkEnvironmentName(String name) {
        checkEnvironmentName(name, WINDOWS);
    }

    static void checkEnvironmentName(String name, boolean caseInsensitive) {
        checkShape(name, "environment");
        checkNotOcx(name, "environment", caseInsensitive);
        if (isPath(name, caseInsensitive)) {
            throw new IllegalArgumentException(
                    "environment(\""
                            + name
                            + "\", ...) is refused: it replaces the composed PATH and drops every package"
                            + " directory. Use passEnvironment(\"PATH\") to append the daemon PATH after the composed one.");
        }
    }

    /**
     * Checks a name given to {@code passEnvironment}. A name that is empty or holds {@code =}, {@code :} or a NUL is
     * refused, and so is a name that starts with {@code OCX_}; {@code PATH} is allowed and appends the daemon
     * {@code PATH}. The names are compared as the operating system compares them.
     *
     * @param name the variable name
     * @throws IllegalArgumentException when the name is refused
     */
    public static void checkPassName(String name) {
        checkPassName(name, WINDOWS);
    }

    static void checkPassName(String name, boolean caseInsensitive) {
        checkShape(name, "passEnvironment");
        checkNotOcx(name, "passEnvironment", caseInsensitive);
    }

    /**
     * Tells whether a name is the {@code PATH} variable, as the operating system compares names.
     *
     * @param name the variable name
     * @param caseInsensitive whether the operating system treats names without regard to case
     * @return true for {@code PATH}, and for {@code Path} on Windows
     */
    static boolean isPath(String name, boolean caseInsensitive) {
        return SettingClasses.foldCase(name, caseInsensitive).equals("PATH");
    }

    /**
     * The variables a tool keeps on Windows under {@code --clean}, passed by name and never tracked.
     *
     * @return the names
     */
    public static Set<String> windowsBase() {
        return WINDOWS_BASE;
    }

    private static void checkShape(String name, String where) {
        if (name.isEmpty()
                || name.indexOf('=') >= 0
                || name.indexOf(':') >= 0
                || name.indexOf('\0') >= 0) {
            throw new IllegalArgumentException(
                    where
                            + " name '"
                            + name.replace("\0", "\\0")
                            + "' is refused: a name must not be empty or hold '=', ':' or a NUL, because it"
                            + " changes the meaning of the --env token.");
        }
    }

    private static void checkNotOcx(String name, String where, boolean caseInsensitive) {
        if (SettingClasses.foldCase(name, caseInsensitive).startsWith("OCX_")) {
            throw new IllegalArgumentException(
                    where
                            + " name '"
                            + name
                            + "' is refused: ocx owns every OCX_ name. Set it through ocx.session instead.");
        }
    }
}
