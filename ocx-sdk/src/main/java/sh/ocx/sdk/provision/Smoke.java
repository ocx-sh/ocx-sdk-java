package sh.ocx.sdk.provision;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.Handshake;
import sh.ocx.sdk.Limits;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxExitedException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.OcxSpawnException;
import sh.ocx.sdk.OcxTimedOutException;
import sh.ocx.sdk.OcxUnsupportedException;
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

    private static final int ATTEMPTS = 5;
    private static final Duration BUSY_WAIT = Duration.ofMillis(50);
    private static final Duration HANDSHAKE_TIMEOUT = Duration.ofSeconds(30);
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");

    private final Fetch.Waits waits;
    private final Duration timeout;

    /** An acceptance that waits for real between the attempts of the busy retry. */
    Smoke() {
        this(delay -> Thread.sleep(delay.toMillis()));
    }

    /**
     * An acceptance with its own wait, so a test sleeps never.
     *
     * @param waits the wait between two attempts
     */
    Smoke(Fetch.Waits waits) {
        this(waits, HANDSHAKE_TIMEOUT);
    }

    /**
     * An acceptance with its own wait and its own bound on one handshake call.
     *
     * @param waits the wait between two attempts
     * @param timeout how long one handshake call may run before the candidate is refused
     */
    Smoke(Fetch.Waits waits, Duration timeout) {
        this.waits = waits;
        this.timeout = timeout;
    }

    /**
     * Runs the handshake of a binary, with the busy retry, and checks it.
     *
     * @param binary the candidate
     * @param requirement the version it must satisfy
     * @param source where the candidate came from
     * @return the accepted binary with its client
     * @throws OcxProvisionException kind {@code INCOMPATIBLE} whose cause is the generated refusal, when there is one;
     *     a handshake that outlasts the bound is refused that way too, with the timeout as its cause
     */
    Found accept(Path binary, Requirement requirement, Source source) {
        Path name = binary.getFileName();
        String lower = name == null ? "" : name.toString().toLowerCase(Locale.ROOT);
        if (lower.endsWith(".bat") || lower.endsWith(".cmd")) {
            throw OcxProvisionException.incompatible(binary, "a batch file is never run", null);
        }
        Ocx ocx;
        Handshake handshake;
        try {
            ocx = Ocx.of(binary);
            // The copy shares its handshake answer with ocx, but only the copy carries the time
            // bound.
            handshake = handshake(ocx.withLimits(Limits.defaults().withTimeout(timeout)));
        } catch (OcxException e) {
            throw OcxProvisionException.incompatible(binary, reason(e), e);
        }
        List<String> mismatches =
                judge(handshake.getVersion(), handshake.getContract(), requirement);
        if (!mismatches.isEmpty()) {
            throw OcxProvisionException.incompatible(binary, String.join("; ", mismatches), null);
        }
        return new Found(ocx.getBinary(), handshake.getVersion(), source, ocx, null);
    }

    private Handshake handshake(Ocx ocx) {
        for (int attempt = 1; ; attempt++) {
            try {
                return ocx.handshake();
            } catch (OcxSpawnException e) {
                if (WINDOWS || !(e.getCause() instanceof IOException) || attempt >= ATTEMPTS) {
                    throw e;
                }
                try {
                    waits.sleep(BUSY_WAIT);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    /** The reason of a refusal, from the typed getters and never from the message. */
    private static String reason(OcxException e) {
        if (e instanceof OcxUnsupportedException unsupported) {
            return "version "
                    + unsupported.getFound()
                    + " is below the minimum "
                    + unsupported.getMinimum();
        }
        if (e instanceof OcxContractMismatchException mismatch) {
            return mismatch.getSubject()
                    + " has version "
                    + mismatch.getFound()
                    + ", expected "
                    + mismatch.getExpected();
        }
        if (e instanceof OcxTimedOutException timedOut) {
            return "did not answer the handshake within "
                    + timedOut.getTimeout().toMillis()
                    + " ms";
        }
        if (e instanceof OcxFailedException failed) {
            return "exited with code " + failed.getExitCode().getValue();
        }
        if (e instanceof OcxExitedException exited) {
            return exited.getStatus() == null
                    ? "ended without an exit code"
                    : "exited with code " + exited.getStatus();
        }
        if (e instanceof OcxSpawnException) {
            return "could not be started";
        }
        return e.getClass().getSimpleName();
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
        List<String> found = new ArrayList<>();
        Versions.Core core = Versions.core(version);
        String exact = requirement.exactVersion();
        String minimum = requirement.minVersion();
        if (core == null) {
            found.add("the version \"" + version + "\" is not a version");
        } else {
            if (exact != null) {
                if (exact.equals("latest") || exact.equals("latest-next")) {
                    found.add("a channel is resolved only by a download");
                } else if (!Versions.sameCore(version, exact)) {
                    found.add("version " + version + " is not " + exact);
                }
            }
            if (minimum != null && !Versions.atLeast(version, minimum)) {
                found.add("version " + version + " is below the minimum " + minimum);
            }
        }
        if (contract.getErrors() == null
                || (long) Contract.errorsVersion() != contract.getErrors()) {
            found.add(
                    "errors version "
                            + contract.getErrors()
                            + ", expected "
                            + Contract.errorsVersion());
        }
        for (String command : Contract.commands()) {
            compare(
                    "command " + command,
                    contract.getCommands(),
                    command,
                    Contract.commandVersion(command),
                    found);
        }
        for (String root : Contract.reports()) {
            compare(
                    "report " + root,
                    contract.getReports(),
                    root,
                    Contract.reportVersion(root),
                    found);
        }
        return found;
    }

    private static void compare(
            String label,
            Map<String, Long> reported,
            String key,
            int expected,
            List<String> found) {
        Long actual = reported.get(key);
        if (actual == null || actual != (long) expected) {
            found.add(
                    label
                            + " version "
                            + (actual == null ? "missing" : actual)
                            + ", expected "
                            + expected);
        }
    }
}
