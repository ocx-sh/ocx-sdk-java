package sh.ocx.sdk.provision;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

/**
 * A child JVM of {@code CacheTest.identityIgnoresUserNameProperty}: creates the cache under the root in its first
 * argument, places one entry, reads it back through {@code openForRead} and prints {@code OK <versions>}.
 */
final class CacheChildMain {
    private CacheChildMain() {}

    public static void main(String[] args) throws IOException {
        Path root = Path.of(args[0]);
        CallerIdentity id = CallerIdentity.current();
        Cache cache = Cache.openForWrite(root, id);
        Targets targets = Cache.hostTargets();
        if (targets == null) {
            throw new IllegalStateException("no release target for this platform");
        }
        cache.createVersionDir("0.7.0");
        Path entry = cache.entry("0.7.0", targets.cacheTarget());
        Files.createDirectory(
                entry,
                PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        Files.writeString(entry.resolve(targets.binaryName()), "binary", StandardCharsets.UTF_8);
        Cache read = Cache.openForRead(root, id);
        if (read == null) {
            throw new IllegalStateException("the cache just created was not trusted");
        }
        List<String> versions = read.trustedVersions();
        System.out.println("OK " + String.join(",", versions));
        System.exit(versions.equals(List.of("0.7.0")) ? 0 : 4);
    }
}
