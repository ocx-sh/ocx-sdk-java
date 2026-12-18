package sh.ocx.gradle.apply;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/**
 * Applying {@code sh.ocx} starts no process and registers one service for the build, and an {@code OcxExec} without the
 * plugin names it. Every build runs on the Gradle of the matrix row.
 */
@Timeout(1800)
class ApplyTest {
    private static final String USING = "sh.ocx: using ocx";
    private static final Pattern TASK_ROW = Pattern.compile("^([A-Za-z][A-Za-z0-9:_-]*)( - .*)?$");

    @TempDir Path tmp;

    /** Returns the plugin version of {@code gradle.properties}, the record the build publishes by. */
    private static String pluginVersion() {
        Path properties =
                Path.of(FunctionalSupport.property("ocx.root.dir")).resolve("gradle.properties");
        try {
            for (String line : Files.readAllLines(properties, StandardCharsets.UTF_8)) {
                if (line.startsWith("version=")) {
                    return line.substring("version=".length()).trim();
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot read " + properties, e);
        }
        throw new IllegalStateException(properties + " has no version= line");
    }

    private static int count(String text, String needle) {
        int found = 0;
        for (int at = text.indexOf(needle); at >= 0; at = text.indexOf(needle, at + 1)) {
            found++;
        }
        return found;
    }

    /** The names of the tasks a {@code tasks --all} output lists. */
    private static Set<String> listedTasks(String output) {
        Set<String> names = new TreeSet<>();
        for (String line : output.lines().toList()) {
            Matcher row = TASK_ROW.matcher(line);
            if (row.matches()) {
                names.add(row.group(1));
            }
        }
        return names;
    }

    private static void copyFile(Path from, FixtureProject to, String name) {
        try {
            to.write(name, Files.readString(from.resolve(name)));
        } catch (IOException e) {
            throw new UncheckedIOException("cannot copy " + from.resolve(name), e);
        }
    }

    private static void writeMarkerJar(Path jar) {
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new JarEntry("marker.txt"));
            out.write("marker".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write " + jar, e);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"kts-basic", "groovy-basic"})
    void applyIsInert(String fixture) throws IOException {
        FixtureProject project = FixtureProject.create(fixture);
        Path emptyPath = Files.createDirectory(tmp.resolve("empty-path"));
        // No ocx on PATH, a pin that names no file and a sh.ocx.binary that names no file. The
        // later -P wins over the one of the runner, so a process started by the apply fails the
        // build.
        Map<String, String> unreachable =
                Map.of(
                        "PATH", emptyPath.toString(),
                        "OCX_BINARY_PIN", tmp.resolve("no-such-ocx").toString());
        String missing = "-Psh.ocx.binary=" + tmp.resolve("no-such-ocx");

        BuildResult first =
                FunctionalSupport.build(
                        project.dir(),
                        unreachable,
                        "help",
                        "--configuration-cache",
                        "--info",
                        missing);
        BuildResult second =
                FunctionalSupport.build(
                        project.dir(),
                        unreachable,
                        "help",
                        "--configuration-cache",
                        "--info",
                        missing);
        BuildResult listing =
                FunctionalSupport.build(
                        project.dir(), unreachable, "tasks", "--all", "--info", missing);

        assertTrue(
                first.getOutput().contains("Configuration cache entry stored."), first.getOutput());
        assertTrue(second.getOutput().contains("Reusing configuration cache."), second.getOutput());
        for (BuildResult result : List.of(first, second, listing)) {
            assertFalse(result.getOutput().contains(USING), result.getOutput());
        }
        List<String> ocxTasks = new ArrayList<>();
        Set<String> listed = listedTasks(listing.getOutput());
        for (String name : listed) {
            if (name.toLowerCase(Locale.ROOT).startsWith("ocx")) {
                ocxTasks.add(name);
            }
        }
        assertEquals(
                List.of("ocxLock", "ocxProvision", "ocxPull", "ocxVerify"),
                ocxTasks,
                listing.getOutput());
        assertFalse(listed.contains("jq"), "a per-tool task: " + listed);
    }

    @ParameterizedTest
    @ValueSource(strings = {"kts-multi", "groovy-multi"})
    void serviceRegisteredOnce(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);
        // The lifecycle task reads ocx.toml and ocx.lock, so the build gets the pair of the basic
        // fixture.
        Path basic = FunctionalSupport.fixturesDir().resolve("kts-basic");
        copyFile(basic, project, "ocx.toml");
        copyFile(basic, project, "ocx.lock");

        BuildResult built = FunctionalSupport.build(project.dir(), "ocxVerify", "--info");
        BuildResult subprojectA = FunctionalSupport.buildAndFail(project.dir(), ":a:ocxVerify");
        BuildResult subprojectB = FunctionalSupport.buildAndFail(project.dir(), ":b:ocxVerify");
        BuildResult listing = FunctionalSupport.build(project.dir(), "tasks", "--all");

        FunctionalSupport.assertExecuted(built, ":ocxVerify");
        assertEquals(1, count(built.getOutput(), USING), built.getOutput());
        assertTrue(
                subprojectA.getOutput().contains("'ocxVerify' not found in project ':a'"),
                subprojectA.getOutput());
        assertTrue(
                subprojectB.getOutput().contains("'ocxVerify' not found in project ':b'"),
                subprojectB.getOutput());
        assertTrue(listedTasks(listing.getOutput()).contains("ocxVerify"), listing.getOutput());
    }

    @ParameterizedTest
    @ValueSource(strings = {"kts-multi", "groovy-multi"})
    void separateClassloaders(String fixture) {
        FixtureProject project = FixtureProject.create(fixture);
        boolean kotlin = fixture.startsWith("kts");
        String script = kotlin ? "build.gradle.kts" : "build.gradle";
        String version = pluginVersion();
        String line =
                kotlin
                        ? "plugins { id(\"sh.ocx\") version \"" + version + "\" }\n"
                        : "plugins { id 'sh.ocx' version '" + version + "' }\n";
        // Two siblings with the same plugin classpath share one classloader, so the second one
        // carries a marker jar on
        // its own buildscript classpath. The classpath differs, and Gradle loads a second copy of
        // the plugin for it.
        String marker =
                kotlin
                        ? "buildscript { dependencies { classpath(files(\"marker.jar\")) } }\n"
                        : "buildscript { dependencies { classpath files('marker.jar') } }\n";
        writeMarkerJar(project.path("b/marker.jar"));
        project.write(script, "");
        project.write("a/" + script, line);
        project.write("b/" + script, marker + line);

        BuildResult failed = FunctionalSupport.buildAndFail(project.dir(), "help");

        assertTrue(
                failed.getOutput().contains("sh.ocx is loaded by more than one classloader"),
                failed.getOutput());
        assertTrue(
                failed.getOutput()
                        .contains("Declare it once in the root project: plugins { id(\"sh.ocx\")"),
                failed.getOutput());
    }

    @Test
    void execWithoutPluginNamesIt() {
        FixtureProject project = FixtureProject.create("kts-convention");
        // The template build-logic is an included build of the plugin management, not a subproject.
        String settings = project.read("settings.gradle.kts");
        assertTrue(settings.contains("include(\"build-logic\")\n"), settings);
        project.write(
                "settings.gradle.kts",
                settings.replace("include(\"build-logic\")\n", "")
                        .replace(
                                "pluginManagement {\n",
                                "pluginManagement {\n    includeBuild(\"build-logic\")\n"));

        BuildResult failed =
                FunctionalSupport.buildAndFail(
                        project.dir(),
                        "pretty",
                        "-Pfixture.repo=" + FunctionalSupport.pluginRepository(),
                        "-Pfixture.version=" + pluginVersion());

        assertTrue(
                failed.getOutput().contains("OcxExec needs the sh.ocx plugin"), failed.getOutput());
        assertFalse(
                failed.getOutput().contains("A problem was found with the configuration"),
                failed.getOutput());
    }
}
