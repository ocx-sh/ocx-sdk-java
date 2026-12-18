package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * C-117, S-124: a token or a caller pair the JDK cannot pass on unchanged is refused with
 * {@link OcxInvalidArgumentException} before any process starts. The charset legs run in a forked JVM, because the
 * locale and {@code file.encoding} are fixed when a JVM starts.
 */
@Timeout(120) // a hang guard for every test
class PlatformRefusalTest {
    private static final boolean WINDOWS =
            System.getProperty("os.name", "")
                    .toLowerCase(java.util.Locale.ROOT)
                    .startsWith("windows");
    private static final boolean MAC =
            System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("mac");
    private static final Path BINARY = Path.of(WINDOWS ? "C:\\opt\\ocx.exe" : "/opt/ocx");
    private static final String EURO = "\u20ac";

    @Test
    void unalterableTokensAreRefused() throws Exception {
        // NUL, `=` and an empty name, on every OS.
        assertEquals("REFUSED:0", probe("argv", "a\0b"));
        assertEquals("REFUSED:0", probe("env", "NAME", "a\0b"));
        assertEquals("REFUSED:0", probe("env", "NA\0ME", "v"));
        assertEquals("REFUSED:0", probe("env", "NA=ME", "v"));
        assertEquals("REFUSED:0", probe("env", "", "v"));
        assertEquals("REFUSED:0", probe("secret", "NA=ME", "v"));
        assertEquals("REFUSED:0", probe("unset", "NA=ME", ""));
        assertEquals("REFUSED:0", probe("unset", "", ""));
        assertEquals("ACCEPTED:1", probe("env", "NAME", "plain"));
    }

    @Test
    void asciiLocaleRefusesNonAsciiTokens() throws Exception {
        Assumptions.assumeFalse(WINDOWS, "the LANG=C charset legs are Unix rules");
        Assumptions.assumeFalse(
                MAC,
                "macOS encodes arguments as UTF-8 whatever the locale, so no JVM there is ASCII");
        // A JVM under LANG=C encodes tokens as ASCII: a non-ASCII token or caller pair is
        // refused.
        assertEquals("REFUSED:0", fork(List.of(), "C", "argv", EURO));
        assertEquals("REFUSED:0", fork(List.of(), "C", "env", "NAME", EURO));
        assertEquals("REFUSED:0", fork(List.of(), "C", "env", EURO, "v"));
        assertEquals("REFUSED:0", fork(List.of(), "C", "secret", "NAME", EURO));
        assertEquals("ACCEPTED:1", fork(List.of(), "C", "env", "NAME", "ascii"));
    }

    @Test
    void windowsTokensAndBinariesAreRefused() {
        Assumptions.assumeTrue(
                WINDOWS,
                "the quote and .cmd/.bat/extensionless refusals are Windows rules; this is not Windows");
        assertEquals("REFUSED:0", probe("argv", "a\"b"));
        for (String name : List.of("C:\\opt\\ocx.cmd", "C:\\opt\\ocx.bat", "C:\\opt\\ocx")) {
            assertThrows(OcxInvalidArgumentException.class, () -> Ocx.of(Path.of(name)), name);
        }
    }

    @Test
    void windowsParentEqualsNameReachesTheChild() throws Exception {
        Assumptions.assumeTrue(
                WINDOWS, "the parent =C: variable is a Windows rule; this is not Windows");
        ProcessBuilder builder = new ProcessBuilder(forkLine(List.of(), "parent"));
        builder.environment().put("=C:", "C:\\work");
        Process process = builder.redirectErrorStream(true).start();
        String out = new String(FakeOcx.boundedOutput(process, 60), StandardCharsets.UTF_8);
        assertTrue(out.contains("=C:=C:\\work"), "the child got the parent =C: variable: " + out);
    }

