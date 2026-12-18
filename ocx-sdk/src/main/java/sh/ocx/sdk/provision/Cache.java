package sh.ocx.sdk.provision;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;

/**
 * The SDK cache {@code <root>/ocx-sdk/v1}, with the layout and the trust rules of design 8. The layout is Rust's, so one
 * entry serves both SDKs.
 */
final class Cache {
    private static final Duration LEFTOVER_AGE = Duration.ofHours(1);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final Path versions;
    private final CallerIdentity id;
    private final @Nullable Trusted trusted;

    /**
     * Builds the cache over its version directory, with no check and no file system access.
     *
     * @param versions {@code <root>/ocx-sdk/v1}
     */
    Cache(Path versions) {
        this(versions, CallerIdentity.current(), null);
    }

    /**
     * Builds the cache over its version directory with a given identity, the seam of the owner cross-check.
     *
     * @param versions {@code <root>/ocx-sdk/v1}
     * @param id the process identity
     * @param trusted the record of {@code ocx-sdk}, or null when the cache was not opened through a check
     */
    Cache(Path versions, CallerIdentity id, @Nullable Trusted trusted) {
        this.versions = versions;
        this.id = id;
        this.trusted = trusted;
    }

    /**
     * Returns 16 random lower-case hex characters, the suffix of a staging or trash directory name.
     *
     * @return the token
     */
    static String token() {
        byte[] bytes = new byte[8];
        RANDOM.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    /**
     * Opens the cache for discovery: checks only, creates nothing.
     *
     * @param root the cache root
     * @param id the process identity
     * @return the cache, or null when the cache is untrusted or the identity unknown; it never throws for trust
     */
    static @Nullable Cache openForRead(Path root, CallerIdentity id) {
        if (!id.isKnown()) {
            return null;
        }
        try {
            Path real = root.toRealPath();
            Path ocxSdk = real.resolve("ocx-sdk");
            Path v1 = ocxSdk.resolve("v1");
            if (Trusted.problem(real, id, Trusted.Level.ROOT) != null
                    || Trusted.problem(ocxSdk, id, Trusted.Level.OWNED) != null
                    || Trusted.problem(v1, id, Trusted.Level.OWNED) != null) {
                return null;
            }
            return new Cache(v1, id, Trusted.record(ocxSdk, id));
        } catch (IOException | RuntimeException skipped) {
            return null;
        }
    }

    /**
     * Opens the cache for a download: creates {@code ocx-sdk} and {@code v1} owner-only when absent, and checks them.
     *
     * @param root the cache root
     * @param id the process identity
     * @return the cache
     * @throws OcxProvisionException kind {@code CACHE} for a refused directory or an unknown identity
     */
    static Cache openForWrite(Path root, CallerIdentity id) {
        if (!id.isKnown()) {
            throw OcxProvisionException.cache(
                    "cannot determine the user this JVM runs as; run on a full JDK, or add module"
                            + " jdk.security.auth",
                    root,
                    null);
        }
        try {
            Files.createDirectories(root);
            Path real = root.toRealPath();
            refuse(Trusted.problem(real, id, Trusted.Level.ROOT), real);
            Path ocxSdk = ownedChild(real.resolve("ocx-sdk"), id);
            Path v1 = ownedChild(ocxSdk.resolve("v1"), id);
            return new Cache(v1, id, Trusted.record(ocxSdk, id));
        } catch (IOException e) {
            throw OcxProvisionException.cache("cannot open the cache: " + e, root, e);
        }
    }

    /** Creates an owner-only directory when absent, then applies the owned checks to it, a link included. */
    private static Path ownedChild(Path directory, CallerIdentity id) throws IOException {
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            try {
                refuse(Trusted.createOwned(directory, id), directory);
            } catch (FileAlreadyExistsException lostRace) {
                // another process created it first: the check below judges its result
            }
        }
        refuse(Trusted.problem(directory, id, Trusted.Level.OWNED), directory);
        return directory;
    }

    private static void refuse(@Nullable String problem, Path directory) {
        if (problem != null) {
            throw OcxProvisionException.cache("the directory " + problem, directory, null);
        }
    }

    /**
     * Resolves the root of the cache: the caller's directory, else the per-OS default of design 8.1.
     *
     * @param resolved the resolved options
     * @return the root, or null when none can be resolved
     */
    static @Nullable Path defaultRoot(Resolved resolved) {
        Path named = resolved.cacheDir();
        if (named != null) {
            return named;
        }
        ProvisionEnvironment env = resolved.environment();
        String os = resolved.options().osName();
        if (os.startsWith("Windows")) {
            return absoluteVariable(env.value("LOCALAPPDATA"), null);
        }
        if (os.startsWith("Mac")) {
            return absoluteVariable(env.value("HOME"), "Library/Caches");
        }
        Path xdg = absoluteVariable(env.value("XDG_CACHE_HOME"), null);
        return xdg != null ? xdg : absoluteVariable(env.value("HOME"), ".cache");
    }

