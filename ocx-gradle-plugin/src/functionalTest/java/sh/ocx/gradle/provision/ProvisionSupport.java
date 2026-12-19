package sh.ocx.gradle.provision;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.gradle.testkit.runner.GradleRunner;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/** What the provision tests share: a runner with a home of its own, the environment of a build that finds no ocx. */
final class ProvisionSupport {
    private static final Pattern VERSION = Pattern.compile("\"version\"\\s*:\\s*\"([^\"]+)\"");

    private ProvisionSupport() {}

    static Map<String, String> noDownloadEnvironment() {
        Map<String, String> env = new LinkedHashMap<>();
        env.put("OCX_BINARY_PIN", "");
        env.put("PATH", "/usr/bin:/bin");
        return env;
    }

    /** A runner with a Gradle user home of its own, no {@code sh.ocx.binary} and, when asked, online. */
    static GradleRunner runner(
            FixtureProject project,
            Path home,
            boolean offline,
            Map<String, String> env,
            String... arguments) {
        GradleRunner base = FunctionalSupport.runner(project.dir(), env, List.of(arguments));
        List<String> kept =
                base.getArguments().stream()
                        .filter(argument ->
                                !argument.equals(
                                        "-Psh.ocx.binary="
                                                + FunctionalSupport.environment(
                                                        "OCX_SDK_TEST_BINARY")))
                        .filter(argument -> offline || !argument.equals("--offline"))
                        .toList();
        List<String> all = new java.util.ArrayList<>(kept);
        try {
            Files.createDirectories(home);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return base.withTestKitDir(home.toFile()).withArguments(all);
    }

    static boolean installed(Path home) throws IOException {
        Path cache = home.resolve("caches").resolve("sh.ocx");
        if (!Files.isDirectory(cache)) {
            return false;
        }
        try (Stream<Path> walk = Files.walk(cache)) {
            return walk.anyMatch(
                    p -> p.getFileName().toString().equals("ocx") && Files.isRegularFile(p));
        }
    }

    static String versionOf(Path binary) throws IOException {
        Process process =
                new ProcessBuilder(binary.toString(), "--format", "json", "version")
                        .redirectErrorStream(true)
                        .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            if (!process.waitFor(120, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IOException("ocx version did not end");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
        Matcher found = VERSION.matcher(output);
        if (!found.find()) {
            throw new IOException("no version in: " + output);
        }
        return found.group(1);
    }
}
