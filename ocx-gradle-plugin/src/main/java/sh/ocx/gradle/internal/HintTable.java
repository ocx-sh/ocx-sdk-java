package sh.ocx.gradle.internal;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * Maps a failure of {@code ocx} to a hint line: the detail slug first, then the exit category. It
 * branches on the slug, the exit code and the category only, never on a message (SDK-ERR-01).
 */
public final class HintTable {
    private static final String LOCK_STALE =
            "ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit the lock.";
    private static final String LOCK_MISSING =
            "No ocx.lock. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit it.";
    private static final String COLD_STORE =
            "Not in the local ocx store. Run ./gradlew ocxPull once without --offline.";
    private static final String COLD_STORE_AD_HOC =
            "Not in the local ocx store. Run the tool once without --offline.";
    private static final String CHECK_BINARIES =
            " is not on the tool's PATH. Check executable and the binding's binaries.";
    private static final String CHECK_GROUPS = " Check ocx.groups or the launcher's groups.";
    private static final String REGISTRY =
            "Registry unreachable or credentials missing; check OCX_MIRRORS and OCX_AUTH_* in the"
                    + " environment.";
    private static final String PROJECT_LOCKED =
            "Another ocx holds the project lock. Re-run the build.";
    private static final String VERIFY = "ocx.lock is stale. Run ./gradlew ocxLock and commit it.";

    /** The exit code {@code ocxVerify} sees when the lock is stale. */
    private static final int PENDING_WORK = 88;

    private HintTable() {}

    /**
     * What a hint may name: the executable of the run and the bindings and groups of its launcher.
     *
     * @param executable the executable of the run, or null when the caller has none
     * @param bindings the bindings of the launcher; empty in package mode
     * @param groups the groups of the launcher; empty means the default group
     * @param adHoc whether the launcher runs one pinned package, which {@code ocxPull} does not pull
     */
    public record Subject(
            @Nullable String executable,
            List<String> bindings,
            List<String> groups,
            boolean adHoc) {
        /** A run the caller knows nothing about. */
        public static final Subject NONE = new Subject(null, List.of(), List.of(), false);
    }

    /**
     * Returns the hint of a failure. It never reads a message.
     *
     * @param slug the detail slug, or null
     * @param exitCode the exit code of {@code ocx}
     * @param category the exit category
     * @param offline whether Gradle runs with {@code --offline}
     * @return the hint line
     */
    public static String hint(
            @Nullable String slug, int exitCode, String category, boolean offline) {
        return hint(slug, exitCode, category, offline, Subject.NONE);
    }

    /**
     * Returns the hint of a failure and names the executable, the bindings and the groups where the hint speaks of
     * them. It never reads a message.
     *
     * @param slug the detail slug, or null
     * @param exitCode the exit code of {@code ocx}
     * @param category the exit category
     * @param offline whether Gradle runs with {@code --offline}
     * @param subject what the hint may name
     * @return the hint line
     */
    public static String hint(
            @Nullable String slug,
            int exitCode,
            String category,
            boolean offline,
            Subject subject) {
        String bySlug = bySlug(slug, offline, subject);
        if (bySlug != null) {
            return bySlug;
        }
        if (exitCode == PENDING_WORK) {
            return VERIFY;
        }
        return byCategory(category);
    }

    /**
     * Returns the message of an {@code OcxCommandException} in the three-line layout: the failure,
     * the hint, then the message of {@code ocx} verbatim.
     *
     * @param display the display name of the launcher
     * @param taskPath the path of the task
     * @param slug the detail slug, or null
     * @param exitCode the exit code of {@code ocx}
     * @param category the exit category
     * @param hint the hint line
     * @param ocxMessage the message of the error document, shown and never read
     * @return the message
     */
    public static String message(
            String display,
            String taskPath,
            @Nullable String slug,
            int exitCode,
            String category,
            String hint,
            String ocxMessage) {
        return "Could not run ocx tool '"
                + display
                + "' for task '"
                + taskPath
                + "': "
                + (slug == null ? "failed" : slug)
                + " (ocx exit "
                + exitCode
                + ", "
                + category
                + ").\n"
                + hint
                + "\nocx: "
                + ocxMessage;
    }

    private static @Nullable String bySlug(
            @Nullable String slug, boolean offline, Subject subject) {
        if (slug == null) {
            return null;
        }
        return switch (slug) {
            case "lock_stale" -> LOCK_STALE;
            case "lock_missing" -> LOCK_MISSING;
            case "package_not_found" -> offline ? coldStore(subject) : null;
            case "offline_mode", "offline_manifest_missing" -> coldStore(subject);
            case "command_not_found" -> commandNotFound(subject);
            case "binding_not_selected" -> bindingNotSelected(subject);
            case "registry_unreachable" -> REGISTRY;
            case "project_locked" -> PROJECT_LOCKED;
            default -> null;
        };
    }

    private static String coldStore(Subject subject) {
        return subject.adHoc() ? COLD_STORE_AD_HOC : COLD_STORE;
    }

    private static String commandNotFound(Subject subject) {
        String executable = subject.executable();
        return (executable == null || executable.isEmpty()
                        ? "The executable"
                        : "'" + executable + "'")
                + CHECK_BINARIES;
    }

    private static String bindingNotSelected(Subject subject) {
        String bindings = String.join(", ", subject.bindings());
        String groups = String.join(", ", subject.groups());
        String named =
                switch (subject.bindings().size()) {
                    case 0 -> "The binding";
                    case 1 -> "'" + bindings + "'";
                    default -> "One of the bindings '" + bindings + "'";
                };
        String where =
                subject.groups().isEmpty()
                        ? "the default group"
                        : (subject.groups().size() == 1 ? "group " : "groups ") + groups;
        return named + " is not in " + where + "." + CHECK_GROUPS;
    }

    private static String byCategory(String category) {
        return switch (category) {
            case "usage_error" ->
                    "ocx refused the command line. Check the launcher's arguments and the ocx"
                            + " version.";
            case "config_error" -> "ocx configuration is invalid or incomplete. Check ocx.toml.";
            case "data_error" ->
                    "ocx found malformed or unverifiable input. Check ocx.toml and ocx.lock.";
            case "auth_error", "unavailable" -> REGISTRY;
            case "permission_denied" ->
                    "ocx was refused for lack of permission or by a local policy.";
            case "not_found" -> "A package, tag or file ocx needs does not exist. Check the names.";
            case "temp_fail" -> "ocx failed for a transient reason. Re-run the build.";
            case "unsupported" -> "The registry or this ocx build does not support the operation.";
            case "io_error" -> "ocx could not read or write a file. Check the ocx home directory.";
            default -> "ocx failed. Run the build with --info to see its message.";
        };
    }
}
