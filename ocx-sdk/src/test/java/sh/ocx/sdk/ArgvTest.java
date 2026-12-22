package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * C-126 and C-132: the argument grammar of {@code Argv}, its refusals, and the log rendering. The reason texts are
 * the Rust SDK's ({@code templates/rust/wire.rs}).
 */
class ArgvTest {
    private static final boolean WINDOWS =
            System.getProperty("os.name", "")
                    .toLowerCase(java.util.Locale.ROOT)
                    .startsWith("windows");
    private static final Path BINARY = Path.of(WINDOWS ? "C:\\opt\\ocx.exe" : "/opt/ocx");
    private static final String SECRET_TEXT = "s3cr3t-bytes";

    /** A launcher that counts and records every start; it answers the handshake and exits 0 for anything else. */
    private static final class Recording implements Launcher {
        final List<List<String>> starts = new ArrayList<>();

        @Override
        public Process start(
                List<String> argv, List<Map.Entry<String, String>> environment, boolean stdinPipe) {
            starts.add(List.copyOf(argv));
            boolean version = argv.size() == 3 && argv.get(2).equals("version");
            return new Canned(version ? versionDocument() : "");
        }

        List<List<String>> commandStarts() {
            return starts.stream().filter(s -> !s.get(s.size() - 1).equals("version")).toList();
        }
    }

    /** A child that has already exited 0 with a fixed stdout. */
    private static final class Canned extends Process {
        private final byte[] stdout;

        Canned(String stdout) {
            this.stdout = stdout.getBytes(StandardCharsets.UTF_8);
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(stdout);
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) {
            return true;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public boolean isAlive() {
            return false;
        }

        @Override
        public long pid() {
            return 1L;
        }

        @Override
        public void destroy() {
            // Already exited.
        }
    }

    /** The version report the handshake reads, carrying exactly the versions this SDK was generated for. */
    private static String versionDocument() {
        StringBuilder commands = new StringBuilder();
        for (String command : Contract.commands()) {
            commands.append(commands.length() == 0 ? "" : ",")
                    .append('"')
                    .append(command)
                    .append("\":")
                    .append(Contract.commandVersion(command));
        }
        StringBuilder reports = new StringBuilder();
        for (String report : Contract.reports()) {
            reports.append(reports.length() == 0 ? "" : ",")
                    .append('"')
                    .append(report)
                    .append("\":")
                    .append(Contract.reportVersion(report));
        }
        return "{\"schema_version\":"
                + Contract.reportVersion("VersionData")
                + ",\"version\":\""
                + Contract.MINIMUM_OCX
                + "\",\"contract\":{\"errors\":"
                + Contract.errorsVersion()
                + ",\"commands\":{"
                + commands
                + "},\"reports\":{"
                + reports
                + "}}}";
    }

    private static List<String> tokens(Consumer<Argv> push, String... words) {
        Argv argv = new Argv();
        for (String word : words) {
            argv.word(word);
        }
        push.accept(argv);
        return argv.finish().arguments();
    }

    private static OcxInvalidArgumentException refused(Consumer<Argv> push) {
        Argv argv = new Argv();
        push.accept(argv);
        return assertThrows(OcxInvalidArgumentException.class, argv::finish);
    }

    private static void assertRefusal(String arg, String reason, OcxInvalidArgumentException e) {
        assertEquals(arg, e.getArg());
        assertEquals(reason, e.getReason());
        assertTrue(String.valueOf(e.getMessage()).contains("`" + arg + "`"), e.getMessage());
    }

