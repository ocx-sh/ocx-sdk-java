package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.net.ssl.SSLContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.support.TestPki;

/** C-216: the CA bundle is a path or inline PEM, replaces the roots, and refuses anything unusable. */
class PemTest {
    private static final String KEY_BLOCK =
            "-----BEGIN PRIVATE KEY-----\nAAAA\n-----END PRIVATE KEY-----\n";

    private static String refused(String bundle) {
        OcxProvisionException thrown =
                assertThrows(OcxProvisionException.class, () -> Pem.context(bundle));
        assertEquals(OcxProvisionException.Kind.CA_BUNDLE, thrown.getKind());
        return String.valueOf(thrown.getMessage());
    }

    @Test
    void inlinePemBuildsAContext() {
        SSLContext context = Pem.context(TestPki.get().caPemText());
        assertNotNull(context);
        assertEquals("TLS", context.getProtocol());
    }

    @Test
    void aFilePathBuildsAContext() {
        assertNotNull(Pem.context(TestPki.get().caPem().toString()));
    }

    @Test
    void commentsBeforeAndBetweenBlocksAreIgnored() {
        String text = "# the corporate root\nsubject=CN=Test CA\n\n" + TestPki.get().caPemText();
        assertNotNull(Pem.context(text));
    }

    @Test
    void otherBlockTypesAreIgnored() {
        assertNotNull(Pem.context(KEY_BLOCK + TestPki.get().caPemText()));
    }

    @Test
    void onlyOtherBlocksIsZeroCertificates() {
        assertTrue(refused(KEY_BLOCK).contains("no certificate"));
    }

    @Test
    void textWithoutBeginIsTakenForAPathAndFails(@TempDir Path dir) {
        refused(dir.resolve("absent.pem").toString());
    }

    @Test
    void anEmptyFileIsZeroCertificates(@TempDir Path dir) throws IOException {
        Path file = Files.writeString(dir.resolve("empty.pem"), "");
        refused(file.toString());
    }

    @Test
    void aBadBlockIsRefused() {
        refused("-----BEGIN CERTIFICATE-----\nbm90IGEgY2VydA==\n-----END CERTIFICATE-----\n");
    }

    @Test
    void aBlockWithoutEndIsRefused() {
        String text = TestPki.get().caPemText();
        refused(text.substring(0, text.indexOf("-----END")));
    }

    @Test
    void aFileOverTheCapIsRefused(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("big.pem");
        Files.write(file, new byte[4 * 1024 * 1024 + 1]);
        assertTrue(refused(file.toString()).contains("larger"));
    }

    @Test
    void aFileAtTheCapIsReadNotRefusedForSize(@TempDir Path dir) throws IOException {
        String text = TestPki.get().caPemText();
        byte[] padding = new byte[4 * 1024 * 1024 - text.length()];
        java.util.Arrays.fill(padding, (byte) '\n');
        Path file = dir.resolve("edge.pem");
        Files.write(file, padding);
        Files.writeString(file, text, java.nio.file.StandardOpenOption.APPEND);
        assertEquals(4 * 1024 * 1024, Files.size(file));
        assertNotNull(Pem.context(file.toString()));
    }

    @Test
    void aDirectoryIsRefused(@TempDir Path dir) {
        refused(dir.toString());
    }

    @Test
    void windowsLineEndingsAreAccepted() {
        assertNotNull(Pem.context(TestPki.get().caPemText().replace("\n", "\r\n")));
    }
}
