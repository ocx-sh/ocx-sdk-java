package sh.ocx.sdk.provision;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Discovery of an acceptable {@code ocx} binary: explicit binary, pin, {@code PATH}, then the cache (design 5). */
final class Discovery {
    private Discovery() {}

    /**
     * Adopts the first acceptable candidate, read-only and offline.
     *
     * @param resolved the resolved options
     * @param smoke the acceptance of one candidate
     * @return the accepted binary
     * @throws OcxProvisionException {@code PIN_REJECTED} or {@code NOT_FOUND}
     */
    static Found discover(Resolved resolved, Smoke smoke) {
        Smoke.Requirement requirement =
                new Smoke.Requirement(resolved.version(), resolved.minVersion());
        Path explicit = resolved.binary();
        if (explicit != null) {
            return decisive(explicit, requirement, Source.EXPLICIT, smoke);
        }
        String pin = resolved.pin();
        if (pin != null) {
            Path path;
            try {
                path = Path.of(pin);
            } catch (InvalidPathException unusable) {
                throw OcxProvisionException.pinRejected(
                        Path.of("OCX_BINARY_PIN"), "the value is not a path", unusable);
            }
            if (!path.isAbsolute()) {
                throw OcxProvisionException.pinRejected(
                        path, "OCX_BINARY_PIN must be an absolute path", null);
            }
            return decisive(path, requirement, Source.PIN, smoke);
        }
        List<Rejection> rejected = new ArrayList<>();
        boolean windows = resolved.options().osName().startsWith("Windows");
        for (Path candidate : pathCandidates(resolved, windows)) {
            Found found = tryOne(candidate, requirement, Source.PATH, smoke, rejected);
            if (found != null) {
                return found;
            }
        }
        for (Path candidate : cacheCandidates(resolved)) {
            Found found = tryOne(candidate, requirement, Source.CACHE, smoke, rejected);
            if (found != null) {
                return found;
            }
        }
        throw OcxProvisionException.notFound(rejected);
    }

    private static Found decisive(
            Path path, Smoke.Requirement requirement, Source source, Smoke smoke) {
        try {
            return smoke.accept(path, requirement, source);
        } catch (OcxProvisionException failure) {
            throw OcxProvisionException.pinRejected(path, failure.detail(), failure.getCause());
        }
    }

    private static @Nullable Found tryOne(
            Path path,
            Smoke.Requirement requirement,
            Source source,
            Smoke smoke,
            List<Rejection> rejected) {
        try {
            return smoke.accept(path, requirement, source);
        } catch (OcxProvisionException failure) {
            rejected.add(Rejection.of(path, failure));
            return null;
        }
    }

    /** The binary of each absolute {@code PATH} entry that holds one, in order; the files are not run here. */
    private static List<Path> pathCandidates(Resolved resolved, boolean windows) {
        List<Path> found = new ArrayList<>();
        String path = resolved.environment().value("PATH");
        if (path == null && windows) {
            path = resolved.environment().value("Path");
        }
        if (path == null) {
            return found;
        }
        for (String entry : path.split(windows ? ";" : ":", -1)) {
            if (entry.isEmpty()) {
                continue;
            }
            try {
                Path directory = Path.of(entry);
                if (directory.isAbsolute()) {
                    Path binary = windows ? windowsBinary(directory) : unixBinary(directory);
                    if (binary != null) {
                        found.add(binary);
                    }
                }
            } catch (InvalidPathException skipped) {
                // an entry that is no path of this system is no candidate
            }
        }
        return found;
    }

    private static @Nullable Path unixBinary(Path directory) {
        Path binary = directory.resolve("ocx");
        return Files.isRegularFile(binary) && Files.isExecutable(binary) ? binary : null;
    }

    /** {@code ocx.exe} with any letter case; no {@code PATHEXT}, so a batch file is never a candidate. */
    private static @Nullable Path windowsBinary(Path directory) {
        try (DirectoryStream<Path> children = Files.newDirectoryStream(directory)) {
            for (Path child : children) {
                Path name = child.getFileName();
                if (name != null
                        && ProvisionEnvironment.sameIgnoringCase(name.toString(), "ocx.exe")
                        && Files.isRegularFile(child, LinkOption.NOFOLLOW_LINKS)) {
                    return child;
                }
            }
        } catch (IOException | RuntimeException skipped) {
            // an unreadable directory holds no candidate
        }
        return null;
    }

    /** The cache entries newest first, only when the cache passes the read-only trust checks. */
    private static List<Path> cacheCandidates(Resolved resolved) {
        List<Path> found = new ArrayList<>();
        Path root = Cache.defaultRoot(resolved);
        Targets targets = Targets.host(resolved.options());
        if (root == null || targets == null) {
            return found;
        }
        Cache cache = Cache.openForRead(root, CallerIdentity.current());
        if (cache == null) {
            return found;
        }
        for (String version : cache.trustedVersions(targets)) {
            found.add(cache.entry(version, targets.cacheTarget()).resolve(targets.binaryName()));
        }
        return found;
    }
}