    @Test
    void grammarAndRefusals() {
        // Whole command line through the client: binary, format, globals, words, flags,
        // positionals, `--`, operands.
        Recording launcher = new Recording();
        Ocx ocx = new Ocx(BINARY, launcher).withGlobals(new GlobalOptions().withOffline(true));
        ocx.exec(
                new ExecArgs(List.of("prog", "--flag", "x"))
                        .withEnv(List.of("A=1", "B="))
                        .withIsolate(true)
                        .withNames(List.of("pkg")));
        assertEquals(
                List.of(
                        BINARY.toString(),
                        "--format=json",
                        "--offline",
                        "exec",
                        "--isolate",
                        "--env=A=1",
                        "--env=B=",
                        "pkg",
                        "--",
                        "prog",
                        "--flag",
                        "x"),
                launcher.commandStarts().get(0));

        // Kinds, in pushed order: a flag pushed after a positional still precedes it, and `--`
        // closes the line.
        Argv kinds = new Argv();
        kinds.word("cmd");
        kinds.switchFlag("on", true);
        kinds.switchFlag("off", false);
        kinds.flag("tag", List.of("a", "", "-b"), Argv.Presence.OPTIONAL, List.of());
        kinds.positional("name", List.of("n1", "n2"), Argv.Presence.REQUIRED, Argv.Hyphen.REFUSE);
        kinds.secret("pw-stdin", Secret.of(SECRET_TEXT));
        kinds.operand("rest", List.of("-x", ""), Argv.Presence.OPTIONAL);
        Argv.Invocation invocation = kinds.finish();
        assertEquals(
                List.of(
                        "cmd",
                        "--on",
                        "--tag=a",
                        "--tag=",
                        "--tag=-b",
                        "--pw-stdin",
                        "n1",
                        "n2",
                        "--",
                        "-x",
                        ""),
                invocation.arguments());
        assertEquals(
                SECRET_TEXT,
                new String(
                        Objects.requireNonNull(invocation.stdin()).toBytes(),
                        StandardCharsets.UTF_8));

        // No operand, no `--`; no secret, no stdin.
        Argv bare = new Argv();
        bare.positional("name", List.of("n"), Argv.Presence.OPTIONAL, Argv.Hyphen.REFUSE);
        bare.operand("rest", List.of(), Argv.Presence.OPTIONAL);
        Argv.Invocation bareInvocation = bare.finish();
        assertEquals(List.of("n"), bareInvocation.arguments());
        assertNull(bareInvocation.stdin());

        // A free-form positional passes a hyphen and an empty value unchanged.
        assertEquals(
                List.of("-v", ""),
                tokens(a ->
                        a.positional(
                                "w",
                                List.of("-v", ""),
                                Argv.Presence.OPTIONAL,
                                Argv.Hyphen.ALLOW)));

        // Refusals, each with the Rust reason text.
        assertRefusal(
                "tag",
                "required",
                refused(a -> a.flag("tag", List.of(), Argv.Presence.REQUIRED, List.of())));
        assertRefusal(
                "name",
                "required",
                refused(a ->
                        a.positional(
                                "name", List.of(), Argv.Presence.REQUIRED, Argv.Hyphen.REFUSE)));
        assertRefusal(
                "rest",
                "required",
                refused(a -> a.operand("rest", List.of(), Argv.Presence.REQUIRED)));
        assertRefusal(
                "color",
                "not one of the accepted values",
                refused(a ->
                        a.flag(
                                "color",
                                List.of("auto", "loud"),
                                Argv.Presence.OPTIONAL,
                                List.of("auto", "never"))));
        assertRefusal(
                "name",
                "empty",
                refused(a ->
                        a.positional(
                                "name", List.of(""), Argv.Presence.OPTIONAL, Argv.Hyphen.REFUSE)));
        assertRefusal(
                "name",
                "starts with `-`",
                refused(a ->
                        a.positional(
                                "name",
                                List.of("-x"),
                                Argv.Presence.OPTIONAL,
                                Argv.Hyphen.REFUSE)));
        assertRefusal(
                "second",
                "only one value can be sent on stdin",
                refused(a -> {
                    a.secret("first", Secret.of("a"));
                    a.secret("second", Secret.of("b"));
                }));

        // The first refusal wins, and a refused value is never stored.
        Argv many = new Argv();
        many.positional("one", List.of("-a"), Argv.Presence.OPTIONAL, Argv.Hyphen.REFUSE);
        many.flag("two", List.of(), Argv.Presence.REQUIRED, List.of());
        many.secret("three", Secret.of("a"));
        many.secret("four", Secret.of("b"));
        assertRefusal(
                "one",
                "starts with `-`",
                assertThrows(OcxInvalidArgumentException.class, many::finish));
        assertEquals(List.of("--three"), many.tokens());

        // A refused call starts no process beyond the handshake.
        Recording counting = new Recording();
        Ocx client = new Ocx(BINARY, counting);
        OcxInvalidArgumentException e =
                assertThrows(
                        OcxInvalidArgumentException.class,
                        () -> client.exec(new ExecArgs(List.of())));
        assertRefusal("argv", "required", e);
        assertThrows(
                OcxInvalidArgumentException.class,
                () -> client.exec(new ExecArgs(List.of("p")).withNames(List.of("-bad"))));
        assertEquals(1, counting.starts.size(), counting.starts.toString());
        assertEquals(
                List.of(BINARY.toString(), "--format=json", "version"), counting.starts.get(0));
    }

