package sh.ocx.sdk.provision;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.channels.FileChannel;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import org.jspecify.annotations.Nullable;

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

    private static final long MANIFEST_CAP = 1L << 20;
    private static final long ARCHIVE_CAP = 256L << 20;
    private static final String LATEST = "latest";
    private static final String LATEST_NEXT = "latest-next";

    private final Resolved resolved;
    private final Smoke smoke;
    private final CallerIdentity identity;
    private final Fetch.Waits fetchWaits;
    private final Fetch.Deadlines deadlines;

    Installer(Resolved resolved, Smoke smoke, Moves moves, Waits waits) {
        this(
                resolved,
                smoke,
                moves,
                waits,
                CallerIdentity.current(),
                delay -> Thread.sleep(delay.toMillis()),
                Fetch.Deadlines.defaults());
    }

    /** The constructor of a test: the process identity, the waits of the transport retry and its deadlines are seams. */
    Installer(
            Resolved resolved,
            Smoke smoke,
            Moves moves,
            Waits waits,
            CallerIdentity identity,
            Fetch.Waits fetchWaits,
            Fetch.Deadlines deadlines) {
        this.resolved = resolved;
        this.smoke = smoke;
        this.identity = identity;
        this.fetchWaits = fetchWaits;
        this.deadlines = deadlines;
    }

    /**
     * Runs the sweep of step 5 when the cache is trusted; any failure is ignored.
     */
    void sweepIfTrusted() {
        try {
            Path root = Cache.defaultRoot(resolved);
            Cache cache = root == null ? null : Cache.openForRead(root, identity);
            if (cache != null) {
                cache.sweep();
            }
        } catch (RuntimeException ignored) {
            // the sweep is best effort: a cache it cannot read is left as it is
        }
    }

    /**
     * Downloads and installs the wanted version, or reuses the entry built from the same archive digest.
     *
     * @return the installed binary
     * @throws OcxProvisionException every kind except {@code NOT_FOUND} and {@code PIN_REJECTED}
     */
    Found download() {
        String exact = wantedVersion();
        Channel channel = wantedChannel();
        ProvisionOptions options = resolved.options();
        Targets targets = Targets.host(options);
        if (targets == null) {
            throw OcxProvisionException.unsupportedPlatform(options.osName(), options.osArch());
        }
        Path root = Cache.defaultRoot(resolved);
        if (root == null) {
            throw OcxProvisionException.cache(
                    "no cache directory could be resolved: name one with withCacheDir", null, null);
        }
        Cache cache = Cache.openForWrite(root, identity);
        cache.sweep();
        try (Transport transport = Transport.create(resolved, fetchWaits, deadlines)) {
            URI dist = URI.create(resolved.distUrl());
            Manifest manifest = Manifest.parse(Fetch.toBytes(transport, dist, MANIFEST_CAP), dist);
            Row row = manifest.pick(exact, channel, targets);
            Path entry = cache.entry(row.version(), targets.cacheTarget());
            Found reused = reuse(cache, entry, row, targets);
            if (reused != null) {
                return reused;
            }
            return stageAndPlace(cache, transport, row, targets);
        }
    }

    /** The exact version of design 6 step 2, or null when the channel decides. */
    private @Nullable String wantedVersion() {
        String named = resolved.version();
        String exact;
        if (named != null) {
            if (named.equals(LATEST) || named.equals(LATEST_NEXT)) {
                return null;
            }
            exact = named;
        } else if (resolved.channel() != null) {
            return null;
        } else {
            exact = Provision.testedOcx();
        }
        if (!Cache.plainVersion(exact)) {
            throw OcxProvisionException.cache(
                    "the version `"
                            + exact
                            + "` is not a version name: use only 0-9, A-Z, a-z, `.`, `+` and `-`",
                    null,
                    null);
        }
        return exact;
    }

    /** The channel that follows the pointer when no exact version is wanted; stable for an exact version. */
    private Channel wantedChannel() {
        String named = resolved.version();
        if (LATEST_NEXT.equals(named)) {
            return Channel.NEXT;
        }
        if (named == null && resolved.channel() != null) {
            return resolved.channel();
        }
        return Channel.STABLE;
    }

    /**
     * Step 9: the entry is reused when it was built from the archive of the row, holds the binary it recorded and the
     * acceptance passes; an entry that fails is moved aside. A forced install leaves it for the placement.
     */
    private @Nullable Found reuse(Cache cache, Path entry, Row row, Targets targets) {
        if (resolved.force() || !Files.exists(entry, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        cache.recheck();
        Path binary = entry.resolve(targets.binaryName());
        if (usable(entry, binary, row)) {
            try {
                Found accepted =
                        smoke.accept(
                                binary,
                                new Smoke.Requirement(row.version(), resolved.minVersion()),
                                Source.CACHE);
                return new Found(
                        accepted.getPath(),
                        accepted.getVersion(),
                        accepted.getSource(),
                        accepted.toOcx(),
                        resolved.caHandoff());
            } catch (OcxProvisionException rejected) {
                // an entry the acceptance refuses is moved aside like any other unusable one
            }
        }
        cache.moveAside(entry);
        return null;
    }

    private boolean usable(Path entry, Path binary, Row row) {
        Path versionDir = entry.getParent();
        if (versionDir == null
                || Trusted.problem(versionDir, identity, Trusted.Level.OWNED) != null
                || Trusted.problem(entry, identity, Trusted.Level.OWNED) != null
                || !Files.isRegularFile(binary, LinkOption.NOFOLLOW_LINKS)) {
            return false;
        }
        SourceRecord record = SourceRecord.read(entry.resolve("source.json"));
        if (record == null || !record.archiveSha256().equals(row.sha256())) {
            return false;
        }
        try {
            return record.binarySha256().equals(sha256(binary));
        } catch (IOException unreadable) {
            return false;
        }
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            for (int read = in.read(buffer); read >= 0; read = in.read(buffer)) {
                digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException missing) {
            throw new IllegalStateException(missing);
        }
    }

    /**
     * Steps 10 to 17: the staged directory is removed on every failure path, so no step leaves a staging directory
     * behind.
     */
    private Found stageAndPlace(Cache cache, Transport transport, Row row, Targets targets) {
        Path staging = cache.newStaging();
        try {
            stage(cache, transport, staging, row, targets);
            return place();
        } catch (RuntimeException failure) {
            removeTree(staging);
            throw failure;
        }
    }

    /** Steps 11 to 14: fetch, extract, seal and smoke-test the binary inside the staging directory. */
    private void stage(Cache cache, Transport transport, Path staging, Row row, Targets targets) {
        String url = row.archiveUrl(resolved.mirrorUrl());
        Path download = staging.resolve("ocx.download");
        Fetch.Result fetched = Fetch.toFile(transport, URI.create(url), download, ARCHIVE_CAP);
        if (!fetched.sha256().equals(row.sha256())) {
            throw OcxProvisionException.checksumMismatch(url, row.sha256(), fetched.sha256());
        }
        Path binary = staging.resolve(targets.binaryName());
        if (row.filename().endsWith(".zip")) {
            ZipMember.extract(download, binary, targets.acceptedNames(row.target()));
        } else {
            TarGzMember.extract(download, binary, targets.acceptedNames(row.target()));
        }
        delete(download);
        seal(cache, staging, binary, row, url);
        try {
            smoke.accept(
                    binary,
                    new Smoke.Requirement(row.version(), resolved.minVersion()),
                    Source.DOWNLOAD);
        } catch (OcxProvisionException refused) {
            if (refused.getKind() == OcxProvisionException.Kind.INCOMPATIBLE) {
                throw refused;
            }
            throw OcxProvisionException.incompatible(binary, "the acceptance failed", refused);
        } catch (RuntimeException failed) {
            throw OcxProvisionException.incompatible(binary, "the acceptance failed", failed);
        }
    }

    /** Step 13: the binary and its record reach the disk, and the trusted directories are checked again. */
    private void seal(Cache cache, Path staging, Path binary, Row row, String url) {
        try {
            if (Files.getFileStore(binary).supportsFileAttributeView("posix")) {
                Files.setPosixFilePermissions(binary, PosixFilePermissions.fromString("rwxr-xr-x"));
            }
            try (FileChannel channel = FileChannel.open(binary, StandardOpenOption.WRITE)) {
                channel.force(true);
            }
            new SourceRecord(row.sha256(), sha256(binary), url)
                    .write(staging.resolve("source.json"));
        } catch (IOException e) {
            throw OcxProvisionException.io("cannot seal the staged binary: " + e, binary, e);
        }
        cache.recheck();
    }

    /** Steps 15 to 17, filled by the next step of the pipeline. */
    private Found place() {
        String pipeline = "P8";
        throw Provision.notImplemented(pipeline);
    }

    private static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw OcxProvisionException.io(
                    "cannot delete " + file.getFileName() + ": " + e, file, e);
        }
    }

    /** Removes a directory tree; a link is deleted and never entered, and every failure is ignored. */
    private static void removeTree(Path root) {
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
        } catch (IOException ignored) {
            // best effort: the next sweep removes what is left
        }
    }

    private static FileVisitResult deleteQuietly(Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (IOException ignored) {
            // best effort
        }
        return FileVisitResult.CONTINUE;
    }
}
