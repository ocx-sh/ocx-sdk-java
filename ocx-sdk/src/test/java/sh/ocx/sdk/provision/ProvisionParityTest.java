package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.EnvVar;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.handshape.HandSourceScanTest.HandSources;
import sh.ocx.sdk.handshape.HandSourceScanTest.HandSources.Source;
import sh.ocx.sdk.provision.support.TomlSubset;
import sh.ocx.sdk.provision.support.TomlSubset.Knob;

/**
 * C-220, C-221, S-232, S-233: the knob table of the installer, vendored from the Rust SDK, and the Java additions agree
 * with what the hand sources read. The checks mirror the Rust SDK's {@code bootstrap_parity.rs}.
 */
class ProvisionParityTest {
    private static final Set<String> CLASSES = Set.of("honoured", "ignored", "session", "named");
    private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\\\n]|\\\\.)*)\"");
    private static final Pattern VARIABLE_TOKEN =
            Pattern.compile(
                    "(?<![A-Za-z0-9_.])(OCX_[A-Za-z0-9_]+|[A-Za-z0-9]+_PROXY|[A-Za-z0-9]+_proxy)(?![A-Za-z0-9_])");

    private static List<Knob> knobs() {
        List<Knob> all = new ArrayList<>(TomlSubset.readResource("knobs/www-setup-knobs.toml"));
        all.addAll(TomlSubset.readResource("knobs/jvm-knobs.toml"));
        return all;
    }

    private static Pattern token(String name) {
        return Pattern.compile(
                "(?:(?<![A-Za-z0-9_.])|(?<=-D))" + Pattern.quote(name) + "(?![A-Za-z0-9_])");
    }

    /** The contents of every string literal of the hand sources, comments removed. */
    private static List<String> literals() {
        List<String> found = new ArrayList<>();
        for (Source source : HandSources.read()) {
            Matcher m = LITERAL.matcher(source.withStrings());
            while (m.find()) {
                found.add(m.group(1));
            }
        }
        assertTrue(found.size() >= 50, "the scan reaches the string literals: " + found.size());
        return found;
    }

    private static boolean inLiteral(String name) {
        Pattern pattern = token(name);
        return literals().stream().anyMatch(literal -> pattern.matcher(literal).find());
    }

    private static boolean inText(String name) {
        Pattern pattern = token(name);
        return HandSources.read().stream().anyMatch(s -> pattern.matcher(s.withStrings()).find());
    }

    @Test
    void everyKnobHasAClassThatHolds() throws Exception {
        List<Knob> knobs = knobs();
        assertEquals(
                39,
                TomlSubset.readResource("knobs/www-setup-knobs.toml").size(),
                "the vendored file has 39 rows");
        assertEquals(
                13,
                TomlSubset.readResource("knobs/jvm-knobs.toml").size(),
                "the Java additions are 13 rows");
        Set<String> publicNames = new HashSet<>();
        for (EnvVar variable : PublicEnv.all()) {
            publicNames.add(variable.getName());
        }
        Set<String> seen = new HashSet<>();
        List<String> problems = new ArrayList<>();
        for (Knob knob : knobs) {
            String name = knob.name();
            if (!seen.add(name)) {
                problems.add(name + " is listed twice");
            }
            if (!CLASSES.contains(knob.knobClass())) {
                problems.add(name + " has the unknown class " + knob.knobClass());
                continue;
            }
            switch (knob.knobClass()) {
                case "honoured" -> {
                    if (name.equals("with_force")) {
                        ProvisionOptions.class.getMethod("withForce", boolean.class);
                    } else if (!inLiteral(name)) {
                        problems.add(name + " is honoured but no hand source names it");
                    }
                }
                case "ignored" -> {
                    if (inText(name)) {
                        problems.add(name + " is ignored but a hand source names it");
                    }
                }
                case "session" -> {
                    if (!publicNames.contains(name)) {
                        problems.add(name + " is a session knob but not a public variable");
                    }
                    if (inText(name)) {
                        problems.add(name + " is a session knob but a hand source names it");
                    }
                }
                case "named" -> {
                    if (!inLiteral(name)) {
                        problems.add(name + " is named but no message text carries it");
                    }
                    Pattern read =
                            Pattern.compile(
                                    "(?:getProperty|getenv|setProperty|\\.get|\\.value)\\(\\s*\""
                                            + Pattern.quote(name)
                                            + "\"");
                    for (Source source : HandSources.read()) {
                        if (read.matcher(source.withStrings()).find()) {
                            problems.add(
                                    name + " is named but " + source.name() + " reads or sets it");
                        }
                    }
                }
                default -> problems.add(name + ": " + knob.knobClass());
            }
        }
        Set<String> proxies = new TreeSet<>();
        for (Knob knob : knobs) {
            if (knob.origin().equals("proxy") && knob.knobClass().equals("honoured")) {
                proxies.add(knob.name());
            }
        }
        assertEquals(
                Set.of(
                        "HTTPS_PROXY",
                        "https_proxy",
                        "ALL_PROXY",
                        "all_proxy",
                        "NO_PROXY",
                        "no_proxy"),
                proxies,
                "the proxy variables are the six of design 9.6");
        for (String property : ProxyChoice.JVM_PROPERTIES) {
            assertTrue(
                    seen.contains(property),
                    property + " is a JVM property ProxyChoice names without a knob row");
        }
        assertEquals(List.of(), problems);
        assertTrue(seen.size() >= 52, "rows checked: " + seen.size());
    }

    /**
     * Reads the installer rows of the vendored knob file and holds each to what the SDK does with its name. A row the
     * table does not handle fails here, so a re-vendored file with a new installer knob stays red until the SDK
     * decides on it. {@code ci:lint} runs {@code lint:knobs}. It always checks the vendored knob files against PROVENANCE, and it compares the
     * file with the installer sources only where a www-setup checkout exists.
     */
    @Test
    void everyInstallerKnobIsHandledByTheTable() {
        List<String> problems = new ArrayList<>();
        int rows = 0;
        for (Knob knob : TomlSubset.readResource("knobs/www-setup-knobs.toml")) {
            if (!knob.origin().equals("www-setup")) {
                continue;
            }
            rows++;
            boolean read = ProvisionEnvironment.NAMES.contains(knob.name());
            switch (knob.knobClass()) {
                case "honoured" -> {
                    if (!read && !knob.name().startsWith("with_")) {
                        problems.add(knob.name() + " is honoured but the SDK does not read it");
                    }
                }
                case "ignored", "session", "named" -> {
                    if (read) {
                        problems.add(
                                knob.name() + " is " + knob.knobClass() + " but the SDK reads it");
                    }
                }
                default -> problems.add(knob.name() + " has the unknown class " + knob.knobClass());
            }
        }
        assertTrue(rows >= 15, "the vendored file lists the installer knobs: " + rows);
        assertEquals(List.of(), problems);
    }

    @Test
    void provisionReadsOnlyItsVariables() {
        List<Knob> knobs = knobs();
        Set<String> honouredEnvironment = new TreeSet<>();
        Set<String> allowedInText = new HashSet<>();
        for (Knob knob : knobs) {
            if (knob.knobClass().equals("honoured")
                    && !knob.origin().equals("jvm-property")
                    && !knob.name().equals("with_force")) {
                honouredEnvironment.add(knob.name());
            }
            if (knob.knobClass().equals("named")) {
                allowedInText.add(knob.name());
            }
        }
        assertEquals(
                18, honouredEnvironment.size(), "the table lists 18 honoured environment names");
        assertEquals(
                honouredEnvironment,
                new TreeSet<>(ProvisionEnvironment.NAMES),
                "the code allowlist is the table");
        allowedInText.addAll(honouredEnvironment);
        List<String> problems = new ArrayList<>();
        int tokens = 0;
        for (Source source : HandSources.read()) {
            Matcher m = VARIABLE_TOKEN.matcher(source.withStrings());
            while (m.find()) {
                tokens++;
                if (!allowedInText.contains(m.group(1))) {
                    problems.add(source.name() + " names the variable " + m.group(1));
                }
            }
        }
        assertTrue(tokens >= 18, "the scan reaches the variable names: " + tokens);
        for (Knob knob : knobs) {
            if (knob.knobClass().equals("ignored") && inText(knob.name())) {
                problems.add("the ignored knob " + knob.name() + " appears in a hand source");
            }
        }
        assertEquals(List.of(), problems);
    }

    // An honoured OCX_INSTALL_DIST_URL that is not https is refused before any request.
    @Test
    void anHonouredDistUrlReachesTheDownload() throws IOException {
        Path cache = Files.createTempDirectory("ocx-parity");
        try {
            ProvisionOptions options =
                    ProvisionOptions.defaults()
                            .withCacheDir(cache)
                            .withEnvironment(
                                    Map.of(
                                            "PATH", "",
                                            "OCX_INSTALL_DIST_URL",
                                                    "http://dist.invalid/dist.json"));
            OcxProvisionException error =
                    org.junit.jupiter.api.Assertions.assertThrows(
                            OcxProvisionException.class, () -> Provision.ensure(options));
            assertEquals(OcxProvisionException.Kind.NOT_HTTPS, error.getKind());
            assertEquals("http://dist.invalid/dist.json", error.getUrl());
        } finally {
            // The failed run may leave a staging directory under the cache; remove the whole tree.
            try (java.util.stream.Stream<Path> tree = Files.walk(cache)) {
                for (Path entry : tree.sorted(java.util.Comparator.reverseOrder()).toList()) {
                    Files.deleteIfExists(entry);
                }
            }
        }
    }

    @Test
    void provisionNeverChangesTheEnvironmentOrRunsSetup() {
        List<Pattern> inCode =
                List.of(
                        Pattern.compile(
                                "\\bSystem\\s*\\.\\s*(setProperty|setProperties|clearProperty)\\b"),
                        Pattern.compile("\\bProcessBuilder\\b"),
                        Pattern.compile("\\bRuntime\\s*\\.\\s*getRuntime\\b"));
        List<Pattern> inText =
                List.of(Pattern.compile("self\\s+setup"), Pattern.compile("config\\s+setup"));
        List<String> problems = new ArrayList<>();
        for (Source source : HandSources.read()) {
            for (Pattern p : inCode) {
                if (p.matcher(source.code()).find()) {
                    problems.add(source.name() + ": " + p.pattern());
                }
            }
            for (Pattern p : inText) {
                if (p.matcher(source.withStrings()).find()) {
                    problems.add(source.name() + ": " + p.pattern());
                }
            }
        }
        assertEquals(List.of(), problems);
        assertFalse(HandSources.read().isEmpty());
    }
}
