package sh.ocx.sdk;

import java.io.IOException;
import java.io.PrintStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A stand-in for the {@code ocx} binary, run as {@code java -cp ... sh.ocx.sdk.FakeOcx <mode> [mode arguments] --
 * <real argv>}. The launcher of {@link TestLaunchers} injects everything before the {@code --}; the client's own
 * arguments follow it. The corpus directory comes from {@code SDKGEN_CORPUS}, which the child inherits.
 *
 * <p>Modes: {@code version [current|old|none]}, {@code stdin}, {@code argv} (each real argument, then a NUL), {@code env}
 * (each variable as {@code name=value}, then a NUL), {@code flood}, {@code graceful [marker]}, {@code stubborn},
 * {@code tree}, {@code selfkill}, {@code sleep [millis]}, {@code error-document [exit [command]]},
 * {@code report-then-fail}, {@code chunks <marker>}, {@code tool <kind> <size> <exit> [marker]} and the internal
 * {@code hold [millis]}.
 */
public final class FakeOcx {
    private static final long PATIENCE_MILLIS = 60_000L;
    private static final byte[] CHUNK = new byte[64 * 1024];

    private FakeOcx() {}

    /**
     * Runs one mode.
     *
     * @param args the mode, its arguments, {@code --} and the real argv
     * @throws Exception whatever the mode fails with; the exit is then non-zero
     */
    public static void main(String[] args) throws Exception {
        int split = List.of(args).indexOf("--");
        List<String> own = List.of(args).subList(0, split < 0 ? args.length : split);
        List<String> real = split < 0 ? List.of() : List.of(args).subList(split + 1, args.length);
        String mode = own.get(0);
        List<String> modeArgs = own.subList(1, own.size());
        switch (mode) {
            case "version" -> version(modeArgs.isEmpty() ? "current" : modeArgs.get(0));
            case "stdin" -> System.out.write(System.in.readAllBytes());
            case "argv" -> argv(real);
            case "env" -> env();
            case "flood" -> flood();
            case "graceful" -> graceful(modeArgs);
            case "stubborn" -> stubborn();
            case "tree" -> tree();
            case "selfkill" -> selfKill();
            case "sleep", "hold" ->
                    Thread.sleep(
                            modeArgs.isEmpty() ? PATIENCE_MILLIS : Long.parseLong(modeArgs.get(0)));
            case "error-document" -> errorDocument(modeArgs);
            case "report-then-fail" -> reportThenFail();
            case "chunks" -> chunks(Path.of(modeArgs.get(0)));
            case "tool" -> tool(modeArgs);
            default -> throw new IllegalArgumentException("unknown mode " + mode);
        }
        System.out.flush();
        System.err.flush();
    }

    private static Path corpus(String name) {
        return Path.of(System.getenv("SDKGEN_CORPUS")).resolve(name);
    }

    private static void version(String which) throws IOException {
        System.err.print("handshake\n");
        if (which.equals("none")) {
            System.out.print("{\"schema_version\":2,\"version\":\"0.6.9\"}");
            return;
        }
        String document =
                Files.readString(corpus("captured_version/instance.json"), StandardCharsets.UTF_8);
        if (which.equals("old")) {
            document = document.replaceFirst("\"schema_version\": 2", "\"schema_version\": 1");
        }
        System.out.print(document);
    }

    private static void env() throws IOException {
        for (Map.Entry<String, String> entry : System.getenv().entrySet()) {
            System.out.write(
                    (entry.getKey() + "=" + entry.getValue()).getBytes(StandardCharsets.UTF_8));
            System.out.write(0);
        }
    }

    private static void argv(List<String> real) throws IOException {
        for (String argument : real) {
            System.out.write(argument.getBytes(StandardCharsets.UTF_8));
            System.out.write(0);
        }
    }

    private static void flood() throws IOException {
        while (true) {
            System.out.write(CHUNK);
            System.out.flush();
            System.err.write(CHUNK);
            System.err.flush();
        }
    }

    /**
     * Writes to both pipes from a shutdown hook and creates the file of the first mode argument only when neither write failed, so the test
     * learns whether the pipes were still open during the shutdown. {@link PrintStream} swallows an {@code IOException},
     * which {@link PrintStream#checkError} reports.
     */
    private static void graceful(List<String> modeArgs) throws InterruptedException {
        Runtime.getRuntime()
                .addShutdownHook(
                        new Thread(() -> {
                            System.out.println("hook-stdout");
                            System.err.println("hook-stderr");
                            System.out.flush();
                            System.err.flush();
                            if (!modeArgs.isEmpty()
                                    && !System.out.checkError()
                                    && !System.err.checkError()) {
                                try {
                                    Files.createFile(Path.of(modeArgs.get(0)));
                                } catch (IOException e) {
                                    // no marker: the test reports it
                                }
                            }
                        }));
        System.out.println("ready");
        System.out.flush();
        Thread.sleep(PATIENCE_MILLIS);
    }