    /** Quotes by the rule of C-132, written without the production helper. */
    private static String quoted(String token) {
        boolean quote = token.isEmpty();
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            quote |= Character.isWhitespace(c) || c == '"' || c == '\\';
        }
        return quote ? "\"" + token.replace("\\", "\\\\").replace("\"", "\\\"") + "\"" : token;
    }

    private static String joined(List<String> tokens) {
        return String.join(" ", tokens.stream().map(ArgvTest::quoted).toList());
    }

    @Test
    void renderingMatchesTheTokens() {
        Map<String, Consumer<Argv>> fixtures = new TreeMap<>();
        fixtures.put("switch", a -> a.switchFlag("on", true));
        fixtures.put(
                "flag", a -> a.flag("tag", List.of("a", "b"), Argv.Presence.OPTIONAL, List.of()));
        fixtures.put(
                "empty and spaced",
                a -> a.flag("tag", List.of("", "x y"), Argv.Presence.OPTIONAL, List.of()));
        fixtures.put(
                "positional",
                a ->
                        a.positional(
                                "name",
                                List.of("n1", "n2"),
                                Argv.Presence.REQUIRED,
                                Argv.Hyphen.REFUSE));
        fixtures.put(
                "operand",
                a -> {
                    a.positional("name", List.of("n"), Argv.Presence.OPTIONAL, Argv.Hyphen.REFUSE);
                    a.operand("rest", List.of("prog", "-x", "a b", ""), Argv.Presence.REQUIRED);
                });
        if (!WINDOWS) {
            fixtures.put(
                    "quote and backslash",
                    a -> a.operand("rest", List.of("q\"x", "back\\slash"), Argv.Presence.OPTIONAL));
        }
        fixtures.put(
                "backslash",
                a -> a.operand("rest", List.of("back\\slash"), Argv.Presence.OPTIONAL));
        fixtures.put(
                "secret",
                a -> {
                    a.switchFlag("on", true);
                    a.secret("pw-stdin", Secret.of(SECRET_TEXT));
                });
        for (Map.Entry<String, Consumer<Argv>> fixture : fixtures.entrySet()) {
            String rendered = Argv.render(fixture.getValue(), "cmd", "sub");
            assertEquals(
                    joined(tokens(fixture.getValue(), "cmd", "sub")), rendered, fixture.getKey());
            assertFalse(rendered.contains(SECRET_TEXT), fixture.getKey());
        }
        assertEquals("cmd --on --pw-stdin", Argv.render(fixtures.get("secret"), "cmd"));
        assertEquals(
                "cmd -- prog -x \"a b\" \"\"",
                Argv.render(
                        a ->
                                a.operand(
                                        "rest",
                                        List.of("prog", "-x", "a b", ""),
                                        Argv.Presence.OPTIONAL),
                        "cmd"));
        assertEquals(
                "c --tag=a \"--tag=x y\" --tag=",
                Argv.render(
                        a ->
                                a.flag(
                                        "tag",
                                        List.of("a", "x y", ""),
                                        Argv.Presence.OPTIONAL,
                                        List.of()),
                        "c"));

        // A refused value is absent, and rendering never throws.
        Consumer<Argv> refusedValue =
                a ->
                        a.flag(
                                "color",
                                List.of("loud", "auto"),
                                Argv.Presence.OPTIONAL,
                                List.of("auto", "never"));
        assertEquals("cmd --color=auto", Argv.render(refusedValue, "cmd"));
        List<String> levels =
                Stream.of(LogLevelChoice.values()).map(LogLevelChoice::value).toList();
        assertEquals(
                "cmd",
                Argv.render(
                        a -> a.flag("log-level", List.of("loud"), Argv.Presence.OPTIONAL, levels),
                        "cmd"));
        Consumer<Argv> refusedAll =
                a -> {
                    a.positional("name", List.of("-x"), Argv.Presence.REQUIRED, Argv.Hyphen.REFUSE);
                    a.secret("one", Secret.of(SECRET_TEXT));
                    a.secret("two", Secret.of(SECRET_TEXT));
                };
        assertEquals("cmd --one", Argv.render(refusedAll, "cmd"));

        // The generated classes: the global options render as their tokens, and the log line is
        // globals plus args.
        GlobalOptions globals = new GlobalOptions().withOffline(true).withConfig(Path.of("my dir"));
        Argv globalTokens = new Argv();
        globals.push(globalTokens);
        assertEquals(joined(globalTokens.tokens()), globals.toString());
        assertEquals("\"--config=my dir\" --offline", globals.toString());
        ExecArgs exec =
                new ExecArgs(List.of("prog", "a b"))
                        .withEnv(List.of("A="))
                        .withNames(List.of("pkg"));
        assertEquals("exec --env=A= pkg -- prog \"a b\"", exec.toString());
        assertEquals(
                joined(globalTokens.tokens()) + " " + joined(tokens(exec::push, "exec")),
                globals + " " + exec);
        LoginArgs login =
                new LoginArgs().withPasswordStdin(Secret.of(SECRET_TEXT)).withRegistry("r.example");
        assertEquals("login --password-stdin r.example", login.toString());
    }

