package sh.ocx.sdk.provision.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

/**
 * The binaries the provision tests start: a copy of the tested {@code ocx}, a copy of one it must refuse, a file that
 * cannot start, and the bytes of a member that is no program. Every copy lives in a fresh temporary directory that
 * the JVM removes at exit.
 */
public final class Binaries {
    /** The variable that names the binary the code under test must accept. */
    public static final String ACCEPT_VARIABLE = "OCX_SDK_TEST_BINARY";

    /** The variable that names the binary the code under test must refuse. */
    public static final String REFUSED_VARIABLE = "OCX_SDK_TEST_REFUSED_BINARY";

    private static final Path ROOT = createRoot();

    private Binaries() {}

    /**
     * Returns the message of a missing variable; it names the task that sets it.
     *
     * @param variable the variable name
     * @return the message
     */
    public static String missingMessage(String variable) {
        return variable
                + " is not set. Run this test through `task test:integration` (or `task test:binary BINDING=ocx` for the"
                + " path of one binding), which sets it from the ocx.toml binding.";
    }

    /**
     * Copies the accepted binary into a fresh directory as {@code ocx} or {@code ocx.exe}.
     *
     * @return the copy, executable
     * @throws AssertionError when the variable is unset or names no file
     */
    public static Path accept() {
        return copy(ACCEPT_VARIABLE, System::getenv);
    }

    /**
     * Copies the refused binary into a fresh directory as {@code ocx} or {@code ocx.exe}.
     *
     * @return the copy, executable
     * @throws AssertionError when the variable is unset or names no file
     */
    public static Path refused() {
        return copy(REFUSED_VARIABLE, System::getenv);
    }

    /**
     * Copies the binary a variable names, reading the variable through the given lookup.
     *
     * @param variable the variable name
     * @param environment the lookup of a variable, null for unset
     * @return the copy, executable
     * @throws AssertionError when the variable is unset or names no file
     */
    public static Path copy(String variable, UnaryOperator<String> environment) {
        String value = environment.apply(variable);
        if (value == null || value.isEmpty()) {
            throw new AssertionError(missingMessage(variable));
        }
        Path source = Path.of(value);
        if (!Files.isRegularFile(source)) {
            throw new AssertionError(
                    variable + " names no file: " + source + ". " + missingMessage(variable));
        }
        try {
            Path target = freshDirectory().resolve(binaryName());
            Files.copy(source, target);
            makeExecutable(target);
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The interpreter line of {@link #garbage()}: it names a path that exists on no system. */
    public static final String GARBAGE_INTERPRETER = "/nonexistent/ocx-test-garbage";

    /**
     * Writes a file named {@code ocx} or {@code ocx.exe} with the execute permission that no system can start. Its
     * first line is {@code #!} and an interpreter path that does not exist, so the kernel refuses it with "no such
     * file" and the JDK does not hand it to {@code /bin/sh}. The rest is fixed bytes, so whatever reads the file
     * finds nothing to run.
     *
     * @return the file
     */
    public static Path garbage() {
        try {
            byte[] head = ("#!" + GARBAGE_INTERPRETER + "\n").getBytes(StandardCharsets.US_ASCII);
            byte[] bytes = new byte[4096];
            Arrays.fill(bytes, (byte) 0xff);
            System.arraycopy(head, 0, bytes, 0, head.length);
            Path target = freshDirectory().resolve(binaryName());
            Files.write(target, bytes);
            makeExecutable(target);
            return target;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Returns fixed bytes for an archive member that is named like the binary but is no program.
     *
     * @return the bytes
     */
    public static byte[] standIn() {
        return "not an executable: a stand-in member of a test archive\n"
                .getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Returns the file name of the binary on this system.
     *
     * @return {@code ocx.exe} on Windows, else {@code ocx}
     */
    public static String binaryName() {
        return System.getProperty("os.name").startsWith("Windows") ? "ocx.exe" : "ocx";
    }

    private static void makeExecutable(Path file) {
        if (!file.toFile().setExecutable(true, true)) {
            throw new AssertionError("cannot make " + file + " executable");
        }
    }

    private static Path freshDirectory() throws IOException {
        return Files.createTempDirectory(ROOT, "bin");
    }

    private static Path createRoot() {
        try {
            Path root = Files.createTempDirectory("ocx-test-binaries");
            Runtime.getRuntime().addShutdownHook(new Thread(() -> delete(root)));
            return root;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void delete(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            // The operating system cleans a temporary directory up later.
        }
    }
}
