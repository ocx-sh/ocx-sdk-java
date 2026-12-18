package sh.ocx.gradle.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.gradle.api.BuildCancelledException;
import org.gradle.api.Project;
import org.gradle.api.logging.Logger;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxService;
import sh.ocx.gradle.internal.BinarySource;
import sh.ocx.gradle.internal.OcxServiceState;
import sh.ocx.gradle.support.FunctionalSupport;
import sh.ocx.gradle.support.RecordingOcx;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.Source;

/**
 * The binary source and the service state against real {@code ocx} binaries, with no Gradle build: the adopt order, the
 * refusal of an older binary before any command, the hints of a missing binary and the outcomes of the lifecycle
 * commands. No test reads the ambient {@code PATH} or {@code OCX_BINARY_PIN}; each hands discovery its own snapshot.
 */
@Timeout(600)
class BinarySourceTest {
    @TempDir Path tmp;

    private static Path realBinary() {
        return Path.of(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
    }

    /** Copies the real binary into a new directory and returns the copy. */
    private Path copyIn(String directory) {
        Path dir = tmp.resolve(directory);
        try {
            Files.createDirectories(dir);
            Path copy = dir.resolve(realBinary().getFileName().toString());
            Files.copy(realBinary(), copy, StandardCopyOption.REPLACE_EXISTING);
            assertTrue(copy.toFile().setExecutable(true), "cannot make " + copy + " executable");
            return copy;
        } catch (IOException e) {
            throw new UncheckedIOException("cannot copy the binary to " + dir, e);
        }
    }

    private Path emptyDir(String name) {
        try {
            return Files.createDirectories(tmp.resolve(name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> pathOnly(Path... directories) {
        StringBuilder path = new StringBuilder();
        for (Path directory : directories) {
            if (path.length() > 0) {
                path.append(java.io.File.pathSeparatorChar);
            }
            path.append(directory);
        }
        return Map.of("PATH", path.toString());
    }

    private static void assertWon(Found found, Source source, Path binary) throws IOException {
        assertEquals(source, found.getSource(), "the winning source of " + found);
        assertTrue(Files.isSameFile(binary, found.getPath()), "the winning path of " + found);
    }

    @Test
    void theExplicitBinaryBeatsThePinAndPath() throws IOException {
        Path explicit = copyIn("explicit");
        Path pin = copyIn("pin");
        Path onPath = copyIn("path");

        Found found =
                BinarySource.adopt(
                        explicit.toString(), pin.toString(), null, pathOnly(onPath.getParent()));

        assertWon(found, Source.EXPLICIT, explicit);
    }

    @Test
    void thePinBeatsPath() throws IOException {
        Path pin = copyIn("pin");
        Path onPath = copyIn("path");

        Found found = BinarySource.adopt(null, pin.toString(), null, pathOnly(onPath.getParent()));

        assertWon(found, Source.PIN, pin);
    }

    @Test
    void pathIsUsedWhenNothingElseIsSet() throws IOException {
        Path onPath = copyIn("path");

        Found found = BinarySource.adopt(null, null, null, pathOnly(onPath.getParent()));

        assertWon(found, Source.PATH, onPath);
    }

    @Test
    void aPinInTheSnapshotIsReplacedByTheValueTheCallerGives() throws IOException {
        Path stale = copyIn("stale");
        Path onPath = copyIn("path");
        Map<String, String> snapshot =
                Map.of("PATH", onPath.getParent().toString(), "OCX_BINARY_PIN", stale.toString());

        Found found = BinarySource.adopt(null, null, null, snapshot);

        assertWon(found, Source.PATH, onPath);
    }

    @Test
    void aRelativeExplicitPathIsRefusedByName() {
        IllegalArgumentException refused =
                assertThrows(
                        IllegalArgumentException.class,
                        () ->
                                BinarySource.adopt(
                                        "bin/ocx", null, null, pathOnly(emptyDir("none"))));

        assertTrue(refused.getMessage().contains("sh.ocx.binary"), refused.getMessage());
    }

    @Test
    void theSourceNamesAreTheKnobsThatChoseThem() {
        assertEquals("sh.ocx.binary", BinarySource.describe(Source.EXPLICIT));
        assertEquals("OCX_BINARY_PIN", BinarySource.describe(Source.PIN));
        assertEquals("PATH", BinarySource.describe(Source.PATH));
    }

    @Test
    void theClientOfAnAcceptedBinaryAnswersItsHandshake() {
        Path onPath = copyIn("path");
        Found found = BinarySource.adopt(null, null, null, pathOnly(onPath.getParent()));

        Ocx client = BinarySource.clientFor(found);

        assertEquals(found.getVersion(), client.handshake().getVersion());
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "RecordingOcx is a sh script")
    void anOlderBinaryIsRefusedBeforeAnyCommandWithTheDataOfTheException() {
        Path previous = Path.of(FunctionalSupport.environment("OCX_SDK_TEST_PREVIOUS_BINARY"));
        RecordingOcx recording = RecordingOcx.create(emptyDir("recording"), previous);
        OcxServiceState state =
                new OcxServiceState(
                        parameters(recording.binary().toString(), false, false),
                        pathOnly(emptyDir("none")),
                        recordingLogger(new ArrayList<>()));

        OcxCommandException refused =
                assertThrows(OcxCommandException.class, () -> state.baseClient(":ocxVerify"));

        List<String> data = new ArrayList<>();
        if (refused.getCause() instanceof OcxContractMismatchException mismatch) {
            data.add(mismatch.getSubject());
            data.add(String.valueOf(mismatch.getFound()));
            data.add(String.valueOf(mismatch.getExpected()));
        } else {
            OcxUnsupportedException old =
                    assertInstanceOf(OcxUnsupportedException.class, refused.getCause());
            data.add(String.valueOf(old.getFound()));
            data.add(String.valueOf(old.getMinimum()));
        }
        for (String datum : data) {
            assertTrue(
                    refused.getMessage().contains(datum),
                    datum + " is missing from: " + refused.getMessage());
        }
        assertTrue(refused.getMessage().contains("sh.ocx.binary"), refused.getMessage());
        assertFalse(refused.getMessage().contains("needs 0.7"), refused.getMessage());
        assertEquals(
                List.of("--format=json version"),
                recording.calls(),
                "only the handshake may reach the older binary");
    }

    @Test
    void aMissingBinaryNamesBothKnobs() {
        OcxServiceState state = stateWithNoBinary(false, false);

        OcxCommandException missing =
                assertThrows(OcxCommandException.class, () -> state.baseClient(":ocxVerify"));

        assertTrue(missing.getMessage().contains("sh.ocx.binary"), missing.getMessage());
        assertTrue(missing.getMessage().contains("sh.ocx.download"), missing.getMessage());
    }

    @Test
    void aMissingBinaryWithDownloadOnPointsAtOcxProvision() {
        OcxCommandException online =
                assertThrows(
                        OcxCommandException.class,
                        () -> stateWithNoBinary(true, false).baseClient(":ocxVerify"));
        OcxCommandException offline =
                assertThrows(
                        OcxCommandException.class,
                        () -> stateWithNoBinary(true, true).baseClient(":ocxVerify"));

        assertTrue(online.getMessage().contains("ocxProvision"), online.getMessage());
        assertTrue(offline.getMessage().contains("offline"), offline.getMessage());
        assertTrue(offline.getMessage().contains("ocxProvision"), offline.getMessage());
    }

    @Test
    void provisionDownloadsNothingWhenDownloadIsOffOrGradleIsOffline() {
        OcxCommandException off =
                assertThrows(
                        OcxCommandException.class,
                        () -> stateWithNoBinary(false, false).provision());
        OcxCommandException offline =
                assertThrows(
                        OcxCommandException.class, () -> stateWithNoBinary(true, true).provision());

        assertTrue(off.getMessage().contains("sh.ocx.download"), off.getMessage());
        assertTrue(offline.getMessage().contains("--offline"), offline.getMessage());
    }

    @Test
    void theClientIsBuiltOnceAndLoggedOnce() {
        Path binary = copyIn("explicit");
        List<String> infos = new ArrayList<>();
        OcxServiceState state =
                new OcxServiceState(
                        parameters(binary.toString(), false, false),
                        pathOnly(emptyDir("none")),
                        recordingLogger(infos));

        Ocx first = state.baseClient(":ocxVerify");
        Ocx second = state.baseClient(":ocxLock");

        assertSame(first, second);
        assertEquals(
                List.of(
                        "sh.ocx: using ocx "
                                + first.handshake().getVersion()
                                + " from sh.ocx.binary"),
                infos);
        assertEquals("sh.ocx.binary", state.sourceText());
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "the wrapper that isolates OCX_HOME is a sh script")
    void lockCheckPassesOnAFreshLockAndNamesOcxLockWhenItIsStale() throws IOException {
        OcxServiceState state = stateWithIsolatedHome();
        Path project = fixtureProject();

        state.lockCheck(project.resolve("ocx.toml").toFile(), Map.of());

        Files.writeString(
                project.resolve("ocx.toml"),
                "[tools]\njq = \"ocx.sh/jqlang/jq:1.8.1\"\n",
                StandardCharsets.UTF_8);
        OcxCommandException stale =
                assertThrows(
                        OcxCommandException.class,
                        () -> state.lockCheck(project.resolve("ocx.toml").toFile(), Map.of()));

        assertEquals(88, stale.getExitCode());
        assertTrue(stale.getMessage().contains("ocxLock"), stale.getMessage());
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "the wrapper that isolates OCX_HOME is a sh script")
    void lockCheckOfAProjectWithoutALockIsLockMissing() throws IOException {
        OcxServiceState state = stateWithIsolatedHome();
        Path project = fixtureProject();
        Files.delete(project.resolve("ocx.lock"));

        OcxCommandException missing =
                assertThrows(
                        OcxCommandException.class,
                        () -> state.lockCheck(project.resolve("ocx.toml").toFile(), Map.of()));

        assertEquals("lock_missing", missing.getDetail());
        assertTrue(missing.getMessage().contains("No ocx.lock"), missing.getMessage());
    }

    @Test
    @DisabledOnOs(
            value = OS.WINDOWS,
            disabledReason = "the wrapper that isolates OCX_HOME is a sh script")
    void cancelAllEndsLaterCommandsAsACancellationOfTheBuild() throws IOException {
        OcxServiceState state = stateWithIsolatedHome();
        Path project = fixtureProject();

        state.cancelAll();

        assertTrue(state.cancelToken().isCancelled());
        assertThrows(
                BuildCancelledException.class,
                () -> state.lockCheck(project.resolve("ocx.toml").toFile(), Map.of()));
    }

    private OcxServiceState stateWithNoBinary(boolean download, boolean offline) {
        return new OcxServiceState(
                parameters(null, download, offline),
                pathOnly(emptyDir("none")),
                recordingLogger(new ArrayList<>()));
    }

    /** A state whose binary is the real one behind a script that moves the ocx home below the test directory. */
    private OcxServiceState stateWithIsolatedHome() throws IOException {
        Path script = emptyDir("isolated").resolve("ocx-isolated");
        Path home = emptyDir("ocx-home");
        Files.writeString(
                script,
                "#!/bin/sh\nOCX_HOME='" + home + "' exec '" + realBinary() + "' \"$@\"\n",
                StandardCharsets.UTF_8);
        assertTrue(script.toFile().setExecutable(true), "cannot make " + script + " executable");
        return new OcxServiceState(
                parameters(script.toString(), false, false),
                pathOnly(emptyDir("none")),
                recordingLogger(new ArrayList<>()));
    }

    /** The files of the kts-basic fixture that a lock check reads, in a directory of their own. */
    private Path fixtureProject() throws IOException {
        Path source = FunctionalSupport.fixturesDir().resolve("kts-basic");
        Path project = emptyDir("project-files");
        for (String name : List.of("ocx.toml", "ocx.lock")) {
            Files.copy(
                    source.resolve(name),
                    project.resolve(name),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        return project;
    }

    private OcxService.Parameters parameters(String binary, boolean download, boolean offline) {
        try {
            Project project =
                    ProjectBuilder.builder()
                            .withProjectDir(
                                    Files.createDirectories(tmp.resolve("gradle-project")).toFile())
                            .withGradleUserHomeDir(
                                    Files.createDirectories(tmp.resolve("gradle-home")).toFile())
                            .build();
            OcxService.Parameters parameters =
                    project.getObjects().newInstance(OcxService.Parameters.class);
            if (binary != null) {
                parameters.getBinary().set(binary);
            }
            parameters.getDownload().set(download);
            parameters.getOffline().set(offline);
            parameters.getCacheDir().set(emptyDir("cache").toFile());
            return parameters;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A logger that keeps the text of every INFO line that has no arguments. */
    private static Logger recordingLogger(List<String> infos) {
        return (Logger)
                Proxy.newProxyInstance(
                        Logger.class.getClassLoader(),
                        new Class<?>[] {Logger.class},
                        (proxy, method, arguments) -> {
                            if (method.getName().equals("info")
                                    && arguments != null
                                    && arguments.length == 1
                                    && arguments[0] instanceof String text) {
                                infos.add(text);
                            }
                            return method.getReturnType() == boolean.class ? Boolean.FALSE : null;
                        });
    }
}
