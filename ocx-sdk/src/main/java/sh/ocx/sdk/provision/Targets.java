package sh.ocx.sdk.provision;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/**
 * The release targets of one host: the target of the manifest row, the fallback row target Windows uses when the gnullvm
 * row is missing, the cache directory target, and the member names an archive may hold.
 */
final class Targets {
    private final String host;
    private final @Nullable String fallback;
    private final String cacheTarget;
    private final boolean windows;

    private Targets(String host, @Nullable String fallback, String cacheTarget, boolean windows) {
        this.host = host;
        this.fallback = fallback;
        this.cacheTarget = cacheTarget;
        this.windows = windows;
    }

    /**
     * Returns the targets of the host the options describe, with musl evidence read from the file system.
     *
     * @param options the options, which may name another platform for a test
     * @return the targets, or null when the platform has none
     */
    static @Nullable Targets host(ProvisionOptions options) {
        return of(options.osName(), options.osArch(), path -> Files.exists(Path.of(path)));
    }

    /**
     * Returns the targets of a platform.
     *
     * @param osName the value of {@code os.name}
     * @param osArch the value of {@code os.arch}
     * @param exists answers whether a file exists, given an absolute path; it is asked for musl evidence only
     * @return the targets, or null when the platform has none
     */
    static @Nullable Targets of(String osName, String osArch, Predicate<String> exists) {
        String cpu;
        if (ProvisionEnvironment.sameIgnoringCase(osArch, "amd64")
                || ProvisionEnvironment.sameIgnoringCase(osArch, "x86_64")) {
            cpu = "x86_64";
        } else if (ProvisionEnvironment.sameIgnoringCase(osArch, "aarch64")
                || ProvisionEnvironment.sameIgnoringCase(osArch, "arm64")) {
            cpu = "aarch64";
        } else {
            return null;
        }
        if (ProvisionEnvironment.startsWithIgnoringCase(osName, "linux")) {
            boolean musl =
                    exists.test("/etc/alpine-release")
                            || exists.test("/lib/ld-musl-" + cpu + ".so.1");
            String target = cpu + "-unknown-linux-" + (musl ? "musl" : "gnu");
            return new Targets(target, null, target, false);
        }
        if (ProvisionEnvironment.startsWithIgnoringCase(osName, "mac")) {
            String target = cpu + "-apple-darwin";
            return new Targets(target, null, target, false);
        }
        if (ProvisionEnvironment.startsWithIgnoringCase(osName, "windows")) {
            String msvc = cpu + "-pc-windows-msvc";
            return new Targets(cpu + "-pc-windows-gnullvm", msvc, msvc, true);
        }
        return null;
    }

    /**
     * Returns the host target, the first row target to look for.
     *
     * @return the target
     */
    String host() {
        return host;
    }

    /**
     * Returns the row target to try when the host target has no row.
     *
     * @return the target, or null when there is none
     */
    @Nullable String fallback() {
        return fallback;
    }

    /**
     * Returns the target part of a cache entry directory.
     *
     * @return the target
     */
    String cacheTarget() {
        return cacheTarget;
    }

    /**
     * Tells whether the host is Windows.
     *
     * @return true on Windows
     */
    boolean windows() {
        return windows;
    }

    /**
     * Returns the file name of the binary.
     *
     * @return {@code ocx} or {@code ocx.exe}
     */
    String binaryName() {
        return windows ? "ocx.exe" : "ocx";
    }

    /**
     * Returns the member names an archive may hold the binary under: the flat name and the nested layout for the row target
     * and for the host target.
     *
     * @param rowTarget the target of the manifest row that was picked
     * @return the accepted names
     */
    Set<String> acceptedNames(String rowTarget) {
        Set<String> names = new LinkedHashSet<>();
        names.add(binaryName());
        names.add("ocx-" + rowTarget + "/" + binaryName());
        names.add("ocx-" + host + "/" + binaryName());
        return Set.copyOf(names);
    }
}
