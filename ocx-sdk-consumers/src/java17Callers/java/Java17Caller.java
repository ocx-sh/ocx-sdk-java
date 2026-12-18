import sh.ocx.sdk.Contract;

/** A caller on the Java 17 floor. */
public final class Java17Caller {
    private Java17Caller() {}

    /** Whether the contract knows the command. */
    public static boolean knowsExec() {
        return Contract.isKnownCommand("exec");
    }
}
