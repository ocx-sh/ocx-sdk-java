package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxToolException;

/** The hint of a failure of ocx, and the shape of the two failure exceptions. */
class HintTableTest {
    private static final String LOCK_STALE =
            "ocx.toml changed since ocx.lock was written. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit the lock.";
    private static final String LOCK_MISSING =
            "No ocx.lock. Run ./gradlew ocxLock, or ocx lock --project <file> for a launcher with its own projectFile, and commit it.";
    private static final String COLD_STORE =
            "Not in the local ocx store. Run ./gradlew ocxPull once without --offline.";
    private static final String COMMAND_NOT_FOUND =
            "'jqq' is not on the tool's PATH. Check executable and the binding's binaries.";
    private static final String BINDING_NOT_SELECTED =
            "One of the bindings 'jq, yq' is not in groups ci, lint. Check ocx.groups or the launcher's groups.";
    private static final HintTable.Subject PROJECT =
            new HintTable.Subject("jqq", List.of("jq", "yq"), List.of("ci", "lint"), false);
    private static final String REGISTRY =
            "Registry unreachable or credentials missing; check OCX_MIRRORS and OCX_AUTH_* in the"
                    + " environment.";
    private static final String PROJECT_LOCKED =
            "Another ocx holds the project lock. Re-run the build.";
    private static final String VERIFY = "ocx.lock is stale. Run ./gradlew ocxLock and commit it.";

    @Test
    void slugThenCategory() {
        assertEquals(LOCK_STALE, HintTable.hint("lock_stale", 65, "data_error", false));
        assertEquals(LOCK_MISSING, HintTable.hint("lock_missing", 78, "config_error", false));
        assertEquals(COLD_STORE, HintTable.hint("package_not_found", 79, "not_found", true));
        assertEquals(COLD_STORE, HintTable.hint("offline_mode", 81, "permission_denied", false));
        assertEquals(
                COLD_STORE,
                HintTable.hint("offline_manifest_missing", 81, "permission_denied", false));
        assertEquals(
                COMMAND_NOT_FOUND,
                HintTable.hint("command_not_found", 65, "data_error", false, PROJECT));
        assertEquals(
                BINDING_NOT_SELECTED,
                HintTable.hint("binding_not_selected", 64, "usage_error", false, PROJECT));
        assertEquals(REGISTRY, HintTable.hint("registry_unreachable", 69, "unavailable", false));
        assertEquals(REGISTRY, HintTable.hint(null, 80, "auth_error", false));
        assertEquals(PROJECT_LOCKED, HintTable.hint("project_locked", 75, "temp_fail", false));
        assertEquals(VERIFY, HintTable.hint(null, 88, "internal", false));
    }

    @Test
    void aSlugWinsOverTheCategory() {
        // lock_stale carries exit 65 (data_error); the data_error hint must not appear.
        assertNotEquals(
                HintTable.hint(null, 65, "data_error", false),
                HintTable.hint("lock_stale", 65, "data_error", false));
        // A slug wins over exit 88 as well.
        assertEquals(LOCK_MISSING, HintTable.hint("lock_missing", 88, "internal", false));
    }

    @Test
    void packageNotFoundOnlineIsThePlainNotFoundHint() {
        String online = HintTable.hint("package_not_found", 79, "not_found", false);

        assertEquals(HintTable.hint(null, 79, "not_found", false), online);
        assertFalse(online.contains("ocxPull"), online);
    }

    @Test
    void anUnknownSlugYieldsTheHintOfTheExitCategory() {
        assertEquals(
                HintTable.hint(null, 80, "auth_error", false),
                HintTable.hint("a_slug_from_the_future", 80, "auth_error", false));
        assertEquals(
                HintTable.hint(null, 64, "usage_error", false),
                HintTable.hint("a_slug_from_the_future", 64, "usage_error", false));
    }

    @Test
    void aNullSlugYieldsTheCategoryHint() {
        assertEquals(REGISTRY, HintTable.hint(null, 69, "unavailable", false));
        assertEquals(
                "ocx failed for a transient reason. Re-run the build.",
                HintTable.hint(null, 75, "temp_fail", false));
    }

    @Test
    void everyKnownCategoryHasAHintOfItsOwn() {
        List<String> categories =
                List.of(
                        "usage_error",
                        "config_error",
                        "data_error",
                        "auth_error",
                        "permission_denied",
                        "not_found",
                        "unavailable",
                        "temp_fail",
                        "unsupported",
                        "io_error");
        String generic = HintTable.hint(null, 1, "a_category_from_the_future", false);
        Set<String> seen = new HashSet<>();

        for (String category : categories) {
            String hint = HintTable.hint(null, 1, category, false);
            assertNotEquals(generic, hint, category + " has only the generic hint");
            // auth_error and unavailable share the registry hint on purpose.
            if (!category.equals("unavailable")) {
                assertTrue(seen.add(hint), category + " repeats the hint of another category");
            }
        }
    }

