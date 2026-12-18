package sh.ocx.sdk.provision.support;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * A throwaway certificate authority and a server certificate for {@code localhost} and {@code 127.0.0.1}, made once
 * per test JVM with the JDK's own {@code keytool}. The files live in a temporary directory that the JVM removes at
 * exit.
 */
public final class TestPki {
    private static final char[] PASSWORD = "changeit".toCharArray();
    private static final String SAN = "san=dns:localhost,ip:127.0.0.1";

    private static final class Holder {
        static final TestPki INSTANCE = create();
    }

    private final Path directory;

    private TestPki(Path directory) {
        this.directory = directory;
    }

    /**
     * Returns the PKI of this test JVM, creating it on first use.
     *
     * @return the PKI
     */
    public static TestPki get() {
        return Holder.INSTANCE;
    }

    /**
     * Returns the PEM file of the authority certificate.
     *
     * @return the path of {@code ca.pem}
     */
    public Path caPem() {
        return directory.resolve("ca.pem");
    }

    /**
     * Returns the PEM file of the server certificate followed by the authority certificate.
     *
     * @return the path of {@code chain.pem}
     */
    public Path chainPem() {
        return directory.resolve("chain.pem");
    }

    /**
     * Returns the text of {@link #caPem()}.
     *
     * @return the PEM text
     */
    public String caPemText() {
        try {
            return Files.readString(caPem());
        } catch (IOException e) {
            throw new IllegalStateException("cannot read " + caPem(), e);
        }
    }

    /**
     * Returns the PKCS12 store that holds the server key and its chain.
     *
     * @return the path of {@code server.p12}
     */
    public Path serverStore() {
        return directory.resolve("server.p12");
    }

    /**
     * Returns the password of the stores.
     *
     * @return a new copy of the password
     */
    public char[] storePassword() {
        return PASSWORD.clone();
    }

