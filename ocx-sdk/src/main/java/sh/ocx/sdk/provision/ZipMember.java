package sh.ocx.sdk.provision;

import java.nio.file.Path;
import java.util.Set;

/** The reader of the one {@code ocx.exe} member of a {@code .zip} archive (design 7.3). */
final class ZipMember {
    private ZipMember() {}

    /**
     * Copies the single accepted regular-file member to a fixed destination. No entry name is joined to a path.
     *
     * @param archive the archive file
     * @param out the file to create with {@code CREATE_NEW}; nothing is left behind on failure
     * @param acceptedNames the member names that count
     * @throws OcxProvisionException kinds {@code ARCHIVE} and {@code TOO_LARGE}
     */
    static void extract(Path archive, Path out, Set<String> acceptedNames) {
        String pipeline = "P4";
        throw Provision.notImplemented(pipeline);
    }
}