    @Test
    void theCommandAndBindingHintsNameTheRealValues() {
        String command = HintTable.hint("command_not_found", 65, "data_error", false, PROJECT);
        String binding = HintTable.hint("binding_not_selected", 64, "usage_error", false, PROJECT);

        assertTrue(command.startsWith("'jqq' "), command);
        assertTrue(
                binding.contains("One of the bindings 'jq, yq'")
                        && binding.contains("groups ci, lint"),
                binding);
        for (String text : List.of(command, binding)) {
            assertFalse(text.contains("<"), "an unfilled placeholder in: " + text);
        }
    }

    @Test
    void aCallerWithNoSubjectGetsAHintWithoutPlaceholders() {
        String command = HintTable.hint("command_not_found", 65, "data_error", false);
        String binding = HintTable.hint("binding_not_selected", 64, "usage_error", false);

        assertFalse(command.contains("<") || command.contains("''"), command);
        assertFalse(binding.contains("<") || binding.contains("''"), binding);
    }

    @Test
    void aSingleGroupAndTheDefaultGroupAreNamedInTheirOwnWords() {
        HintTable.Subject one = new HintTable.Subject("jq", List.of("jq"), List.of("ci"), false);
        HintTable.Subject none = new HintTable.Subject("jq", List.of("jq"), List.of(), false);

        assertTrue(
                HintTable.hint("binding_not_selected", 64, "usage_error", false, one)
                        .startsWith("'jq' is not in group ci."));
        assertTrue(
                HintTable.hint("binding_not_selected", 64, "usage_error", false, none)
                        .startsWith("'jq' is not in the default group."));
    }

    @Test
    void anAdHocLauncherIsNotToldToRunOcxPull() {
        HintTable.Subject adHoc = new HintTable.Subject("jq", List.of(), List.of(), true);

        String cold = HintTable.hint("offline_mode", 81, "permission_denied", false, adHoc);

        assertFalse(cold.contains("ocxPull"), cold);
        assertTrue(cold.contains("--offline"), cold);
        assertEquals(
                COLD_STORE,
                HintTable.hint("offline_mode", 81, "permission_denied", false, PROJECT));
    }

    @Test
    void anUnknownExitCodeAndCategoryStillYieldAHint() {
        String hint =
                HintTable.hint("a_slug_from_the_future", 199, "a_category_from_the_future", false);

        assertFalse(hint.isBlank());
        assertEquals(hint, HintTable.hint(null, 199, "a_category_from_the_future", false));
    }

    @Test
    void theMessageHasThreeLines() {
        String hint = HintTable.hint("lock_stale", 65, "data_error", false);
        String message =
                HintTable.message(
                        "jq",
                        ":pretty",
                        "lock_stale",
                        65,
                        "data_error",
                        hint,
                        "ocx.lock is out of date");

        assertEquals(
                "Could not run ocx tool 'jq' for task ':pretty': lock_stale (ocx exit 65,"
                        + " data_error).\n"
                        + LOCK_STALE
                        + "\nocx: ocx.lock is out of date",
                message);
    }

    @Test
    void theCommandExceptionKeepsTheLibraryExceptionAsCause() throws Exception {
        RuntimeException library = new RuntimeException("library");
        OcxCommandException exception =
                new OcxCommandException(
                        "text", library, "exec", 65, "lock_stale", "data_error", false);

        assertSame(library, exception.getCause());
        assertEquals("exec", exception.getCommand());
        assertEquals(65, exception.getExitCode());
        assertEquals("lock_stale", exception.getDetail());
        assertEquals("data_error", exception.getCategory());
        assertFalse(exception.isRetryable());

        OcxCommandException copy = roundTrip(exception);
        assertEquals("text", copy.getMessage());
        assertEquals("exec", copy.getCommand());
        assertEquals(65, copy.getExitCode());
        assertEquals("lock_stale", copy.getDetail());
        assertEquals("data_error", copy.getCategory());
        Throwable cause = copy.getCause();
        assertNotNull(cause);
        assertEquals("library", cause.getMessage());
    }

    @Test
    void aSetupFailureCarriesNoCommandAndExitMinusOne() throws Exception {
        OcxCommandException exception =
                roundTrip(
                        new OcxCommandException(
                                "No ocx found.", null, null, -1, null, null, false));

        assertNull(exception.getCommand());
        assertEquals(-1, exception.getExitCode());
        assertNull(exception.getDetail());
        assertNull(exception.getCategory());
        assertNull(exception.getCause());
    }

    @Test
    void theToolExceptionSurvivesSerialization() throws Exception {
        OcxToolException copy =
                roundTrip(new OcxToolException("failed with 3", 3, "jq", "jq (ocx)"));

        assertEquals("failed with 3", copy.getMessage());
        assertEquals(3, copy.getExitValue());
        assertEquals("jq", copy.getExecutable());
        assertEquals("jq (ocx)", copy.getToolDisplayName());
    }

    @SuppressWarnings("unchecked")
    private static <T> T roundTrip(T value) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(value);
        }
        try (ObjectInputStream in =
                new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (T) in.readObject();
        }
    }
}
