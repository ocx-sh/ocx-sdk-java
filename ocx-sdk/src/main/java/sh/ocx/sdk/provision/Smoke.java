package sh.ocx.sdk.provision;

import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.types.ContractVersions;

/**
 * The acceptance of one binary: the handshake, the version and the full contract match (design 5.2). The class is not
 * final, so a test substitutes an acceptance that needs no binary.
 */
class Smoke {
    /** What a candidate must satisfy besides the contract match. */
    record Requirement(@Nullable String exactVersion, @Nullable String minVersion) {
        /** A requirement that demands nothing beyond the contract match. */
        static Requirement none() {
            return new Requirement(null, null);
        }
    }

    /**
     * Runs the handshake of a binary, with the busy retry, and checks it.
     *
     * @param binary the candidate
     * @param requirement the version it must satisfy
     * @param source where the candidate came from
     * @return the accepted binary with its client
     * @throws OcxProvisionException kind {@code INCOMPATIBLE} whose cause is the generated refusal, when there is one
     */
    Found accept(Path binary, Requirement requirement, Source source) {
        String pipeline = "P7";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Compares what a binary reported with what this SDK was generated against.
     *
     * @param version the version the binary reported
     * @param contract the contract versions the binary reported
     * @param requirement the version requirement
     * @return one text per mismatch; empty when the binary is acceptable
     */
    static List<String> judge(String version, ContractVersions contract, Requirement requirement) {
        String pipeline = "P7";
        throw Provision.notImplemented(pipeline);
    }
}