    @Test
    void jdk17FileEncodingLegs() throws Exception {
        Assumptions.assumeFalse(WINDOWS, "the charset legs are Unix rules");
        Assumptions.assumeTrue(
                Runtime.version().feature() == 17,
                "the JDK 17 leg only: later JDKs encode with sun.jnu.encoding, not file.encoding");
        // JDK 17 encodes with the default charset: file.encoding wins over the locale.
        assertEquals(
                "REFUSED:0", fork(List.of("-Dfile.encoding=ISO-8859-1"), "C.UTF-8", "argv", EURO));
        assertEquals(
                "REFUSED:0",
                fork(List.of("-Dfile.encoding=ISO-8859-1"), "C.UTF-8", "env", "NAME", EURO));
        assertEquals("ACCEPTED:1", fork(List.of("-Dfile.encoding=UTF-8"), "C", "argv", EURO));
        assertEquals(
                "ACCEPTED:1", fork(List.of("-Dfile.encoding=UTF-8"), "C", "env", "NAME", EURO));
    }

    /** Runs the probe in this JVM. */
    private static String probe(String mode, String first, String second) {
        return Probe.attempt(mode, first, second);
    }

    private static String probe(String mode, String first) {
        return Probe.attempt(mode, first, "");
    }

    /** Runs the probe in a JVM with the locale {@code lang} and the extra JVM options. */
    private static String fork(List<String> jvmOptions, String lang, String mode, String... values)
            throws Exception {
        List<String> line = forkLine(jvmOptions, mode);
        line.add(codePoints(values[0]));
        line.add(values.length > 1 ? codePoints(values[1]) : "");
        ProcessBuilder builder = new ProcessBuilder(line);
        builder.environment().keySet().removeIf(key -> key.equals("LANG") || key.startsWith("LC_"));
        builder.environment().put("LANG", lang);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        return new String(FakeOcx.boundedOutput(process, 60), StandardCharsets.UTF_8).strip();
    }

    private static List<String> forkLine(List<String> jvmOptions, String mode) {
        List<String> line = new ArrayList<>(List.of(FakeOcx.javaBinary()));
        line.addAll(jvmOptions);
        line.addAll(
                List.of("-cp", System.getProperty("java.class.path"), Probe.class.getName(), mode));
        return line;
    }

    /** A token as comma-separated code points: a forked JVM under {@code LANG=C} cannot read non-ASCII arguments. */
    private static String codePoints(String text) {
        return text.codePoints()
                .mapToObj(Integer::toString)
                .reduce((a, b) -> a + "," + b)
                .orElse("");
    }

    /** The forked program: one attempt that must be refused before a process starts. */
    public static final class Probe {
        private Probe() {}

        public static void main(String[] args) throws IOException {
            if (args[0].equals("parent")) {
                Ocx ocx = new Ocx(BINARY, TestLaunchers.fake("env"));
                System.out.write(ocx.exec(new ExecArgs(List.of("x"))).getStdout());
                System.out.flush();
                return;
            }
            System.out.println(attempt(args[0], decode(args[1]), decode(args[2])));
        }

        private static String decode(String text) {
            if (text.isEmpty()) {
                return "";
            }
            StringBuilder out = new StringBuilder();
            for (String point : java.util.regex.Pattern.compile(",").split(text, -1)) {
                out.appendCodePoint(Integer.parseInt(point));
            }
            return out.toString();
        }

        static String attempt(String mode, String first, String second) {
            AtomicInteger starts = new AtomicInteger();
            Launcher handshake = TestLaunchers.fake("sleep");
            Launcher launcher =
                    (argv, environment, stdinPipe) -> {
                        // The version handshake runs before the argv check; only the command's own
                        // process counts.
                        if (new TestLaunchers.Start(argv, environment, stdinPipe).isHandshake()) {
                            return handshake.start(argv, environment, stdinPipe);
                        }
                        starts.incrementAndGet();
                        throw new IOException("no process in a refusal test");
                    };
            try {
                Ocx ocx = new Ocx(BINARY, launcher);
                switch (mode) {
                    case "argv" -> ocx.exec(new ExecArgs(List.of(first)));
                    case "env" -> ocx.withEnv(first, second).exec(new ExecArgs(List.of("x")));
                    case "secret" ->
                            ocx.withSecretEnv(first, second).exec(new ExecArgs(List.of("x")));
                    case "unset" -> ocx.withoutEnv(first).exec(new ExecArgs(List.of("x")));
                    default -> throw new IllegalArgumentException(mode);
                }
                return "ACCEPTED";
            } catch (OcxInvalidArgumentException e) {
                return "REFUSED:" + starts.get();
            } catch (OcxException e) {
                return "ACCEPTED:" + starts.get();
            }
        }
    }
}
