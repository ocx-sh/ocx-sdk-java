package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** C-220, S-231: each option resolves as the setter, then its variable, then the default; an empty variable is unset. */
class OptionsTest {
    private static ProvisionOptions withVariables(ProvisionOptions options, String... pairs) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return options.withEnvironment(map);
    }

    private static Resolved resolve(ProvisionOptions options, String... pairs) {
        return Resolved.of(withVariables(options, pairs));
    }

    @Test
    void setterBeatsVariableBeatsDefault() {
        ProvisionOptions plain = ProvisionOptions.defaults();
        int cases = 0;
        // Setter over variable.
        assertEquals(
                "1.2.3",
                resolve(plain.withVersion("1.2.3"), "OCX_INSTALL_VERSION", "9.9.9").version());
        assertEquals(
                "https://a.example/d.json",
                resolve(
                                plain.withDistUrl("https://a.example/d.json"),
                                "OCX_INSTALL_DIST_URL",
                                "https://b.example/d.json")
                        .distUrl());
        assertEquals(
                "https://a.example/m",
                resolve(
                                plain.withMirrorUrl("https://a.example/m"),
                                "OCX_INSTALL_MIRROR_URL",
                                "https://b.example/m")
                        .mirrorUrl());
        assertEquals(
                "/a/ca.pem",
                resolve(plain.withCaBundle("/a/ca.pem"), "OCX_INSTALL_CA_BUNDLE", "/b/ca.pem")
                        .caBundle());
        assertFalse(resolve(plain.withForce(false), "OCX_INSTALL_FORCE", "1").force());
        assertTrue(resolve(plain.withForce(true), "OCX_INSTALL_FORCE", "0").force());
        cases += 6;
        // Variable over default.
        assertEquals("9.9.9", resolve(plain, "OCX_INSTALL_VERSION", "9.9.9").version());
        assertEquals(
                "https://b.example/d.json",
                resolve(plain, "OCX_INSTALL_DIST_URL", "https://b.example/d.json").distUrl());
        assertEquals(
                "https://b.example/m",
                resolve(plain, "OCX_INSTALL_MIRROR_URL", "https://b.example/m").mirrorUrl());
        assertEquals("/b/ca.pem", resolve(plain, "OCX_INSTALL_CA_BUNDLE", "/b/ca.pem").caBundle());
        assertTrue(resolve(plain, "OCX_INSTALL_FORCE", "yes").force());
        assertEquals("/p/ocx", resolve(plain, "OCX_BINARY_PIN", "/p/ocx").pin());
        cases += 6;
        // Default.
        Resolved none = resolve(plain);
        assertNull(none.version());
        assertEquals("https://setup.ocx.sh/dist.json", none.distUrl());
        assertNull(none.mirrorUrl());
        assertNull(none.caBundle());
        assertFalse(none.force());
        assertNull(none.pin());
        assertNull(none.minVersion());
        assertNull(none.channel());
        cases += 8;
        // An empty variable is unset.
        Resolved empty =
                resolve(
                        plain,
                        "OCX_INSTALL_VERSION",
                        "",
                        "OCX_INSTALL_DIST_URL",
                        "",
                        "OCX_INSTALL_MIRROR_URL",
                        "",
                        "OCX_INSTALL_CA_BUNDLE",
                        "",
                        "OCX_INSTALL_FORCE",
                        "",
                        "OCX_BINARY_PIN",
                        "");
        assertNull(empty.version());
        assertEquals("https://setup.ocx.sh/dist.json", empty.distUrl());
        assertNull(empty.mirrorUrl());
        assertNull(empty.caBundle());
        assertFalse(empty.force());
        assertNull(empty.pin());
        cases += 6;
        assertTrue(cases >= 12, "cases: " + cases);
    }

    @Test
    void truthySetIsExactlyTheInstallerSet() {
        List<String> truthy = List.of("1", "true", "yes", "TRUE", "YES", "True", "Yes");
        List<String> falsy =
                List.of(
                        "0", "false", "no", "FALSE", "NO", "False", "No", "", "tRuE", "y", "Y",
                        "on", "ON", "2", " 1", "1 ", "t", "enabled");
        for (String value : truthy) {
            assertTrue(
                    Resolved.of(
                                    withVariables(
                                            ProvisionOptions.defaults(),
                                            "OCX_INSTALL_FORCE",
                                            value))
                            .force(),
                    value);
        }
        for (String value : falsy) {
            assertFalse(
                    Resolved.of(
                                    withVariables(
                                            ProvisionOptions.defaults(),
                                            "OCX_INSTALL_FORCE",
                                            value))
                            .force(),
                    "'" + value + "'");
        }
        assertTrue(truthy.size() + falsy.size() >= 12);
        assertFalse(
                Resolved.of(withVariables(ProvisionOptions.defaults())).force(), "unset is false");
    }

    @Test
    void pathsFromTheSettersAreAbsolute() {
        Path home = Path.of(System.getProperty("user.dir"));
        Resolved relative =
                Resolved.of(
                        withVariables(
                                ProvisionOptions.defaults()
                                        .withBinary(Path.of("bin", "ocx"))
                                        .withCacheDir(Path.of("cache"))));
        assertEquals(home.resolve(Path.of("bin", "ocx")), relative.binary());
        assertEquals(home.resolve("cache"), relative.cacheDir());
        Path absolute = home.resolve("abs").toAbsolutePath();
        Resolved given =
                Resolved.of(
                        withVariables(
                                ProvisionOptions.defaults()
                                        .withBinary(absolute)
                                        .withCacheDir(absolute)));
        assertEquals(absolute, given.binary());
        assertEquals(absolute, given.cacheDir());
        Resolved none = Resolved.of(withVariables(ProvisionOptions.defaults()));
        assertNull(none.binary());
        assertNull(none.cacheDir());
    }

    @Test
    void everyWitherReturnsACopyAndLeavesTheReceiverUnchanged() {
        ProvisionOptions base = ProvisionOptions.defaults();
        String before = base.toString();
        List<ProvisionOptions> copies = new ArrayList<>();
        copies.add(base.withBinary(Path.of("/x/ocx")));
        copies.add(base.withVersion("1.0.0"));
        copies.add(base.withChannel(Channel.NEXT));
        copies.add(base.withDistUrl("https://a/b"));
        copies.add(base.withMirrorUrl("https://a/m"));
        copies.add(base.withCaBundle("/ca"));
        copies.add(base.withMinVersion("0.7.0"));
        copies.add(base.withCacheDir(Path.of("/c")));
        copies.add(base.withForce(true));
        copies.add(base.withEnvironment(Map.of("HOME", "/h")));
        for (ProvisionOptions copy : copies) {
            assertNotSame(base, copy);
            assertNotSame(base.toString(), copy.toString());
        }
        assertEquals(before, base.toString());
        assertEquals("ProvisionOptions{}", before);
        ProvisionOptions chained =
                base.withVersion("1.0.0").withMinVersion("0.7.0").withChannel(Channel.NEXT);
        Resolved resolved = Resolved.of(chained.withEnvironment(Map.of()));
        assertEquals("1.0.0", resolved.version());
        assertEquals("0.7.0", resolved.minVersion());
        assertEquals(Channel.NEXT, resolved.channel());
    }

    @Test
    void environmentMapIsCopied() {
        Map<String, String> map = new HashMap<>(Map.of("OCX_INSTALL_VERSION", "1.0.0"));
        ProvisionOptions options = ProvisionOptions.defaults().withEnvironment(map);
        map.put("OCX_INSTALL_VERSION", "2.0.0");
        assertEquals("1.0.0", Resolved.of(options).version());
    }

    @Test
    void toStringListsSnapshotNamesAndDisplayUrlsOnly() {
        ProvisionOptions options =
                ProvisionOptions.defaults()
                        .withDistUrl(
                                "https://user:hunter2@host.example/dist.json?token=SECRETTOKEN#frag")
                        .withMirrorUrl("https://mirror.example/m?sig=SIGNATURE")
                        .withCaBundle(
                                "-----BEGIN CERTIFICATE-----\nSECRETPEM\n-----END CERTIFICATE-----")
                        .withEnvironment(
                                Map.of(
                                        "HTTPS_PROXY",
                                        "http://proxyuser:proxypass@proxy:3128",
                                        "HOME",
                                        "/home/x"));
        String text = options.toString();
        assertTrue(text.contains("https://host.example/dist.json"), text);
        assertTrue(text.contains("https://mirror.example/m"), text);
        assertTrue(text.contains("HOME") && text.contains("HTTPS_PROXY"), text);
        for (String secret :
                List.of(
                        "hunter2",
                        "SECRETTOKEN",
                        "frag",
                        "SIGNATURE",
                        "SECRETPEM",
                        "proxypass",
                        "proxyuser",
                        "/home/x")) {
            assertFalse(text.contains(secret), secret + " in " + text);
        }
    }

    @Test
    void theEnvironmentAnswersOnlyItsAllowlist() {
        ProvisionOptions options =
                ProvisionOptions.defaults()
                        .withEnvironment(
                                Map.of(
                                        "OCX_INSTALL_VERSION",
                                        "1.0.0",
                                        "AWS_SECRET_ACCESS_KEY",
                                        "s3cret"));
        ProvisionEnvironment environment = ProvisionEnvironment.snapshot(options);
        assertEquals("1.0.0", environment.get("OCX_INSTALL_VERSION"));
        assertNull(environment.get("HOME"));
        assertThrows(
                IllegalArgumentException.class, () -> environment.get("AWS_SECRET_ACCESS_KEY"));
        assertThrows(IllegalArgumentException.class, () -> environment.get("OCX_INSTALL_QUIET"));
        assertThrows(IllegalArgumentException.class, () -> environment.value("user.name"));
        assertEquals(18, ProvisionEnvironment.NAMES.size());
    }

    @Test
    void windowsLooksNamesUpIgnoringCase() {
        ProvisionOptions windows =
                ProvisionOptions.defaults()
                        .withPlatform("Windows 11", "amd64")
                        .withEnvironment(Map.of("Path", "C:\\bin", "localappdata", "C:\\L"));
        ProvisionEnvironment environment = ProvisionEnvironment.snapshot(windows);
        assertEquals("C:\\bin", environment.get("PATH"));
        assertEquals("C:\\bin", environment.get("Path"));
        assertEquals("C:\\L", environment.get("LOCALAPPDATA"));
        ProvisionOptions linux =
                ProvisionOptions.defaults()
                        .withPlatform("Linux", "amd64")
                        .withEnvironment(Map.of("Path", "/bin", "localappdata", "/l"));
        ProvisionEnvironment exact = ProvisionEnvironment.snapshot(linux);
        assertNull(exact.get("PATH"), "case matters off Windows");
        assertEquals("/bin", exact.get("Path"));
        assertNull(exact.get("LOCALAPPDATA"));
    }

    @Test
    void caHandoffIsTheBundleAsSuppliedUnlessTheSnapshotNamesIt() {
        String pem = "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n";
        Path home = Path.of(System.getProperty("user.dir"));
        assertEquals(
                pem,
                Resolved.of(ProvisionOptions.defaults().withCaBundle(pem).withEnvironment(Map.of()))
                        .caHandoff());
        assertEquals(
                home.resolve("ca.pem").toString(),
                Resolved.of(
                                ProvisionOptions.defaults()
                                        .withCaBundle("ca.pem")
                                        .withEnvironment(Map.of()))
                        .caHandoff());
        String fromVariable =
                Resolved.of(
                                ProvisionOptions.defaults()
                                        .withEnvironment(
                                                Map.of("OCX_INSTALL_CA_BUNDLE", "/abs/ca.pem")))
                        .caHandoff();
        assertNotNull(fromVariable);
        assertTrue(fromVariable.endsWith("ca.pem"), fromVariable);
        assertNull(Resolved.of(ProvisionOptions.defaults().withEnvironment(Map.of())).caHandoff());
        assertNull(
                Resolved.of(
                                ProvisionOptions.defaults()
                                        .withCaBundle(pem)
                                        .withEnvironment(Map.of("OCX_EXTRA_CA_CERTS", "/mine.pem")))
                        .caHandoff());
        assertEquals(
                pem,
                Resolved.of(
                                ProvisionOptions.defaults()
                                        .withCaBundle(pem)
                                        .withEnvironment(Map.of("OCX_EXTRA_CA_CERTS", "")))
                        .caHandoff(),
                "an empty variable is unset");
    }
}
