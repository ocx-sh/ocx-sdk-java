package sh.ocx.gradle.internal;

import java.util.Set;

/** The rules for the variables of a tool run, shared by the task, the service and the capture. */
public final class EnvRules {
    private static final Set<String> WINDOWS_BASE =
            Set.of("TEMP", "TMP", "PATHEXT", "USERPROFILE", "ComSpec");

    private EnvRules() {}

    /**
     * Checks the name of a variable set with {@code environment}. A name that starts with {@code OCX_} is refused,
     * because {@code ocx} refuses it in {@code --env}. {@code PATH} is refused, because a bare {@code --env PATH} replaces
     * the composed {@code PATH} and drops every package directory.
     *
     * @param name the variable name
     * @throws IllegalArgumentException when the name is refused
     */
    public static void checkEnvironmentName(String name) {
        checkNotOcx(name, "environment");
        if (name.equals("PATH")) {
            throw new IllegalArgumentException(
                    "environment(\"PATH\", ...) is refused: it replaces the composed PATH and drops every package"
                            + " directory. Use passEnvironment(\"PATH\") to append the daemon PATH after the composed one.");
        }
    }

    /**
     * Checks a name given to {@code passEnvironment}. A name that starts with {@code OCX_} is refused; {@code PATH} is
     * allowed and appends the daemon {@code PATH}.
     *
     * @param name the variable name
     * @throws IllegalArgumentException when the name is refused
     */
    public static void checkPassName(String name) {
        checkNotOcx(name, "passEnvironment");
    }

    /**
     * The variables a tool keeps on Windows under {@code --clean}, passed by name and never tracked.
     *
     * @return the names
     */
    public static Set<String> windowsBase() {
        return WINDOWS_BASE;
    }

    private static void checkNotOcx(String name, String where) {
        if (name.startsWith("OCX_")) {
            throw new IllegalArgumentException(
                    where
                            + " name '"
                            + name
                            + "' is refused: ocx owns every OCX_ name. Set it through ocx.session instead.");
        }
    }
}
