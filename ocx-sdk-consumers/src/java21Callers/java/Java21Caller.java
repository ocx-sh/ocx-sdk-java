import sh.ocx.sdk.types.EntrySource;
import sh.ocx.sdk.types.ErrorCategory;
import sh.ocx.sdk.types.ErrorDetail;

/**
 * A caller that switches over an open union and an open enum as the guide shows: a pattern switch with a
 * <code>default</code> arm, because a later contract can add an arm or a value.
 */
public final class Java21Caller {
    private Java21Caller() {}

    /** Names where an environment entry came from. */
    public static String describe(EntrySource source) {
        return switch (source) {
            case EntrySource.Package p -> "package";
            case EntrySource.Patch patch ->
                    "patch " + patch.getRule() + " from " + patch.getCompanion();
            default -> "other " + source.getType();
        };
    }

    /** Names a category: a switch over the wire value, with the known constants as the guide lists them. */
    public static String describe(ErrorCategory category) {
        return switch (category.getValue()) {
            case "not_found" -> "missing";
            case "temp_fail" -> "again later";
            default ->
                    category.isKnown()
                            ? "known " + category.getValue()
                            : "unknown " + category.getValue();
        };
    }

    /** Names a detail with an {@code if} chain over constants, then the fallback. */
    public static String describe(ErrorDetail detail) {
        if (ErrorDetail.ACTIVATION_FAILED.equals(detail)) {
            return "activation";
        }
        return detail.isKnown() ? detail.getValue() : "unknown " + detail.getValue();
    }
}
