package apidoc;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import javax.lang.model.SourceVersion;
import javax.tools.Diagnostic;
import jdk.javadoc.doclet.Doclet;
import jdk.javadoc.doclet.DocletEnvironment;
import jdk.javadoc.doclet.Reporter;

/**
 * Writes the public API of the documented sources as JSON for the docs site: {@code index.json} and one file per type
 * under {@code <-d>/<--module-label>/}. It runs under the javadoc tool, so javac does the name resolution; this code only
 * serializes, sanitizes and names anchors. The site reads the schema and nothing else.
 */
public final class ApiDoclet implements Doclet {
    private final Options options = new Options();
    private Reporter reporter;

    @Override
    public void init(Locale locale, Reporter reporter) {
        this.reporter = reporter;
    }

    @Override
    public String getName() {
        return "ApiDoclet";
    }

    @Override
    public Set<? extends Option> getSupportedOptions() {
        return options.supported();
    }

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latest();
    }

    /** A refused construct ends the run with one error line; a half-written module directory is never left behind. */
    @Override
    public boolean run(DocletEnvironment environment) {
        try {
            options.validate();
            var files = new Walk(options, environment).files();
            write(options.out.resolve(options.module), files.entrySet());
            return true;
        } catch (IllegalStateException refused) {
            reporter.print(Diagnostic.Kind.ERROR, refused.getMessage());
            return false;
        }
    }

    private static void write(Path dir, Set<? extends Map.Entry<String, String>> files) {
        try {
            if (Files.exists(dir)) {
                try (var old = Files.walk(dir)) {
                    for (var p : old.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
                }
            }
            Files.createDirectories(dir);
            for (var file : files) Files.writeString(dir.resolve(file.getKey()), file.getValue());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