    /** Ignores SIGTERM through {@code sun.misc.Signal}, reached by reflection to keep javac quiet; Unix only. */
    private static void stubborn() throws Exception {
        Class<?> signal = Class.forName("sun.misc.Signal");
        Class<?> handler = Class.forName("sun.misc.SignalHandler");
        InvocationHandler ignore = (proxy, method, arguments) -> null;
        Object proxy =
                Proxy.newProxyInstance(
                        FakeOcx.class.getClassLoader(), new Class<?>[] {handler}, ignore);
        signal.getMethod("handle", signal, handler)
                .invoke(null, signal.getConstructor(String.class).newInstance("TERM"), proxy);
        System.out.println("ready");
        System.out.flush();
        Thread.sleep(PATIENCE_MILLIS);
    }

    private static Process grandchild(String... modeArgs) throws IOException {
        List<String> line =
                new ArrayList<>(
                        List.of(
                                javaBinary(),
                                "-cp",
                                System.getProperty("java.class.path"),
                                FakeOcx.class.getName()));
        line.addAll(List.of(modeArgs));
        return new ProcessBuilder(line).inheritIO().start();
    }

    static String javaBinary() {
        return Path.of(System.getProperty("java.home"), "bin", "java").toString();
    }

    private static void tree() throws Exception {
        Process child = grandchild("sleep");
        System.out.println(child.pid());
        System.out.flush();
        Thread.sleep(PATIENCE_MILLIS);
    }

    /** Ends the process by SIGKILL, so the parent sees a signal exit; where there is no signal, a plain exit. */
    private static void selfKill() throws Exception {
        System.err.print("dying\n");
        System.err.flush();
        if (System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win")) {
            Runtime.getRuntime().halt(1);
        }
        new ProcessBuilder("kill", "-9", Long.toString(ProcessHandle.current().pid()))
                .start()
                .waitFor();
        Thread.sleep(PATIENCE_MILLIS);
    }

    /** The command is a mode argument, the path of the command as the real binary prints it, never the argv words. */
    private static void errorDocument(List<String> modeArgs) {
        int exit = modeArgs.isEmpty() ? 79 : Integer.parseInt(modeArgs.get(0));
        String command = modeArgs.size() > 1 ? modeArgs.get(1) : "about";
        System.out.print(
                "{\"schema_version\":2,\"command\":\""
                        + command
                        + "\",\"exit_code\":79,"
                        + "\"error\":{\"kind\":\"not_found\",\"detail\":\"build_receipt_not_found\","
                        + "\"message\":\"gone\",\"retryable\":false,\"context\":{}}}");
        System.err.print("failed\n");
        System.out.flush();
        System.err.flush();
        Runtime.getRuntime().halt(exit);
    }

    private static void reportThenFail() throws IOException {
        System.out.print(
                Files.readString(
                        corpus("synthetic_report_then_fail/instance.json"),
                        StandardCharsets.UTF_8));
        System.out.flush();
        Runtime.getRuntime().halt(88);
    }

    private static void chunks(Path marker) throws Exception {
        PrintStream out = System.out;
        PrintStream err = System.err;
        byte[] a = new byte[64 * 1024];
        java.util.Arrays.fill(a, (byte) 'a');
        out.write(a);
        err.write(a);
        out.flush();
        err.flush();
        await(marker);
        for (int i = 0; i < 64; i++) {
            out.write(a);
            err.write(a);
        }
        out.flush();
        err.flush();
    }

    private static void tool(List<String> arguments) throws Exception {
        String kind = arguments.get(0);
        int size = Integer.parseInt(arguments.get(1));
        int exit = Integer.parseInt(arguments.get(2));
        switch (kind) {
            case "json" ->
                    System.out.print("{\"k\":\"" + "x".repeat(Math.max(0, size - 8)) + "\"}");
            case "ndjson" -> System.out.print("{\"n\":1}\n{\"n\":2}\n");
            case "text" -> {
                StringBuilder text = new StringBuilder();
                while (text.length() < size) {
                    text.append("line of text\n");
                }
                System.out.print(text);
            }
            default -> throw new IllegalArgumentException("unknown kind " + kind);
        }
        System.out.flush();
        if (arguments.size() > 3) {
            await(Path.of(arguments.get(3)));
        }
        Runtime.getRuntime().halt(exit);
    }

    private static void await(Path marker) throws Exception {
        long deadline = System.nanoTime() + PATIENCE_MILLIS * 1_000_000L;
        while (!Files.exists(marker)) {
            if (System.nanoTime() > deadline) {
                throw new IOException("no marker " + marker);
            }
            Thread.sleep(10);
        }
    }
}
