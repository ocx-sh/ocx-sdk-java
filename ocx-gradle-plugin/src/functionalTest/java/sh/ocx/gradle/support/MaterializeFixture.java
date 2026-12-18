package sh.ocx.gradle.support;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.stream.Stream;

/**
 * Writes one fixture project of the functional tests to a directory. The recording of the plugin guide starts from it
 * ({@code -Pocx.fixture=kts-basic -Pocx.out=<dir>} of the task {@code materializeFixture}).
 */
public final class MaterializeFixture {

    private MaterializeFixture() {}

    /**
     * Creates the fixture named by the system property {@code ocx.fixture} and copies it to {@code ocx.out}.
     *
     * @param args unused
     */
    public static void main(String[] args) {
        String fixture = FunctionalSupport.property("ocx.fixture");
        Path out = Paths.get(FunctionalSupport.property("ocx.out")).toAbsolutePath();
        Path source = FixtureProject.create(fixture).dir();
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path file : (Iterable<Path>) walk::iterator) {
                Path target = out.resolve(source.relativize(file).toString());
                if (Files.isDirectory(file)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "cannot write the fixture '" + fixture + "' to " + out, e);
        }
        System.out.println(out);
    }
}
