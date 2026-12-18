package sh.ocx.gradle.internal;

import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.Ocx;

/** Builds the argv and the environment of a tool run and classifies its failure. */
// Stub: the bodies throw until the pipeline named in the message fills them.
@SuppressWarnings("DoNotCallSuggester")
public final class ExecRunner {
    private ExecRunner() {}

    /**
     * Runs the tool with both streams buffered, through {@code exec} or {@code package exec}. {@code capture} uses it.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param inputs the executable, arguments and variables
     * @return the streams and the exit value
     */
    public static BufferedRun buffered(Ocx client, OcxLauncherView launcher, ExecInputs inputs) {
        throw new UnsupportedOperationException("not implemented: P2");
    }

    /**
     * Runs the tool and streams its output to the streams of the spec. The service uses it.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param spec the settings of the run
     * @param token the token that cancels the child
     * @return the result
     */
    public static ExecResultValue streamed(
            Ocx client, OcxLauncherView launcher, DefaultExecSpec spec, CancelToken token) {
        throw new UnsupportedOperationException("not implemented: P2");
    }
}
