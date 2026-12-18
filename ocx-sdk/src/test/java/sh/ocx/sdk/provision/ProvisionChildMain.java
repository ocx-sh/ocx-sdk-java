package sh.ocx.sdk.provision;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Map;

/**
 * A child JVM of {@code ProvisionTest.parallelInstallersConverge}. Arguments: the CA bundle path, the manifest URL and
 * the cache root. It prints {@code READY}, waits for one line on its input so the parent releases every installer
 * together, calls {@code Provision.download} and prints {@code RESULT <path>} or {@code RESULT FAILED <kind> <message>},
 * and exits 0.
 */
final class ProvisionChildMain {
    private ProvisionChildMain() {}

    public static void main(String[] args) throws IOException {
        ProvisionOptions options =
                ProvisionOptions.defaults()
                        .withCaBundle(args[0])
                        .withDistUrl(args[1])
                        .withCacheDir(Path.of(args[2]))
                        .withEnvironment(Map.of("PATH", ""));
        System.out.println("READY");
        System.out.flush();
        new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8)).readLine();
        String result;
        try {
            result = "RESULT " + Provision.download(options).getPath();
        } catch (OcxProvisionException e) {
            result =
                    "RESULT FAILED "
                            + e.getKind()
                            + " "
                            + String.valueOf(e.getMessage()).replace('\n', ' ');
        }
        System.out.println(result);
        System.out.flush();
        System.exit(0);
    }
}
