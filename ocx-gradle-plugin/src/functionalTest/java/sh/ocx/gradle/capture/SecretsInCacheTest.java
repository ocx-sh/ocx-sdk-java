package sh.ocx.gradle.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * A secret never reaches a file of the configuration cache directory. The build reads a capture at configuration and an
 * environment report at execution, with an ambient registry token and a secret that the session refuses. The search
 * reads the bytes of every file below {@code .gradle/configuration-cache}; a second build plants a token in the entry
 * on purpose and the same search finds it.
 */
@Tag("configuration-cache")
@Timeout(1800)
class SecretsInCacheTest {
    /** Gradle encrypts an entry by default, which hides every byte from the search; the name differs by version. */
    private static final String PLAIN_ENTRY =
            "-Dorg.gradle.internal.configuration-cache.encryption=false";

    private static final String PLAIN_ENTRY_FLOOR =
            "-Dorg.gradle.configuration-cache.internal.encryption=false";

    private static final String TOKEN_NAME = "OCX_AUTH_EXAMPLE_COM_TOKEN";

    private static final String CHECKS =
            """

            val report = ocx.environment(ocx.launcherFor("jq"))
            tasks.register("showEnv") {
                val count = report.map { it.entries.size }
                doLast { println("entries=${count.get()}") }
            }
            val refused = runCatching {
                ocx.session { put(sh.ocx.sdk.PublicEnv.OCX_ANNOUNCE_TOKEN, "@@SECRET@@") }
            }.isFailure
            println("session-refused=$refused")
            // Read at configuration, so the report is stored in the entry.
            println("configured=" + report.get().entries.size)
            """;

    private static final String LEAK =
            """

            ocx.capture {
                launcher = ocx.launcherFor("jq")
                args = listOf("--version")
                args.add(providers.environmentVariable("@@SECRET@@"))
            }.standardOutput.asText.get()
            """;

    @Test
    void noSecretIsStoredInTheEntry() throws IOException {
        String stdoutMark = "stdout-mark-" + UUID.randomUUID();
        String envMark = "env-mark-" + UUID.randomUUID();
        String ambientSecret = "ambient-secret-" + UUID.randomUUID();
        String announceSecret = "announce-secret-" + UUID.randomUUID();
        String sessionSecret = "session-secret-" + UUID.randomUUID();
        FixtureProject project = project(stdoutMark, envMark);
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts") + CHECKS.replace("@@SECRET@@", sessionSecret));
        Map<String, String> environment =
                Map.of(TOKEN_NAME, ambientSecret, "OCX_ANNOUNCE_TOKEN", announceSecret);

        BuildResult built =
                FunctionalSupport.build(
                        project.dir(),
                        environment,
                        "showEnv",
                        "--configuration-cache",
                        PLAIN_ENTRY,
                        PLAIN_ENTRY_FLOOR);

        assertTrue(
                built.getOutput().contains("Configuration cache entry stored."), built.getOutput());
        assertTrue(built.getOutput().contains("captured=" + stdoutMark), built.getOutput());
        assertTrue(built.getOutput().contains("session-refused=true"), built.getOutput());
        Path cache = project.path(".gradle/configuration-cache");
        // The marks are stored values of the capture and the report, so the search can find a
        // value.
        assertFalse(
                CacheFiles.filesHolding(cache, stdoutMark).isEmpty(),
                "the capture is not in the entry");
        assertFalse(
                CacheFiles.filesHolding(cache, envMark).isEmpty(),
                "the report is not in the entry");
        for (String secret : List.of(ambientSecret, announceSecret, sessionSecret)) {
            assertEquals(
                    List.of(), CacheFiles.filesHolding(cache, secret), "a secret is in the entry");
        }
    }

    @Test
    void anAmbientValueThatReachesAParameterIsFound() throws IOException {
        String ambientSecret = "ambient-secret-" + UUID.randomUUID();
        FixtureProject project = project("out", "env");
        project.write(
                "build.gradle.kts",
                project.read("build.gradle.kts") + LEAK.replace("@@SECRET@@", TOKEN_NAME));

        BuildResult built =
                FunctionalSupport.build(
                        project.dir(),
                        Map.of(TOKEN_NAME, ambientSecret),
                        "help",
                        "--configuration-cache",
                        PLAIN_ENTRY,
                        PLAIN_ENTRY_FLOOR);

        assertTrue(
                built.getOutput().contains("Configuration cache entry stored."), built.getOutput());
        assertFalse(
                CacheFiles.filesHolding(project.path(".gradle/configuration-cache"), ambientSecret)
                        .isEmpty(),
                "the search did not find a token that the build stored");
    }

    private static FixtureProject project(String stdoutMark, String envMark) {
        FixtureProject project = FixtureProject.create("kts-capture");
        project.write("out.txt", stdoutMark + "\n");
        project.write("ocx.toml", project.read("ocx.toml").replace("plugin-fixture", envMark));
        return project;
    }
}
