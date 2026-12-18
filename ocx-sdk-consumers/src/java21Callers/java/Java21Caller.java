import sh.ocx.sdk.Contract;

/** A caller that uses language features of Java 21: a record pattern in a pattern switch. */
public final class Java21Caller {
    private Java21Caller() {}

    /** A command and whether the contract marks it as mutating. */
    public record Probe(String command, boolean mutating) {}

    /** Probes a command against the contract. */
    public static Probe probe(String command) {
        return new Probe(command, Contract.isMutating(command));
    }

    /** Names what a probe found. */
    public static String describe(Object probe) {
        return switch (probe) {
            case Probe(var command, var mutating) when mutating -> command + " mutates";
            case Probe(var command, var mutating) -> command + " reads";
            default -> "unknown";
        };
    }
}
