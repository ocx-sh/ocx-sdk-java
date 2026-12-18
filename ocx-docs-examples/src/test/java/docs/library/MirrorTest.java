package docs.library;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docs.DocExample;
import docs.support.LoopbackDist;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.Provision;

/**
 * The provide-mirror example downloads the binary under test from a local https server. The manifest names an
 * address that resolves nowhere, so a download that succeeds took its archive from the mirror path. Each run counts one
 * manifest request and one mirror request.
 */
@Tag("docs")
class MirrorTest {

    private static final Pattern LINE = Pattern.compile("DOWNLOAD 0\\.7\\.\\d+.*");

    @TempDir Path work;

    private void download(String language, String className) throws Exception {
        Path binary = Path.of(System.getenv("OCX_BINARY_PIN"));
        try (LoopbackDist dist = LoopbackDist.start(work.resolve("dist"), binary, Provision.testedOcx())) {
            System.setProperty("docs.dist", dist.distUrl());
            System.setProperty("docs.mirror", dist.mirrorUrl());
            System.setProperty("docs.ca", dist.caPem().toString());
            System.setProperty("docs.cache", work.resolve("cache").toString());
            String output = DocExample.capture(language, className).strip();
            assertTrue(LINE.matcher(output).matches(), "unexpected output: " + output);
            assertEquals(1, dist.manifestRequests(), "manifest requests");
            assertEquals(1, dist.mirrorRequests(), "mirror requests");
        } finally {
            for (String name : new String[] {"docs.dist", "docs.mirror", "docs.ca", "docs.cache"}) {
                System.clearProperty(name);
            }
        }
    }

    @Test
    void java() {
        DocExample.run("provide-mirror-java", () -> download("java", "ProvideMirror"));
    }
}
