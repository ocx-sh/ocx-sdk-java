package sh.ocx.sdk.provision;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.ArrayList;
import java.util.List;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/** The CA bundle of a download: a file path or inline PEM text that replaces the trust roots (design 9.2). */
final class Pem {
    private static final int CAP = 4 * 1024 * 1024;
    private static final String BEGIN = "-----BEGIN ";
    private static final String END = "-----END ";
    private static final String DASHES = "-----";
    private static final String CERTIFICATE = "CERTIFICATE";

    private Pem() {}

    /**
     * Builds the TLS context that trusts exactly the certificates of the bundle.
     *
     * @param pathOrPem a file path read with a 4 MiB cap, or PEM text that contains {@code -----BEGIN}
     * @return the context
     * @throws OcxProvisionException kind {@code CA_BUNDLE} for an unreadable file, a bad block or zero certificates
     */
    static SSLContext context(String pathOrPem) {
        String text = pathOrPem.contains(BEGIN) ? pathOrPem : read(pathOrPem);
        List<Certificate> certificates = certificates(text);
        if (certificates.isEmpty()) {
            throw OcxProvisionException.caBundle("it holds no certificate", null);
        }
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(null, null);
            for (int i = 0; i < certificates.size(); i++) {
                store.setCertificateEntry("ca" + i, certificates.get(i));
            }
            TrustManagerFactory managers = TrustManagerFactory.getInstance("PKIX");
            managers.init(store);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers.getTrustManagers(), null);
            return context;
        } catch (IOException | GeneralSecurityException e) {
            throw OcxProvisionException.caBundle("the certificates cannot be trusted", e);
        }
    }

    private static String read(String file) {
        try (InputStream in = Files.newInputStream(Path.of(file))) {
            byte[] bytes = in.readNBytes(CAP + 1);
            if (bytes.length > CAP) {
                throw OcxProvisionException.caBundle(
                        "the file is larger than " + CAP + " bytes", null);
            }
            return new String(bytes, StandardCharsets.ISO_8859_1);
        } catch (IOException | InvalidPathException e) {
            throw OcxProvisionException.caBundle("the file cannot be read", e);
        }
    }

    private static List<Certificate> certificates(String text) {
        List<Certificate> found = new ArrayList<>();
        CertificateFactory factory;
        try {
            factory = CertificateFactory.getInstance("X.509");
        } catch (GeneralSecurityException e) {
            throw OcxProvisionException.caBundle("the JDK has no X.509 factory", e);
        }
        String label = null;
        StringBuilder block = new StringBuilder();
        for (String raw : (Iterable<String>) text.lines()::iterator) {
            String line = raw.strip();
            if (label == null) {
                if (line.startsWith(BEGIN)
                        && line.endsWith(DASHES)
                        && line.length() > BEGIN.length() + 5) {
                    label = line.substring(BEGIN.length(), line.length() - DASHES.length());
                    block.setLength(0);
                    block.append(line).append('\n');
                }
                continue;
            }
            block.append(line).append('\n');
            if (line.equals(END + label + DASHES)) {
                if (label.equals(CERTIFICATE)) {
                    found.add(decode(factory, block.toString()));
                }
                label = null;
            }
        }
        if (label != null) {
            throw OcxProvisionException.caBundle("a " + label + " block has no end line", null);
        }
        return found;
    }

    private static Certificate decode(CertificateFactory factory, String block) {
        try {
            return factory.generateCertificate(
                    new ByteArrayInputStream(block.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException e) {
            throw OcxProvisionException.caBundle("a certificate block is malformed", e);
        }
    }
}
