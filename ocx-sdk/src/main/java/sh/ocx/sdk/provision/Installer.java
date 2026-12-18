package sh.ocx.sdk.provision;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;

/** The download pipeline of design 6: manifest, archive, extraction, seal, smoke test, one atomic placement. */
final class Installer {
    /** The file system moves of the placement step, replaceable so every OS is driven on one host. */
    interface Moves {
        /**
         * Returns the moves on the real file system.
         *
         * @return the moves
         */
        static Moves real() {
            String pipeline = "P8";
            throw Provision.notImplemented(pipeline);
        }

        /**
         * Moves a directory with {@code ATOMIC_MOVE}.
         *
         * @param source the staged directory
         * @param target the entry path
         * @throws IOException when the move fails
         */
        void atomicMove(Path source, Path target) throws IOException;

        /**
         * Renames a file in place.
         *
         * @param from the old name
         * @param to the new name
         * @throws IOException when the rename fails
         */
        void rename(Path from, Path to) throws IOException;

        /**
         * Deletes a file.
         *
         * @param path the file
         * @throws IOException when the delete fails
         */
        void delete(Path path) throws IOException;
    }

    /** The waits of the placement retry, replaceable so no test sleeps. */
    interface Waits {
        /**
         * Returns the real wait.
         *
         * @return the waits
         */
        static Waits real() {
            String pipeline = "P8";
            throw Provision.notImplemented(pipeline);
        }

        /**
         * Waits for the given time.
         *
         * @param delay how long
         * @throws InterruptedException when interrupted
         */
        void sleep(Duration delay) throws InterruptedException;
    }

    Installer(Resolved resolved, Smoke smoke, Moves moves, Waits waits) {
        String pipeline = "P8";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Runs the sweep of step 5 when the cache is trusted; any failure is ignored.
     */
    void sweepIfTrusted() {
        String pipeline = "P8";
        throw Provision.notImplemented(pipeline);
    }

    /**
     * Downloads and installs the wanted version, or reuses the entry built from the same archive digest.
     *
     * @return the installed binary
     * @throws OcxProvisionException every kind except {@code NOT_FOUND} and {@code PIN_REJECTED}
     */
    Found download() {
        String pipeline = "P8";
        throw Provision.notImplemented(pipeline);
    }
}
