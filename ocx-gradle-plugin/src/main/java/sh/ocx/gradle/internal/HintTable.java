package sh.ocx.gradle.internal;

import org.jspecify.annotations.Nullable;

/**
 * Maps a failure of {@code ocx} to a hint line: the detail slug first, then the exit category. It
 * branches on the slug, the exit code and the category only, never on a message (SDK-ERR-01).
 */
public final class HintTable {
    private static final String LOCK_STALE =
            "ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock and commit ocx.lock.";
    private static final String LOCK_MISSING = "No ocx.lock. Run ./gradlew ocxLock and commit it.";
    private static final String COLD_STORE =
            "Not in the local ocx store. Run ./gradlew ocxPull once without --offline.";
    private static final String COMMAND_NOT_FOUND =
            "'<cmd>' is not on the tool's PATH. Check executable and the binding's binaries.";
    private static final String BINDING_NOT_SELECTED =
            "'<binding>' is not in groups <groups>. Check ocx.groups or the launcher's groups.";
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
        String bySlug = bySlug(slug, offline);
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

    private static @Nullable String bySlug(@Nullable String slug, boolean offline) {
        if (slug == null) {
            return null;
        }
        return switch (slug) {
            case "lock_stale" -> LOCK_STALE;
            case "lock_missing" -> LOCK_MISSING;
            case "package_not_found" -> offline ? COLD_STORE : null;
            case "offline_mode", "offline_manifest_missing" -> COLD_STORE;
            case "command_not_found" -> COMMAND_NOT_FOUND;
            case "binding_not_selected" -> BINDING_NOT_SELECTED;
            case "registry_unreachable" -> REGISTRY;
            case "project_locked" -> PROJECT_LOCKED;
            default -> null;
        };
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