    /** Returns a variable as an absolute path with an optional suffix; a relative or unusable value is unset. */
    private static @Nullable Path absoluteVariable(
            @Nullable String value, @Nullable String suffix) {
        if (value == null) {
            return null;
        }
        try {
            Path base = Path.of(value);
            if (!base.isAbsolute()) {
                return null;
            }
            return suffix == null ? base : base.resolve(suffix);
        } catch (InvalidPathException unusable) {
            return null;
        }
    }

    /**
     * Tells whether a version may name a directory: {@code [0-9A-Za-z][0-9A-Za-z.+-]*}.
     *
     * @param version the version text
     * @return true for a plain version
     */
    static boolean plainVersion(String version) {
        if (version.isEmpty() || !alphanumeric(version.charAt(0))) {
            return false;
        }
        for (int i = 1; i < version.length(); i++) {
            char c = version.charAt(i);
            if (!alphanumeric(c) && c != '.' && c != '+' && c != '-') {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the targets of the running host, as {@link Targets#host} does for default options.
     *
     * @return the targets, or null when the platform has none
     */
    static @Nullable Targets hostTargets() {
        return Targets.of(
                System.getProperty("os.name", ""),
                System.getProperty("os.arch", ""),
                path -> Files.exists(Path.of(path)));
    }

    /**
     * Lists the versions that hold a usable entry for the host target, newest first.
     *
     * @return the version directory names, sorted by core version descending, then by name descending
     */
    List<String> trustedVersions() {
        return trustedVersions(hostTargets());
    }

    /**
     * Lists the versions that hold a usable entry for a target, newest first.
     *
     * @param targets the targets of the platform, or null when it has none
     * @return the version directory names, sorted by core version descending, then by name descending
     */
    List<String> trustedVersions(@Nullable Targets targets) {
        List<String> found = new ArrayList<>();
        if (targets == null || !id.isKnown()) {
            return found;
        }
        for (Path child : children(versions)) {
            String name = nameOf(child);
            Path target = child.resolve(targets.cacheTarget());
            if (Versions.core(name) != null
                    && Trusted.problem(child, id, Trusted.Level.OWNED) == null
                    && Trusted.problem(target, id, Trusted.Level.OWNED) == null
                    && Files.isRegularFile(
                            target.resolve(targets.binaryName()), LinkOption.NOFOLLOW_LINKS)) {
                found.add(name);
            }
        }
        found.sort(Versions.newestFirst());
        return found;
    }

    /**
     * Builds {@code <v1>/<version>/<target>/}, the one place that joins a version to a path.
     *
     * @param version the version, whatever its source
     * @param target the cache directory target
     * @return the entry path
     * @throws OcxProvisionException kind {@code CACHE} when the version is not plain
     */
    Path entry(String version, String target) {
        if (!plainVersion(version)) {
            throw OcxProvisionException.cache(
                    "the version `"
                            + version
                            + "` is not a version name: use only 0-9, A-Z, a-z, `.`, `+` and `-`",
                    versions,
                    null);
        }
        return versions.resolve(version).resolve(target);
    }

    /**
     * Creates {@code <v1>/.tmp-<16 hex from SecureRandom>/} owner-only and cross-checks its owner.
     *
     * @return the staging directory
     * @throws OcxProvisionException kind {@code CACHE} ("the process identity could not be confirmed") on an owner the
     *     identity does not accept
     */
    Path newStaging() {
        return createOwned(versions.resolve(".tmp-" + token()));
    }

    /**
     * Creates {@code <v1>/<version>/} owner-only, owned like the staging directory (design 6 step 15).
     *
     * @param version the version, which must be plain
     * @return the version directory
     * @throws OcxProvisionException kind {@code CACHE}
     */
    Path createVersionDir(String version) {
        Path directory = entry(version, "");
        if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            try {
                return createOwned(directory);
            } catch (OcxProvisionException lost) {
                if (!Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                    throw lost;
                }
            }
        }
        refuse(Trusted.problem(directory, id, Trusted.Level.OWNED), directory);
        return directory;
    }

    private Path createOwned(Path directory) {
        try {
            String problem = Trusted.createOwned(directory, id);
            if (problem != null) {
                throw OcxProvisionException.cache(
                        "the process identity could not be confirmed: the new directory " + problem,
                        directory,
                        null);
            }
            return directory;
        } catch (IOException e) {
            throw OcxProvisionException.cache("cannot create the directory: " + e, directory, e);
        }
    }

    /**
     * Runs the trust checks again right before a binary below the cache runs or is returned.
     *
     * @throws OcxProvisionException kind {@code CACHE} when the cache changed
     */
    void recheck() {
        Path ocxSdk = versions.getParent();
        if (trusted != null) {
            trusted.recheck();
        } else if (ocxSdk != null) {
            refuse(Trusted.problem(ocxSdk, id, Trusted.Level.OWNED), ocxSdk);
        }
        refuse(Trusted.problem(versions, id, Trusted.Level.OWNED), versions);
    }

    /** Removes {@code .tmp-*} and {@code .trash-*} children older than one hour; every error is ignored. */
    void sweep() {
        sweep(Instant.now());
    }

    /** As {@link #sweep()}, with {@code now} as the clock: a leftover is old when it is an hour older than {@code now}. */
    void sweep(Instant now) {
        Instant cutoff = now.minus(LEFTOVER_AGE);
        for (Path child : children(versions)) {
            String name = nameOf(child);
            if (name.startsWith(".tmp-") || name.startsWith(".trash-")) {
                if (olderThan(child, cutoff)) {
                    deleteTree(child);
                }
            } else if (!name.startsWith(".")
                    && Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS)) {
                sweepTrashFiles(child, cutoff);
            }
        }
    }

    /**
     * Moves an entry to {@code .trash-<token>} beside its version directory and deletes it best-effort, never following
     * a link. An entry that is already gone is not an error.
     *
     * @param entry the entry directory {@code <v1>/<version>/<target>}
     * @throws OcxProvisionException kind {@code CACHE} when the path is no entry of this cache, or the entry exists and
     *     cannot be renamed
     */
    void moveAside(Path entry) {
        Path versionDir = entry.toAbsolutePath().normalize().getParent();
        Path owner = versionDir == null ? null : versionDir.getParent();
        if (owner == null || !owner.equals(versions.toAbsolutePath().normalize())) {
            throw OcxProvisionException.cache(
                    "the path is not an entry of this cache", entry, null);
        }
        Path trash = versions.resolve(".trash-" + token());
        try {
            Files.move(entry, trash, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            if (Files.exists(entry, LinkOption.NOFOLLOW_LINKS)) {
                throw OcxProvisionException.cache(
                        "cannot move the unusable entry aside: " + e, entry, e);
            }
            return;
        }
        deleteTree(trash);
    }

    private static String nameOf(Path path) {
        Path name = path.getFileName();
        return name == null ? "" : name.toString();
    }

    private static boolean alphanumeric(char c) {
        return (c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z');
    }

    private static List<Path> children(Path directory) {
        try (Stream<Path> stream = Files.list(directory)) {
            return stream.toList();
        } catch (IOException | UncheckedIOException e) {
            return List.of();
        }
    }

    private static boolean olderThan(Path path, Instant cutoff) {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                    .lastModifiedTime()
                    .toInstant()
                    .isBefore(cutoff);
        } catch (IOException e) {
            return false;
        }
    }

    /** Deletes the trash files a replacement in place left inside the entries of one version directory. */
    private static void sweepTrashFiles(Path versionDir, Instant cutoff) {
        for (Path entry : children(versionDir)) {
            if (!Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            for (Path file : children(entry)) {
                if (nameOf(file).startsWith(".trash-")
                        && Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                        && olderThan(file, cutoff)) {
                    try {
                        Files.deleteIfExists(file);
                    } catch (IOException e) {
                        // a binary still in use stays for a later sweep
                    }
                }
            }
        }
    }

    /** Deletes a file or a tree; a link is removed and never entered, and every failure is ignored. */
    private static void deleteTree(Path root) {
        try {
            Files.walkFileTree(
                    root,
                    new SimpleFileVisitor<>() {
                        @Override
                        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                            return deleteQuietly(file);
                        }

                        @Override
                        public FileVisitResult visitFileFailed(Path file, IOException exc) {
                            return FileVisitResult.CONTINUE;
                        }

                        @Override
                        public FileVisitResult postVisitDirectory(
                                Path dir, @Nullable IOException exc) {
                            return deleteQuietly(dir);
                        }
                    });
        } catch (IOException e) {
            // best effort: the rename already freed the name
        }
    }

    private static FileVisitResult deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            // best effort
        }
        return FileVisitResult.CONTINUE;
    }
}
