package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/** C-212, design 6.1: the release targets of a host, from {@code os.name} and {@code os.arch}. */
class TargetsTest {
    private record Case(
            String os, String arch, String host, @Nullable String fallback, String cache) {}

    static boolean noEvidence(String path) {
        return false;
    }

    @Test
    void everyPairOfTheTable() {
        List<Case> cases =
                List.of(
                        new Case(
                                "Linux",
                                "amd64",
                                "x86_64-unknown-linux-gnu",
                                null,
                                "x86_64-unknown-linux-gnu"),
                        new Case(
                                "Linux",
                                "x86_64",
                                "x86_64-unknown-linux-gnu",
                                null,
                                "x86_64-unknown-linux-gnu"),
                        new Case(
                                "Linux",
                                "aarch64",
                                "aarch64-unknown-linux-gnu",
                                null,
                                "aarch64-unknown-linux-gnu"),
                        new Case(
                                "Linux",
                                "arm64",
                                "aarch64-unknown-linux-gnu",
                                null,
                                "aarch64-unknown-linux-gnu"),
                        new Case(
                                "Mac OS X",
                                "x86_64",
                                "x86_64-apple-darwin",
                                null,
                                "x86_64-apple-darwin"),
                        new Case(
                                "Mac OS X",
                                "amd64",
                                "x86_64-apple-darwin",
                                null,
                                "x86_64-apple-darwin"),
                        new Case(
                                "Mac OS X",
                                "aarch64",
                                "aarch64-apple-darwin",
                                null,
                                "aarch64-apple-darwin"),
                        new Case(
                                "Mac OS X",
                                "arm64",
                                "aarch64-apple-darwin",
                                null,
                                "aarch64-apple-darwin"),
                        new Case(
                                "Windows 11",
                                "amd64",
                                "x86_64-pc-windows-gnullvm",
                                "x86_64-pc-windows-msvc",
                                "x86_64-pc-windows-msvc"),
                        new Case(
                                "Windows 10",
                                "x86_64",
                                "x86_64-pc-windows-gnullvm",
                                "x86_64-pc-windows-msvc",
                                "x86_64-pc-windows-msvc"),
                        new Case(
                                "Windows 11",
                                "aarch64",
                                "aarch64-pc-windows-gnullvm",
                                "aarch64-pc-windows-msvc",
                                "aarch64-pc-windows-msvc"),
                        new Case(
                                "Windows Server 2022",
                                "arm64",
                                "aarch64-pc-windows-gnullvm",
                                "aarch64-pc-windows-msvc",
                                "aarch64-pc-windows-msvc"),
                        new Case(
                                "LINUX",
                                "AMD64",
                                "x86_64-unknown-linux-gnu",
                                null,
                                "x86_64-unknown-linux-gnu"));
        assertTrue(cases.size() >= 12, "the table holds at least 12 pairs");
        for (Case c : cases) {
            Targets targets = Targets.of(c.os(), c.arch(), TargetsTest::noEvidence);
            assertNotNull(targets, c.os() + " " + c.arch());
            assertEquals(c.host(), targets.host(), c.os() + " " + c.arch());
            assertEquals(c.fallback(), targets.fallback(), c.os() + " " + c.arch());
            assertEquals(c.cache(), targets.cacheTarget(), c.os() + " " + c.arch());
            assertEquals(c.os().startsWith("Windows"), targets.windows());
            assertEquals(targets.windows() ? "ocx.exe" : "ocx", targets.binaryName());
        }
    }

    @Test
    void unsupportedPairsHaveNoTargets() {
        String[][] pairs = {
            {"FreeBSD", "amd64"},
            {"Linux", "riscv64"},
            {"Linux", "arm"},
            {"Linux", "x86"},
            {"Windows 11", "x86"},
            {"SunOS", "sparc"},
            {"", ""},
            {"Mac OS X", "ppc"},
        };
        for (String[] pair : pairs) {
            assertNull(
                    Targets.of(pair[0], pair[1], TargetsTest::noEvidence), pair[0] + " " + pair[1]);
        }
    }

    @Test
    void muslEvidenceChoosesTheMuslTarget() {
        Targets alpine = Targets.of("Linux", "amd64", path -> path.equals("/etc/alpine-release"));
        assertNotNull(alpine);
        assertEquals("x86_64-unknown-linux-musl", alpine.host());
        Targets loader =
                Targets.of("Linux", "aarch64", path -> path.equals("/lib/ld-musl-aarch64.so.1"));
        assertNotNull(loader);
        assertEquals("aarch64-unknown-linux-musl", loader.host());
        assertEquals("aarch64-unknown-linux-musl", loader.cacheTarget());
        Targets wrongLoader =
                Targets.of("Linux", "amd64", path -> path.equals("/lib/ld-musl-aarch64.so.1"));
        assertNotNull(wrongLoader);
        assertEquals(
                "x86_64-unknown-linux-gnu",
                wrongLoader.host(),
                "the loader of another architecture is no evidence");
        Targets mac = Targets.of("Mac OS X", "amd64", path -> true);
        assertNotNull(mac);
        assertEquals("x86_64-apple-darwin", mac.host(), "musl evidence matters on Linux only");
    }

    @Test
    void acceptedNamesAreTheFlatNameAndTheNestedLayoutOfBothTargets() {
        Targets linux = Targets.of("Linux", "amd64", TargetsTest::noEvidence);
        assertNotNull(linux);
        assertEquals(
                Set.of("ocx", "ocx-x86_64-unknown-linux-gnu/ocx"),
                linux.acceptedNames("x86_64-unknown-linux-gnu"));
        Targets windows = Targets.of("Windows 11", "amd64", TargetsTest::noEvidence);
        assertNotNull(windows);
        Set<String> names = windows.acceptedNames("x86_64-pc-windows-msvc");
        assertEquals(
                Set.of(
                        "ocx.exe",
                        "ocx-x86_64-pc-windows-msvc/ocx.exe",
                        "ocx-x86_64-pc-windows-gnullvm/ocx.exe"),
                names);
        assertFalse(names.contains("ocx"));
    }
}
