package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** C-222: the proxy comes from JVM properties, then the snapshot variables with NO_PROXY, then the default. */
class ProxyChoiceTest {
    private static final URI TARGET = URI.create("https://dl.example.org/ocx.tar.gz");

    private static ProxyChoice choose(
            Map<String, String> properties, Map<String, String> variables) {
        return ProxyChoice.choose(properties, ProvisionEnvironment.of(variables, false));
    }

    private static ProxyChoice fromVariables(String... pairs) {
        Map<String, String> variables = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            variables.put(pairs[i], pairs[i + 1]);
        }
        return choose(Map.of(), variables);
    }

    private static String message(OcxProvisionException thrown) {
        return java.util.Objects.requireNonNull(thrown.getMessage());
    }

    private static Proxy only(ProxyChoice choice, String url) {
        var proxies = choice.selector().select(URI.create(url));
        assertEquals(1, proxies.size());
        return proxies.get(0);
    }

    private static PasswordAuthentication ask(
            Authenticator authenticator, Authenticator.RequestorType type) {
        return authenticator.requestPasswordAuthenticationInstance(
                "proxy.example.org", null, 3128, "http", "realm", "basic", null, type);
    }

    @Test
    void nothingSetUsesTheDefaultSelector() {
        ProxyChoice choice = choose(Map.of(), Map.of());
        assertSame(ProxySelector.getDefault(), choice.selector());
        assertNull(choice.authenticator());
    }

    @Test
    void emptyVariablesAreUnset() {
        ProxyChoice choice = fromVariables("https_proxy", "", "HTTPS_PROXY", "", "NO_PROXY", "");
        assertSame(ProxySelector.getDefault(), choice.selector());
    }

    @Test
    void jvmPropertyWinsOverVariables() {
        ProxyChoice choice =
                choose(
                        Map.of("https.proxyHost", "jvm.example.org"),
                        Map.of("https_proxy", "http://env.example.org:3128"));
        assertSame(ProxySelector.getDefault(), choice.selector());
        assertNull(choice.authenticator());
    }

    @Test
    void emptyJvmPropertyFallsThroughToVariables() {
        ProxyChoice choice =
                choose(
                        Map.of("https.proxyHost", ""),
                        Map.of("https_proxy", "http://env.example.org:3128"));
        assertEquals(
                new Proxy(
                        Proxy.Type.HTTP,
                        InetSocketAddress.createUnresolved("env.example.org", 3128)),
                only(choice, TARGET.toString()));
    }

    @Test
    void jvmCredentialsBecomeProxyAuthenticator() {
        ProxyChoice choice =
                choose(
                        Map.of(
                                "https.proxyHost", "jvm.example.org",
                                "https.proxyUser", "alice",
                                "https.proxyPassword", "s3cret"),
                        Map.of());
        Authenticator authenticator = choice.authenticator();
        assertNotNull(authenticator);
        PasswordAuthentication answer = ask(authenticator, Authenticator.RequestorType.PROXY);
        assertNotNull(answer);
        assertEquals("alice", answer.getUserName());
        assertEquals("s3cret", new String(answer.getPassword()));
    }

    @Test
    void authenticatorAnswersOnlyProxyChallenges() {
        ProxyChoice choice = fromVariables("https_proxy", "http://bob:pw@proxy.example.org:3128");
        Authenticator authenticator = choice.authenticator();
        assertNotNull(authenticator);
        assertNull(ask(authenticator, Authenticator.RequestorType.SERVER));
        assertNotNull(ask(authenticator, Authenticator.RequestorType.PROXY));
    }

    @Test
    void variableOrderLowerCaseFirst() {
        ProxyChoice choice =
                fromVariables(
                        "https_proxy", "http://lower.example.org:1111",
                        "HTTPS_PROXY", "http://upper.example.org:2222",
                        "all_proxy", "http://all.example.org:3333",
                        "ALL_PROXY", "http://ALL.example.org:4444");
        assertEquals(
                1111, ((InetSocketAddress) only(choice, TARGET.toString()).address()).getPort());
        choice =
                fromVariables(
                        "HTTPS_PROXY", "http://upper.example.org:2222",
                        "all_proxy", "http://all.example.org:3333");
        assertEquals(
                2222, ((InetSocketAddress) only(choice, TARGET.toString()).address()).getPort());
        choice =
                fromVariables(
                        "all_proxy", "http://all.example.org:3333",
                        "ALL_PROXY", "http://ALL.example.org:4444");
        assertEquals(
                3333, ((InetSocketAddress) only(choice, TARGET.toString()).address()).getPort());
        choice = fromVariables("ALL_PROXY", "http://ALL.example.org:4444");
        assertEquals(
                4444, ((InetSocketAddress) only(choice, TARGET.toString()).address()).getPort());
    }

    @Test
    void emptyLowerCaseVariableLetsUpperCaseWin() {
        ProxyChoice choice =
                fromVariables("https_proxy", "", "HTTPS_PROXY", "http://upper.example.org:2222");
        assertEquals(
                2222, ((InetSocketAddress) only(choice, TARGET.toString()).address()).getPort());
    }

    @Test
    void portDefaultsTo80() {
        ProxyChoice choice = fromVariables("https_proxy", "http://proxy.example.org");
        assertEquals(80, ((InetSocketAddress) only(choice, TARGET.toString()).address()).getPort());
    }

    @Test
    void userinfoBecomesCredentialsDecoded() {
        ProxyChoice choice =
                fromVariables("https_proxy", "http://al%40ice:p%3Aw@proxy.example.org:3128");
        PasswordAuthentication answer =
                ask(
                        java.util.Objects.requireNonNull(choice.authenticator()),
                        Authenticator.RequestorType.PROXY);
        assertEquals("al@ice", answer.getUserName());
        assertEquals("p:w", new String(answer.getPassword()));
    }

    @Test
    void noProxyBypassForms() {
        record Case(String entry, String url, String expected) {}
        List<Case> cases =
                List.of(
                        new Case("*", "https://anything.example.org/x", "DIRECT"),
                        new Case("dl.example.org", "https://dl.example.org/x", "DIRECT"),
                        new Case("example.org", "https://dl.example.org/x", "DIRECT"),
                        new Case(".example.org", "https://dl.example.org/x", "DIRECT"),
                        new Case("example.org:8443", "https://dl.example.org/x", "DIRECT"),
                        new Case("other.test, example.org", "https://DL.Example.ORG/x", "DIRECT"),
                        new Case("example.org", "https://badexample.org/x", "PROXY"),
                        new Case("dl.example.org", "https://example.org/x", "PROXY"),
                        new Case("other.test", "https://dl.example.org/x", "PROXY"));
        assertEquals(9, cases.size());
        for (Case c : cases) {
            ProxyChoice choice =
                    fromVariables(
                            "https_proxy", "http://proxy.example.org:3128", "no_proxy", c.entry());
            Proxy proxy = only(choice, c.url());
            String actual = proxy.type() == Proxy.Type.DIRECT ? "DIRECT" : "PROXY";
            assertEquals(c.expected(), actual, c.entry() + " for " + c.url());
        }
    }

    @Test
    void anIpv6LiteralEntryMatchesWithAndWithoutBracketsAndWithAPort() {
        for (String entry : new String[] {"::1", "[::1]", "[::1]:8443", "[::1],other.test"}) {
            ProxyChoice choice =
                    fromVariables(
                            "https_proxy", "http://proxy.example.org:3128", "no_proxy", entry);
            assertEquals(Proxy.Type.DIRECT, only(choice, "https://[::1]:8443/x").type(), entry);
        }
        ProxyChoice other =
                fromVariables(
                        "https_proxy", "http://proxy.example.org:3128", "no_proxy", "[::2]:8443");
        assertEquals(Proxy.Type.HTTP, only(other, "https://[::1]:8443/x").type());
    }

    @Test
    void lowerCaseNoProxyWinsOverUpperCase() {
        ProxyChoice choice =
                fromVariables(
                        "https_proxy", "http://proxy.example.org:3128",
                        "no_proxy", "other.test",
                        "NO_PROXY", "example.org");
        assertEquals(Proxy.Type.HTTP, only(choice, TARGET.toString()).type());
        choice =
                fromVariables(
                        "https_proxy", "http://proxy.example.org:3128", "NO_PROXY", "example.org");
        assertEquals(Proxy.Type.DIRECT, only(choice, TARGET.toString()).type());
    }

    @Test
    void httpsProxySchemeIsRefused() {
        OcxProvisionException thrown =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                fromVariables(
                                        "https_proxy", "https://user:pass@proxy.secret.test:443"));
        assertEquals(OcxProvisionException.Kind.PROXY, thrown.getKind());
        assertNull(thrown.getCause());
        assertFalse(message(thrown).contains("pass"), message(thrown));
        assertFalse(message(thrown).contains("proxy.secret.test"), message(thrown));
        assertTrue(message(thrown).contains("https_proxy"), message(thrown));
    }

    @Test
    void otherSchemeIsRefusedWithoutTheValue() {
        OcxProvisionException thrown =
                assertThrows(
                        OcxProvisionException.class,
                        () ->
                                fromVariables(
                                        "ALL_PROXY", "socks5://u:hunter2@socks.secret.test:1080"));
        assertEquals(OcxProvisionException.Kind.PROXY, thrown.getKind());
        assertNull(thrown.getCause());
        assertFalse(message(thrown).contains("socks5"), message(thrown));
        assertFalse(message(thrown).contains("hunter2"), message(thrown));
        assertFalse(message(thrown).contains("socks.secret.test"), message(thrown));
        assertTrue(message(thrown).contains("ALL_PROXY"), message(thrown));
    }

    @Test
    void unparsableValueNamesOnlyTheVariable() {
        for (String bad : new String[] {"http://pro xy:3128/sec ret", "http://:3128", "%%%"}) {
            OcxProvisionException thrown =
                    assertThrows(
                            OcxProvisionException.class,
                            () -> fromVariables("HTTPS_PROXY", bad),
                            bad);
            assertEquals(OcxProvisionException.Kind.PROXY, thrown.getKind(), bad);
            assertNull(thrown.getCause(), bad);
            assertTrue(message(thrown).contains("HTTPS_PROXY"), message(thrown));
            assertFalse(message(thrown).contains("3128"), message(thrown));
            assertFalse(message(thrown).contains("sec"), message(thrown));
        }
    }

    @Test
    void toStringNeverHoldsCredentials() {
        ProxyChoice choice =
                fromVariables("https_proxy", "http://alice:s3cret@proxy.example.org:3128");
        assertFalse(choice.toString().contains("s3cret"));
        assertFalse(choice.toString().contains("proxy.example.org"));
    }

    @Test
    void jvmPropertiesNamedByTheChoiceAreTheDocumentedOnes() {
        assertTrue(ProxyChoice.JVM_PROPERTIES.contains("https.proxyHost"));
        assertTrue(ProxyChoice.JVM_PROPERTIES.contains("https.proxyPassword"));
        assertEquals(6, ProxyChoice.JVM_PROPERTIES.size());
    }
}
