package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.Authenticator;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** C-222: the credential, no-proxy and refusal edges of the proxy choice that the main tests leave. */
class ProxyChoiceCoverageTest {
    private static ProxyChoice variable(String url) {
        return variable(url, "");
    }

    private static ProxyChoice variable(String url, String noProxy) {
        Map<String, String> variables = new HashMap<>();
        variables.put("https_proxy", url);
        variables.put("no_proxy", noProxy);
        return ProxyChoice.choose(Map.of(), ProvisionEnvironment.of(variables, false));
    }

    private static ProxyChoice property(Map<String, String> properties) {
        return ProxyChoice.choose(properties, ProvisionEnvironment.of(Map.of(), false));
    }

    private static boolean bypassed(ProxyChoice choice, String url) {
        return choice.selector().select(URI.create(url)).get(0).equals(Proxy.NO_PROXY);
    }

    private static PasswordAuthentication ask(@Nullable Authenticator authenticator) {
        return Objects.requireNonNull(authenticator)
                .requestPasswordAuthenticationInstance(
                        "proxy.example.org",
                        null,
                        3128,
                        "http",
                        "realm",
                        "basic",
                        null,
                        Authenticator.RequestorType.PROXY);
    }

    @Test
    void aJvmUserWithoutAPasswordAsksWithAnEmptyOne() {
        ProxyChoice choice =
                property(Map.of("https.proxyHost", "p.example.org", "https.proxyUser", "alice"));
        PasswordAuthentication answer = ask(choice.authenticator());
        assertEquals("alice", answer.getUserName());
        assertEquals(0, answer.getPassword().length);
        assertTrue(choice.toString().contains("credentials"));
    }

    @Test
    void anEmptyJvmUserMeansNoCredentials() {
        ProxyChoice choice =
                property(Map.of("https.proxyHost", "p.example.org", "https.proxyUser", ""));
        assertNull(choice.authenticator());
        assertTrue(choice.toString().contains("no credentials"));
    }

    @Test
    void aUserWithoutAColonHasAnEmptyPassword() {
        ProxyChoice choice = variable("http://alice@p.example.org:3128");
        PasswordAuthentication answer = ask(choice.authenticator());
        assertEquals("alice", answer.getUserName());
        assertEquals(0, answer.getPassword().length);
    }

    @Test
    void aUserAndAPasswordAreSplitAtTheFirstColon() {
        ProxyChoice choice = variable("http://alice:s3:cret@p.example.org");
        PasswordAuthentication answer = ask(choice.authenticator());
        assertEquals("alice", answer.getUserName());
        assertEquals("s3:cret", new String(answer.getPassword()));
    }

    @Test
    void anEmptyUserinfoMeansNoCredentials() {
        assertNull(variable("http://@p.example.org:3128").authenticator());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ftp://p.example.org", "//p.example.org", "http:///only-a-path"})
    void aVariableThatIsNotAnHttpProxyUrlIsRefused(String value) {
        OcxProvisionException e = assertThrows(OcxProvisionException.class, () -> variable(value));
        assertEquals(OcxProvisionException.Kind.PROXY, e.getKind());
    }

    @Test
    void theBypassListAcceptsWildcardsDotsPortsAndEmptyEntries() {
        ProxyChoice choice =
                variable(
                        "http://p.example.org:3128",
                        "*.corp.example, ,.legacy.example,exact.example:8080,::1,,");
        assertTrue(bypassed(choice, "https://a.corp.example/x"));
        assertTrue(bypassed(choice, "https://legacy.example/x"));
        assertTrue(bypassed(choice, "https://exact.example/x"));
        assertEquals(
                Proxy.Type.HTTP,
                choice.selector().select(URI.create("https://other.example/x")).get(0).type());
    }

    @Test
    void aStarBypassesEverything() {
        assertTrue(bypassed(variable("http://p.example.org", "*"), "https://anything.example/"));
    }

    @Test
    void aUriWithoutAHostGoesThroughTheProxy() {
        ProxySelector selector = variable("http://p.example.org", "*").selector();
        assertNotNull(selector.select(URI.create("mailto:someone@example.org")));
        assertEquals(
                Proxy.Type.HTTP,
                selector.select(URI.create("mailto:someone@example.org")).get(0).type());
    }
}
