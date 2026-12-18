package sh.ocx.sdk.provision;

import java.net.URI;
import java.util.Map;

/**
 * A child JVM of {@code ProvisionNetTest.tunnelingPropertyIsReadOnce}. Arguments: {@code before} or {@code after}, the
 * CA bundle path, the https URL and the proxy URL. It builds the https client of a download and fetches the URL
 * through the proxy. {@code after} sets {@code jdk.http.auth.tunneling.disabledSchemes} to the empty value once the
 * client exists, {@code before} sets it ahead of the client as the positive control. It prints one line,
 * {@code RESULT <kind> <status> <cause chain>}, and exits 0.
 */
final class ProvisionNetChildMain {
    private static final String PROPERTY = "jdk.http.auth.tunneling.disabledSchemes";
    private static final long CAP = 1L << 20;

    private ProvisionNetChildMain() {}

    public static void main(String[] args) {
        boolean before = "before".equals(args[0]);
        ProvisionOptions options =
                ProvisionOptions.defaults()
                        .withCaBundle(args[1])
                        .withDistUrl(args[2])
                        .withEnvironment(Map.of("HTTPS_PROXY", args[3]));
        String result;
        if (before) {
            System.setProperty(PROPERTY, "");
        }
        try (Transport transport = Transport.create(Resolved.of(options), delay -> {})) {
            if (!before) {
                System.setProperty(PROPERTY, "");
            }
            Fetch.toBytes(transport, URI.create(args[2]), CAP);
            result = "RESULT FETCHED 0 ";
        } catch (OcxProvisionException e) {
            result = "RESULT " + e.getKind() + " " + e.getStatus() + " " + causes(e);
        }
        System.out.println(result);
        System.out.flush();
        System.exit(0);
    }

    private static String causes(Throwable failure) {
        StringBuilder chain = new StringBuilder();
        for (Throwable t = failure.getCause(); t != null; t = t.getCause()) {
            chain.append(t.getClass().getName()).append('[').append(t.getMessage()).append("] ");
        }
        return chain.toString().replace('\n', ' ').replace('\r', ' ');
    }
}
