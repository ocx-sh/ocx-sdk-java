package sh.ocx.sdk.session;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.StringJoiner;
import sh.ocx.sdk.EnvName;
import sh.ocx.sdk.Ocx;

/**
 * An ordered list of environment pairs for the children of an {@link Ocx}. Immutable and thread-safe; every wither returns
 * a new session and leaves the receiver unchanged.
 *
 * <p>Names come only from the generated {@code PublicEnv} constants or {@code EnvPattern.fill(segment)}, so a typo is a
 * compile error and no name outside the contract's public environment can be written. Values pass through unparsed: the
 * session never reads, trims, validates or converts a value. The generated {@code Ocx.withEnv} checks each pair (NUL,
 * encodability) when {@link #applyTo} runs.
 */
public final class Session {
    private static final Session EMPTY = new Session(List.of());

    /** One pair; {@code redact} is true when the value never appears in a rendering. */
    private record Pair(String name, String value, boolean secret, boolean redact) {}

    private final List<Pair> pairs;

    private Session(List<Pair> pairs) {
        this.pairs = pairs;
    }

    /**
     * Returns a session with no pair.
     *
     * @return the empty session
     */
    public static Session empty() {
        return EMPTY;
    }

    /**
     * Appends one pair. {@code toString} still redacts the value when {@code name.isSecret()} holds.
     *
     * @param name the generated name of the variable
     * @param value the value, passed through unchanged
     * @return a new session that ends with the pair
     * @throws NullPointerException when {@code name} or {@code value} is null; to remove a variable use
     *     {@code Ocx.withoutEnv}
     */
    public Session withVar(EnvName name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        return append(new Pair(name.getName(), value, false, name.isSecret()));
    }

    /**
     * Appends one pair whose value is always redacted, in this session and in the client it is applied to.
     *
     * @param name the generated name of the variable
     * @param value the value, passed through unchanged
     * @return a new session that ends with the pair
     * @throws NullPointerException when {@code name} or {@code value} is null; to remove a variable use
     *     {@code Ocx.withoutEnv}
     */
    public Session withSecret(EnvName name, String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        return append(new Pair(name.getName(), value, true, true));
    }

    private Session append(Pair pair) {
        List<Pair> copy = new ArrayList<>(pairs.size() + 1);
        copy.addAll(pairs);
        copy.add(pair);
        return new Session(List.copyOf(copy));
    }

    /**
     * Returns {@code ocx} with every pair applied in insertion order: {@code withSecretEnv} for a pair this session
     * redacts (written by {@link #withSecret} or under a secret name), {@code withEnv} for every other pair. A name written twice keeps the last value, because the generated
     * client replaces a caller pair of the same name.
     *
     * @param ocx the client to configure
     * @return a client that carries the pairs
     * @throws sh.ocx.sdk.OcxInvalidArgumentException from the generated client, for a value it refuses
     */
    public Ocx applyTo(Ocx ocx) {
        Objects.requireNonNull(ocx, "ocx");
        Ocx result = ocx;
        for (Pair pair : pairs) {
            result =
                    pair.redact()
                            ? result.withSecretEnv(pair.name(), pair.value())
                            : result.withEnv(pair.name(), pair.value());
        }
        return result;
    }

    /**
     * Renders the pairs as {@code [NAME=value, SECRET=<redacted>]}; the value of a secret pair or a secret name never
     * appears.
     *
     * @return the rendering
     */
    @Override
    public String toString() {
        StringJoiner joined = new StringJoiner(", ", "[", "]");
        for (Pair pair : pairs) {
            joined.add(pair.name() + "=" + (pair.redact() ? "<redacted>" : pair.value()));
        }
        return joined.toString();
    }
}
