package sh.ocx.gradle.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * Cache behaviour beyond one task. In a chain, task {@code chained} reads the output file of task {@code pretty}
 * through a provider, so its key holds the bytes {@code pretty} wrote. An edit of {@code ocx.lock} that concerns a tool
 * no task runs still misses the cache of every project-mode launcher, and a package launcher is not affected.
 */
@Timeout(1800)
class ChainTest {

    private static final String KTS = "kts-basic";
    private static final String GROOVY = "groovy-basic";
    private static final String PRETTY = ":pretty";
    private static final String CHAINED = ":chained";
    private static final String AD_HOC = ":prettyAdHoc";
    private static final String DATA = "src/data.json";
    private static final String CACHE = "--build-cache";

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void aChainKeysTheBytesOfTheUpstreamOutput(String fixture) {
        FixtureProject first = chainProject(fixture);
        FunctionalSupport.build(first.dir(), "chained", CACHE);
        assertEquals("[3,1]", first.read("build/chained.json").strip(), "jq .a of the sorted data");

        FixtureProject second = chainProject(fixture);
        CacheTest.shareCache(first, second);
        BuildResult restored = FunctionalSupport.build(second.dir(), "chained", CACHE);
        FunctionalSupport.assertFromCache(restored, PRETTY);
        FunctionalSupport.assertFromCache(restored, CHAINED);
        assertEquals(
                "[3,1]", second.read("build/chained.json").strip(), "the cache restores the bytes");

        BuildResult idle = FunctionalSupport.build(first.dir(), "chained", CACHE);
        FunctionalSupport.assertUpToDate(idle, PRETTY);
        FunctionalSupport.assertUpToDate(idle, CHAINED);

        first.write(DATA, "{\"b\":2,\"a\":[3,1],\"c\":{\"z\":null,\"y\":true}}\n");
        BuildResult sameBytes = FunctionalSupport.build(first.dir(), "chained", CACHE);
        FunctionalSupport.assertExecuted(sameBytes, PRETTY);
        FunctionalSupport.assertUpToDate(sameBytes, CHAINED);

        first.write(DATA, "{\"b\": 1, \"a\": 2, \"c\": 3}\n");
        BuildResult otherBytes = FunctionalSupport.build(first.dir(), "chained", CACHE);
        FunctionalSupport.assertExecuted(otherBytes, PRETTY);
        FunctionalSupport.assertExecuted(otherBytes, CHAINED);
        assertEquals(
                "2",
                first.read("build/chained.json").strip(),
                "the downstream task saw the new bytes");
    }

    @ParameterizedTest
    @ValueSource(strings = {KTS, GROOVY})
    void aLockEditForAnotherToolMissesEveryProjectLauncher(String fixture) {
        FixtureProject project = chainProject(fixture);
        BuildResult stored =
                FunctionalSupport.build(project.dir(), "chained", "prettyAdHoc", CACHE);
        FunctionalSupport.assertExecuted(stored, PRETTY);
        FunctionalSupport.assertExecuted(stored, AD_HOC);
        FunctionalSupport.assertExecuted(stored, CHAINED);
        String lock = project.read("ocx.lock");
        String entry =
                "\"darwin/arm64\" = \"sha256:5e4da091444fa604c41b9fb44b956fcdcc37a5f94b8a52c8240a8c3b0c1d7597\"";
        assertTrue(lock.contains(entry), "the fixture lock holds the task entry the edit changes");
        String edited = lock.replace(entry, entry.replace("5e4da091", "5e4da092"));

        FixtureProject other = chainProject(fixture);
        CacheTest.shareCache(project, other);
        other.write("ocx.lock", edited);
        BuildResult miss = FunctionalSupport.build(other.dir(), "chained", CACHE);
        FunctionalSupport.assertExecuted(miss, PRETTY);
        FunctionalSupport.assertExecuted(miss, CHAINED);

        project.write("ocx.lock", edited);
        BuildResult rerun = FunctionalSupport.build(project.dir(), "chained", "prettyAdHoc");
        FunctionalSupport.assertExecuted(rerun, PRETTY);
        FunctionalSupport.assertExecuted(rerun, CHAINED);
        FunctionalSupport.assertUpToDate(rerun, AD_HOC);
    }

    /** The {@code *-basic} fixture with the base plugin and a second task that reads the output of {@code pretty}. */
    private static FixtureProject chainProject(String fixture) {
        FixtureProject project = CacheTest.prettyProject(fixture);
        boolean kotlin = KTS.equals(fixture);
        String script = kotlin ? "build.gradle.kts" : "build.gradle";
        String task =
                kotlin
                        ? """

                        tasks.register<sh.ocx.gradle.OcxExec>("chained") {
                            launcher = ocx.launcherFor("jq")
                            args("-c", ".a")
                            standardInputFile = tasks.named<sh.ocx.gradle.OcxExec>("pretty").flatMap { it.standardOutputFile }
                            standardOutputFile = layout.buildDirectory.file("chained.json")
                            outputs.cacheIf { true }
                        }
                        """
                        : """

                        tasks.register('chained', sh.ocx.gradle.OcxExec) {
                            launcher = ocx.launcherFor('jq')
                            args '-c', '.a'
                            standardInputFile = tasks.named('pretty', sh.ocx.gradle.OcxExec).flatMap { it.standardOutputFile }
                            standardOutputFile = layout.buildDirectory.file('chained.json')
                            outputs.cacheIf { true }
                        }
                        """;
        project.write(script, project.read(script) + task);
        return project;
    }
}
