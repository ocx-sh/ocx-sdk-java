package sh.ocx.sdk.integration;

import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxException;

/**
 * Runs {@link Ocx#discover()} in a JVM whose environment {@link DiscoverCoverageTest} chose, and prints
 * {@code OK <binary>} or {@code <exception class> <message>}, because a running JVM cannot change its own environment.
 */
public final class DiscoverProbe {
    private DiscoverProbe() {}

    /**
     * Prints the outcome of one discovery.
     *
     * @param args unused
     */
    public static void main(String[] args) {
        try {
            System.out.println("OK " + Ocx.discover().getBinary());
        } catch (OcxException e) {
            System.out.println(e.getClass().getSimpleName() + " " + e.getMessage());
        }
    }
}
