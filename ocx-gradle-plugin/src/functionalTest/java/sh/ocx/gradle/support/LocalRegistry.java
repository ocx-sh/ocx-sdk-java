package sh.ocx.gradle.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/** The local registry the driver starts, and a package seeded into it. */
public final class LocalRegistry {

    private final String address;

    private LocalRegistry(String address) {
        this.address = address;
    }

    /** Reads {@code OCX_SDK_TEST_REGISTRY} and fails naming it when the driver set none. */
    public static LocalRegistry fromEnvironment() {
        return new LocalRegistry(FunctionalSupport.environment("OCX_SDK_TEST_REGISTRY"));
    }

    /** Returns the registry as {@code host:port}. */
    public String address() {
        return address;
    }

    /**
     * Builds a platform-neutral package whose one executable is a {@code sh} script that prints a line, and pushes it.
     *
     * @param work a directory the content and the bundle are written to
     * @param repository the repository name below the registry
     * @param tag the tag to push
     * @return the identifier the package is reachable under, without a digest
     */
    public String seedPackage(Path work, String repository, String tag) {
        String identifier = address + "/" + repository + ":" + tag;
        Path content = work.resolve("content");
        Path bin = content.resolve("bin");
        Path metadata = work.resolve("metadata.json");
        Path bundle = work.resolve("bundle.tar.gz");
        try {
            Files.createDirectories(bin);
            Path tool = bin.resolve("hello");
            Files.writeString(
                    tool,
                    "#!/bin/sh\necho hello from " + repository + "\n",
                    StandardCharsets.UTF_8);
            Files.setPosixFilePermissions(tool, PosixFilePermissions.fromString("rwxr-xr-x"));
            Files.writeString(
                    metadata,
                    "{\"type\":\"bundle\",\"version\":1,\"env\":[{\"key\":\"PATH\",\"type\":\"path\",\"required\":true,\"visibility\":\"public\",\"value\":\"${installPath}/bin\"}]}",
                    StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("cannot write the package content below " + work, e);
        }
        Map<String, String> env =
                Map.of(
                        "OCX_HOME",
                        work.resolve("home").toString(),
                        "OCX_INSECURE_REGISTRIES",
                        address);
        ocx(
                work,
                env,
                "package",
                "create",
                content.toString(),
                "-i",
                identifier,
                "-p",
                "any",
                "-o",
                bundle.toString(),
                "-m",
                metadata.toString());
        ocx(
                work,
                env,
                "package",
                "push",
                "-i",
                identifier,
                "-p",
                "any",
                "-m",
                work.resolve("bundle-metadata.json").toString(),
                bundle.toString());
        return identifier;
    }

    private static void ocx(Path work, Map<String, String> env, String... arguments) {
        List<String> command = new ArrayList<>();
        command.add(FunctionalSupport.environment("OCX_SDK_TEST_BINARY"));
        command.addAll(List.of(arguments));
        ProcessBuilder builder =
                new ProcessBuilder(command).directory(work.toFile()).redirectErrorStream(true);
        builder.environment().putAll(env);
        Path out = work.resolve("ocx-step.log");
        builder.redirectOutput(out.toFile());
        try {
            Process process = builder.start();
            if (!process.waitFor(5, TimeUnit.MINUTES)) {
                process.destroyForcibly();
                throw new IllegalStateException(
                        "`ocx " + String.join(" ", arguments) + "` did not end within 5 minutes");
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException(
                        "`ocx "
                                + String.join(" ", arguments)
                                + "` exited "
                                + process.exitValue()
                                + ": "
                                + Files.readString(out, StandardCharsets.UTF_8));
            }
        } catch (IOException e) {
            throw new UncheckedIOException("cannot run ocx in " + work, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(
                    "interrupted while running `ocx " + String.join(" ", arguments) + "`", e);
        }
    }
}
