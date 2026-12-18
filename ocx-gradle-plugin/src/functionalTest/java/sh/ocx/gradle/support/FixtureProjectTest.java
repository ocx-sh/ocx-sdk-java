package sh.ocx.gradle.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The splice of snippets into a template and the files {@link FixtureProject#create} writes. */
class FixtureProjectTest {

    @TempDir Path temp;

    private SnippetLibrary library(String... namesAndTexts) throws IOException {
        List<String> rows = new ArrayList<>();
        for (int i = 0; i < namesAndTexts.length; i += 2) {
            Files.writeString(
                    temp.resolve(namesAndTexts[i] + ".txt"),
                    namesAndTexts[i + 1],
                    StandardCharsets.UTF_8);
            rows.add(
                    "{\"key\":\""
                            + namesAndTexts[i]
                            + "\",\"language\":\"kotlin\",\"file\":\""
                            + namesAndTexts[i]
                            + ".txt\"}");
        }
        Files.writeString(
                temp.resolve("index.json"),
                "{\"snippets\":[" + String.join(",", rows) + "]}",
                StandardCharsets.UTF_8);
        return SnippetLibrary.load(temp);
    }

    private static String message(Throwable failure) {
        return String.valueOf(failure.getMessage());
    }

    @Test
    void aMarkerIsReplacedByTheSnippetAndImportsMoveToTheTopOnce() throws IOException {
        SnippetLibrary snippets =
                library(
                        "one",
                        "import a.B\nval x = 1\n",
                        "two",
                        "import a.B\nimport c.D\nval y = 2\n");

        String result =
                FixtureProject.splice(
                        "//@snippet one\nmiddle()\n//@snippet two\n", "kotlin", snippets);

        assertEquals("import a.B\nimport c.D\n\nval x = 1\nmiddle()\nval y = 2\n", result);
    }

    @Test
    void aTemplateWithoutMarkersIsUnchanged() throws IOException {
        assertEquals(
                "plugins {}\n\nval a = 1\n",
                FixtureProject.splice(
                        "plugins {}\n\nval a = 1\n", "kotlin", library("one", "x\n")));
    }

    @Test
    void anUnknownKeyIsNamed() throws IOException {
        SnippetLibrary snippets = library("one", "x\n");

        IllegalStateException failure =
                assertThrows(
                        IllegalStateException.class,
                        () -> FixtureProject.splice("//@snippet nope\n", "kotlin", snippets));

        assertTrue(message(failure).contains("'nope'"), message(failure));
    }

    @Test
    void aSnippetOfAnotherLanguageIsNotFound() throws IOException {
        SnippetLibrary snippets = library("one", "x\n");

        assertThrows(
                IllegalStateException.class,
                () -> FixtureProject.splice("//@snippet one\n", "groovy", snippets));
    }

    @Test
    void aMarkerThatIsNotAWholeLineStaysText() throws IOException {
        assertEquals(
                "val s = \"//@snippet one\"\n",
                FixtureProject.splice(
                        "val s = \"//@snippet one\"\n", "kotlin", library("one", "x\n")));
    }

    @Test
    void aMultiProjectFixtureGetsOneIncludePerSubproject() {
        FixtureProject kotlin = FixtureProject.create("kts-multi");
        FixtureProject groovy = FixtureProject.create("groovy-multi");

        String kotlinSettings = kotlin.read("settings.gradle.kts");
        String groovySettings = groovy.read("settings.gradle");

        assertTrue(
                kotlinSettings.contains("include(\"a\")")
                        && kotlinSettings.contains("include(\"b\")"),
                kotlinSettings);
        assertTrue(
                groovySettings.contains("include('a')") && groovySettings.contains("include('b')"),
                groovySettings);
        assertTrue(
                kotlinSettings.contains(FunctionalSupport.pluginRepository().toString()),
                kotlinSettings);
        assertTrue(
                kotlin.read("build.gradle.kts").contains("version \"0.1.0\""),
                "the version is in the root only");
        assertFalse(
                kotlin.read("a/build.gradle.kts").contains("version"),
                "a subproject names no version");
        assertFalse(
                groovy.read("b/build.gradle").contains("version"), "a subproject names no version");
    }

    @Test
    void aSingleProjectHasNoInclude() {
        assertFalse(
                FixtureProject.create("kts-smoke")
                        .read("settings.gradle.kts")
                        .contains("include("));
    }

    @Test
    void theAdHocPlaceholderBecomesAValidShapedDigestAndTheJqTokenTheHostDigest() {
        FixtureProject project = FixtureProject.create("kts-basic");

        String script = project.read("build.gradle.kts");

        assertFalse(script.contains("<64 hex>") || script.contains("@@JQ_DIGEST@@"), script);
        Matcher jq = Pattern.compile("jq:1\\.8\\.2@sha256:([0-9a-f]{64})\"").matcher(script);
        assertTrue(jq.find(), "the prettyAdHoc launcher names jq by digest: " + script);
        assertTrue(
                project.read("ocx.lock").contains("sha256:" + jq.group(1)),
                "the digest is one of the fixture lock");
        assertTrue(script.contains("shellcheck:0.10.0@sha256:" + "0".repeat(64)), script);
    }

    @Test
    void theFixtureCopyIsFreshEachTime() {
        FixtureProject first = FixtureProject.create("kts-smoke");
        first.write("marker.txt", "x");

        FixtureProject second = FixtureProject.create("kts-smoke");

        assertFalse(Files.exists(second.path("marker.txt")));
        assertFalse(first.dir().equals(second.dir()));
    }
}