    @Test
    void aPairSendsItsFlagItsNegativeOrNothing() {
        PullArgs unset = new PullArgs();
        assertEquals(List.of("pull"), tokens(unset::push, "pull"));
        assertEquals(List.of("pull", "--consent"), tokens(unset.withConsent(true)::push, "pull"));
        assertEquals(
                List.of("pull", "--no-consent"), tokens(unset.withConsent(false)::push, "pull"));
        assertEquals(
                List.of("pull", "--no-consent"),
                tokens(unset.withConsent(true).withConsent(false)::push, "pull"));
        // A lone negative switch is no pair: false sends nothing.
        assertEquals(
                List.of("setup", "--no-profile"),
                tokens(new SelfSetupArgs().withNoProfile(true)::push, "setup"));
        assertEquals(
                List.of("setup"), tokens(new SelfSetupArgs().withNoProfile(false)::push, "setup"));
    }

    @Test
    void anOptionalValueCanBeLeftOutAndTheLastCallWins() {
        EnvArgs env = new EnvArgs();
        assertEquals(List.of("env", "--ci"), tokens(env.withCi()::push, "env"));
        assertEquals(
                List.of("env", "--ci=github"), tokens(env.withCi(CiChoice.GITHUB)::push, "env"));
        assertEquals(
                List.of("env", "--ci=github"),
                tokens(env.withCi().withCi(CiChoice.GITHUB)::push, "env"));
        assertEquals(
                List.of("env", "--ci"), tokens(env.withCi(CiChoice.GITHUB).withCi()::push, "env"));
    }

    @Test
    void aChoiceSendsItsWireValue() {
        assertEquals("never", LazyModeChoice.NEVER.value());
        assertEquals(
                List.of("pull", "--lazy-mode=never"),
                tokens(new PullArgs().withLazyMode(LazyModeChoice.NEVER)::push, "pull"));
        assertEquals(
                List.of("cmd", "--log-level=warn", "--color=never"),
                tokens(
                        new GlobalOptions()
                                        .withLogLevel(LogLevelChoice.WARN)
                                        .withColor(ColorChoice.NEVER)
                                ::push,
                        "cmd"));
    }
}
