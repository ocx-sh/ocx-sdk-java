package sh.ocx.gradle.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.provision.Source;

/** The parsing of the {@code sh.ocx.download.*} properties, and what each of them lets the library see. */
class DownloadSettingsTest {
    @TempDir Path tmp;

    private static Map<String, String> raw(String... pairs) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put("sh.ocx.download." + pairs[i], pairs[i + 1]);
        }
        return map;
    }

    private static DownloadSettings of(Map<String, String> raw) {
        DownloadSettings.Parsed parsed = DownloadSettings.parse(raw);
        assertNull(parsed.problem());
        return parsed.settings();
    }

    private static String problem(Map<String, String> raw) {
        String problem = DownloadSettings.parse(raw).problem();
        assertNotNull(problem);
        return problem;
    }

    private String absolute() {
        return tmp.resolve("ca.pem").toString();
    }

    @Test
    void aDownloadReceivesEveryPropertyThatIsSet() {
        DownloadSettings settings =
                of(
                        raw(
                                "version", "0.7.1",
                                "channel", "next",
                                "minVersion", "0.7.0",
                                "distUrl", "https://dist.example/dist.json",
                                "mirrorUrl", "https://mirror.example",
                                "caBundle", absolute(),
                                "force", "true"));

        String options = settings.forDownload(ProvisionOptions.defaults()).toString();

        assertEquals(
                "ProvisionOptions{version=0.7.1, channel=NEXT, distUrl=https://dist.example/dist.json,"
                        + " mirrorUrl=https://mirror.example, caBundle=set, minVersion=0.7.0, force=true}",
                options);
    }

    @Test
    void aDiscoveryReceivesOnlyTheTwoVersionValues() {
        DownloadSettings settings =
                of(
                        raw(
                                "version", "0.7.1",
                                "minVersion", "0.7.0",
                                "distUrl", "https://dist.example/dist.json",
                                "force", "true"));

        assertEquals(
                "ProvisionOptions{version=0.7.1, minVersion=0.7.0}",
                settings.forDiscovery(ProvisionOptions.defaults()).toString());
    }

    @Test
    void aBlankOrMissingPropertyNeverReachesASetter() {
        Map<String, String> blank =
                raw("version", "", "channel", "  ", "distUrl", " ", "caBundle", "", "force", "");

        assertEquals(
                "ProvisionOptions{}",
                of(blank).forDownload(ProvisionOptions.defaults()).toString());
        assertEquals(
                "ProvisionOptions{}",
                DownloadSettings.none().forDownload(ProvisionOptions.defaults()).toString());
    }

    @Test
    void theChannelIsReadWithoutRegardToCase() {
        assertEquals(
                "ProvisionOptions{channel=STABLE}",
                of(raw("channel", "Stable")).forDownload(ProvisionOptions.defaults()).toString());
    }

    @Test
    void anUnknownChannelNamesThePropertyAndTheAllowedValues() {
        String problem = problem(raw("channel", "nightly"));

        assertTrue(problem.contains("sh.ocx.download.channel"), problem);
        assertTrue(problem.contains("stable, next"), problem);
        assertTrue(problem.contains("nightly"), problem);
    }

    @Test
    void theVersionIsAnExactVersionAndNeverAChannelWord() {
        for (String word : new String[] {"latest", "latest-next", " latest "}) {
            String problem = problem(raw("version", word));

            assertTrue(problem.contains("sh.ocx.download.version"), problem);
            assertTrue(problem.contains("sh.ocx.download.channel"), problem);
        }
        assertEquals(
                "ProvisionOptions{version=latest-nightly}",
                of(raw("version", "latest-nightly"))
                        .forDiscovery(ProvisionOptions.defaults())
                        .toString());
    }

    @Test
    void everyValueIsStrippedOnce() {
        DownloadSettings settings =
                of(
                        raw(
                                "version",
                                "0.7.0 ",
                                "minVersion",
                                "\t0.6.0\n",
                                "distUrl",
                                " https://d.example "));

        assertEquals(
                "ProvisionOptions{version=0.7.0, distUrl=https://d.example, minVersion=0.6.0}",
                settings.forDownload(ProvisionOptions.defaults()).toString());
    }

    @Test
    void aMisspelledKeyUnderThePrefixNamesTheKeyAndTheAllowedNames() {
        for (String key : new String[] {"minversion", "mirrorURL", "", "extra.deep"}) {
            String problem = problem(raw(key, "x"));

            assertTrue(problem.contains("'sh.ocx.download." + key + "'"), problem);
            for (String allowed :
                    new String[] {
                        "version",
                        "channel",
                        "minVersion",
                        "distUrl",
                        "mirrorUrl",
                        "caBundle",
                        "force"
                    }) {
                assertTrue(problem.contains("sh.ocx.download." + allowed), problem);
            }
        }
    }

    @Test
    void aKeyOutsideThePrefixIsIgnored() {
        Map<String, String> other = new LinkedHashMap<>();
        other.put("sh.ocx.downloadX", "1");
        other.put("sh.ocx.download", "true");

        assertNull(DownloadSettings.parse(other).problem());
    }

    @Test
    void aForceValueThatIsNeitherTrueNorFalseNamesTheProperty() {
        String problem = problem(raw("force", "yes"));

        assertTrue(problem.contains("sh.ocx.download.force"), problem);
        assertEquals(
                "ProvisionOptions{force=false}",
                of(raw("force", "FALSE")).forDownload(ProvisionOptions.defaults()).toString());
    }

    @Test
    void aRelativeCaBundleNamesThePropertyAndTheWorkingDirectory() {
        String problem = problem(raw("caBundle", "certs/ca.pem"));

        assertTrue(problem.contains("sh.ocx.download.caBundle"), problem);
        assertTrue(problem.contains("absolute"), problem);
    }

    @Test
    void aPemTextIsAcceptedAsTheCaBundle() {
        String pem = "-----BEGIN CERTIFICATE-----\nAAAA\n-----END CERTIFICATE-----\n";

        DownloadSettings settings = of(raw("caBundle", pem));

        assertEquals(pem.strip(), settings.handoff(Source.CACHE, name -> null));
    }

    @Test
    void theHandoffComesFromThePropertyBeforeTheInstallerVariable() {
        DownloadSettings settings = of(raw("caBundle", absolute()));

        Map<String, String> daemon = Map.of("OCX_INSTALL_CA_BUNDLE", "/from/the/variable/ca.pem");

        assertEquals(absolute(), settings.handoff(Source.CACHE, daemon::get));
    }

    @Test
    void theHandoffFallsBackToTheInstallerVariable() {
        Map<String, String> daemon = Map.of("OCX_INSTALL_CA_BUNDLE", absolute());

        assertEquals(absolute(), DownloadSettings.none().handoff(Source.CACHE, daemon::get));
    }

    @Test
    void aDaemonValueOfExtraCaCertsWinsOverTheHandoff() {
        Map<String, String> daemon = Map.of("OCX_EXTRA_CA_CERTS", "/daemon/ca.pem");
        DownloadSettings settings = of(raw("caBundle", absolute()));

        assertNull(settings.handoff(Source.CACHE, daemon::get));
    }

    @Test
    void anEmptyDaemonValueOfExtraCaCertsCountsAsUnset() {
        Map<String, String> daemon = Map.of("OCX_EXTRA_CA_CERTS", "");
        DownloadSettings settings = of(raw("caBundle", absolute()));

        assertEquals(absolute(), settings.handoff(Source.CACHE, daemon::get));
    }

    @Test
    void onlyABinaryFromThePluginCacheGetsTheHandoff() {
        DownloadSettings settings = of(raw("caBundle", absolute()));

        for (Source source : Source.values()) {
            if (source != Source.CACHE) {
                assertNull(settings.handoff(source, name -> null), source.toString());
            }
        }
    }

    @Test
    void noBundleMeansNoHandoff() {
        assertNull(DownloadSettings.none().handoff(Source.CACHE, name -> null));
        assertNull(DownloadSettings.none().handoff(Source.CACHE, name -> ""));
    }
}
