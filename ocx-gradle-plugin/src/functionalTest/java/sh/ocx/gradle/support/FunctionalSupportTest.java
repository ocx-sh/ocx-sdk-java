package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.List;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.BuildTask;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.Test;

/** The guards of {@link FunctionalSupport} fail when they must, with a message that names the cause. */
class FunctionalSupportTest {

    @Test
    void aMissingPropertyIsNamed() {
        IllegalStateException failure =
                assertThrows(
                        IllegalStateException.class,
                        () -> FunctionalSupport.property("ocx.no.such.property"));
        assertTrue(message(failure).contains("'ocx.no.such.property'"), message(failure));
    }

    @Test
    void aMissingEnvironmentVariableIsNamed() {
        IllegalStateException failure =
                assertThrows(
                        IllegalStateException.class,
                        () -> FunctionalSupport.environment("OCX_NO_SUCH_VARIABLE"));
        assertTrue(message(failure).contains("'OCX_NO_SUCH_VARIABLE'"), message(failure));
    }

    @Test
    void theRowIsSetByTheDriver() {
        assertDoesNotThrow(FunctionalSupport::gradleVersion);
        assertDoesNotThrow(FunctionalSupport::testkitDir);
        assertDoesNotThrow(FunctionalSupport::pluginRepository);
    }

    @Test
    void theBasicTierRefusesADeepTest() {
        IllegalStateException failure =
                assertThrows(
                        IllegalStateException.class,
                        () -> FunctionalSupport.requireDeepTier("basic"));
        assertTrue(message(failure).contains("'basic'"), message(failure));
        assertDoesNotThrow(() -> FunctionalSupport.requireDeepTier("deep"));
    }

    @Test
    void aTaskThatDidNotRunIsReportedWithTheTasksThatDid() {
        BuildResult result = resultOf(task(":help", TaskOutcome.SUCCESS));

        AssertionError failure =
                assertThrows(
                        AssertionError.class, () -> FunctionalSupport.outcomeOf(result, ":pretty"));

        assertTrue(
                message(failure).contains(":pretty") && message(failure).contains(":help"),
                message(failure));
    }

    @Test
    void theOutcomeAssertionsTellTheOutcomesApart() {
        BuildResult result =
                resultOf(
                        task(":a", TaskOutcome.SUCCESS),
                        task(":b", TaskOutcome.UP_TO_DATE),
                        task(":c", TaskOutcome.FROM_CACHE));

        FunctionalSupport.assertExecuted(result, ":a");
        FunctionalSupport.assertUpToDate(result, ":b");
        FunctionalSupport.assertFromCache(result, ":c");
        assertThrows(AssertionError.class, () -> FunctionalSupport.assertExecuted(result, ":b"));
        assertThrows(AssertionError.class, () -> FunctionalSupport.assertUpToDate(result, ":c"));
        assertThrows(AssertionError.class, () -> FunctionalSupport.assertFromCache(result, ":a"));
    }

    private static String message(Throwable failure) {
        return String.valueOf(failure.getMessage());
    }

    private static BuildTask task(String path, TaskOutcome outcome) {
        return (BuildTask)
                Proxy.newProxyInstance(
                        FunctionalSupportTest.class.getClassLoader(),
                        new Class<?>[] {BuildTask.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getPath" -> path;
                                    case "getOutcome" -> outcome;
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }

    private static BuildResult resultOf(BuildTask... tasks) {
        List<BuildTask> all = List.of(tasks);
        return (BuildResult)
                Proxy.newProxyInstance(
                        FunctionalSupportTest.class.getClassLoader(),
                        new Class<?>[] {BuildResult.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getTasks" -> all;
                                    case "task" ->
                                            all.stream()
                                                    .filter(t -> t.getPath().equals(args[0]))
                                                    .findFirst()
                                                    .orElse(null);
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }
}
