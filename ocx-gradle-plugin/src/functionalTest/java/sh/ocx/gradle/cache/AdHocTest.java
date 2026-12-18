package sh.ocx.gradle.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;

/**
 * The ad-hoc mode: an identifier with no digest or a short one fails the configuration and starts no process, and a
 * digest-pinned task runs and is up to date on the second run. Both run on the Kotlin and the Groovy build script.
 */
@Timeout(1800)
class AdHocTest {

    private static final String REMEDY = "ocx package inspect --resolve";

    @ParameterizedTest
    @ValueSource(strings = {"kts-basic", "groovy-basic"})
    void unpinnedIdentifierIsRefused(String fixture, @TempDir Path tmp) throws Exception {
        assumeFalse(
                System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win"),
                "the recording ocx is a sh script; a Windows run is covered by the deep tier");
        Path emptyPath = Files.createDirectory(tmp.resolve("no-ocx-on-path"));
        RecordingOcx recorder =
                RecordingOcx.create(
                        Files.createDirectory(tmp.resolve("recorder")),
                        Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY")));
        Map<String, String> env = Map.of("PATH", emptyPath.toString());
        String script = fixture.startsWith("kts") ? "build.gradle.kts" : "build.gradle";
        String quote = fixture.startsWith("kts") ? "\"" : "'";

        for (String identifier :
                List.of("ocx.sh/jqlang/jq:1.8.2", "ocx.sh/jqlang/jq:1.8.2@sha256:abcd1234")) {
            FixtureProject project = FixtureProject.create(fixture);
            project.write(
                    script,
                    project.read(script)
                            + "\nocx.launcherForPackage("
                            + quote
                            + identifier
                            + quote
                            + ")\n");
            BuildResult result =
                    FunctionalSupport.buildAndFail(
                            project.dir(), env, "help", "-Psh.ocx.binary=" + recorder.binary());

            String output = result.getOutput();
            assertTrue(output.contains(identifier), identifier + ": " + output);
            assertTrue(output.contains(REMEDY), identifier + ": " + output);
        }
        assertEquals(List.of(), recorder.calls().stream().filter(c -> !c.isBlank()).toList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"kts-basic", "groovy-basic"})
    void aDigestPinnedTaskRunsAndIsUpToDateTheSecondTime(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);

        BuildResult first = FunctionalSupport.build(project.dir(), "prettyAdHoc");
        BuildResult second = FunctionalSupport.build(project.dir(), "prettyAdHoc");

        FunctionalSupport.assertExecuted(first, ":prettyAdHoc");
        assertTrue(
                project.read("build/pretty-adhoc.json").contains("\"a\""),
                "jq -S wrote the keys of src/data.json");
        FunctionalSupport.assertUpToDate(second, ":prettyAdHoc");
    }
}