    /**
     * Returns a server context over the server store.
     *
     * @return a TLS context with the server key
     */
    public SSLContext serverContext() {
        try {
            KeyStore store = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(serverStore())) {
                store.load(in, PASSWORD);
            }
            KeyManagerFactory keys =
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            keys.init(store, PASSWORD);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(keys.getKeyManagers(), null, null);
            return context;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot build the server context", e);
        }
    }

    /**
     * Returns a client context that trusts exactly the authority in {@link #caPem()}, read through the JDK's own
     * certificate factory and not through the code under test.
     *
     * @return a TLS context
     */
    public SSLContext clientTrusting() {
        return clientTrustingPem(caPemText());
    }

    /**
     * Returns a client context that trusts exactly the certificates of the given PEM text.
     *
     * @param pem PEM text with one or more certificates
     * @return a TLS context
     * @throws IllegalStateException when the text holds no certificate
     */
    public static SSLContext clientTrustingPem(String pem) {
        try {
            CertificateFactory factory = CertificateFactory.getInstance("X.509");
            Collection<? extends Certificate> certificates =
                    factory.generateCertificates(
                            new ByteArrayInputStream(pem.getBytes(StandardCharsets.US_ASCII)));
            if (certificates.isEmpty()) {
                throw new IllegalStateException("the PEM text holds no certificate");
            }
            KeyStore trust = KeyStore.getInstance("PKCS12");
            trust.load(null, null);
            int index = 0;
            for (Certificate certificate : certificates) {
                trust.setCertificateEntry("ca" + index++, certificate);
            }
            TrustManagerFactory managers =
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            managers.init(trust);
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, managers.getTrustManagers(), null);
            return context;
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("cannot build the client context", e);
        }
    }

    private static TestPki create() {
        try {
            Path directory = Files.createTempDirectory("ocx-test-pki");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> deleteTree(directory)));
            String ca = directory.resolve("ca.p12").toString();
            String server = directory.resolve("server.p12").toString();
            String csr = directory.resolve("server.csr").toString();
            String signed = directory.resolve("server.cer").toString();
            String caPem = directory.resolve("ca.pem").toString();
            String password = new String(PASSWORD);
            keytool(
                    directory,
                    "-genkeypair",
                    "-alias",
                    "ca",
                    "-keyalg",
                    "RSA",
                    "-keysize",
                    "2048",
                    "-dname",
                    "CN=Test CA",
                    "-ext",
                    "bc:c",
                    "-validity",
                    "3650",
                    "-keystore",
                    ca,
                    "-storetype",
                    "PKCS12",
                    "-storepass",
                    password,
                    "-keypass",
                    password);
            keytool(
                    directory,
                    "-genkeypair",
                    "-alias",
                    "server",
                    "-keyalg",
                    "RSA",
                    "-keysize",
                    "2048",
                    "-dname",
                    "CN=localhost",
                    "-ext",
                    SAN,
                    "-validity",
                    "3650",
                    "-keystore",
                    server,
                    "-storetype",
                    "PKCS12",
                    "-storepass",
                    password,
                    "-keypass",
                    password);
            keytool(
                    directory,
                    "-certreq",
                    "-alias",
                    "server",
                    "-keystore",
                    server,
                    "-storepass",
                    password,
                    "-file",
                    csr,
                    "-ext",
                    SAN);
            keytool(
                    directory,
                    "-gencert",
                    "-alias",
                    "ca",
                    "-keystore",
                    ca,
                    "-storepass",
                    password,
                    "-infile",
                    csr,
                    "-outfile",
                    signed,
                    "-rfc",
                    "-ext",
                    SAN,
                    "-validity",
                    "3650");
            keytool(
                    directory,
                    "-exportcert",
                    "-alias",
                    "ca",
                    "-keystore",
                    ca,
                    "-storepass",
                    password,
                    "-rfc",
                    "-file",
                    caPem);
            keytool(
                    directory,
                    "-importcert",
                    "-alias",
                    "ca",
                    "-file",
                    caPem,
                    "-keystore",
                    server,
                    "-storepass",
                    password,
                    "-noprompt");
            keytool(
                    directory,
                    "-importcert",
                    "-alias",
                    "server",
                    "-file",
                    signed,
                    "-keystore",
                    server,
                    "-storepass",
                    password);
            Files.writeString(
                    directory.resolve("chain.pem"),
                    Files.readString(Path.of(signed)) + Files.readString(Path.of(caPem)));
            return new TestPki(directory);
        } catch (IOException e) {
            throw new IllegalStateException("cannot create the test PKI", e);
        }
    }

    /**
     * Runs the JDK's {@code keytool} with a bounded wait. The output goes to {@code keytool.out} in the given
     * directory, so a hung child never blocks a pipe read, and the child is killed at the end.
     *
     * @param directory a directory the caller owns, for the output file
     * @param arguments the arguments of {@code keytool}
     */
    public static void keytool(Path directory, String... arguments) {
        String executable =
                System.getProperty("os.name").startsWith("Windows") ? "keytool.exe" : "keytool";
        List<String> command = new java.util.ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"), "bin", executable).toString());
        command.addAll(List.of(arguments));
        Path log = directory.resolve("keytool.out");
        Process process = null;
        try {
            process =
                    new ProcessBuilder(command)
                            .redirectErrorStream(true)
                            .redirectOutput(log.toFile())
                            .start();
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                throw new IllegalStateException("keytool timed out: " + arguments[0]);
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException(
                        "keytool " + arguments[0] + " failed: " + Files.readString(log));
            }
        } catch (IOException e) {
            throw new IllegalStateException("cannot run keytool", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("interrupted while running keytool", e);
        } finally {
            if (process != null) {
                process.destroyForcibly();
            }
        }
    }

    private static void deleteTree(Path root) {
        try (var walk = Files.walk(root)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            // A temporary directory the operating system cleans up later.
        }
    }
}
