package apidoc;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import jdk.javadoc.doclet.Doclet.Option;

/** The options of one run. Gradle's Javadoc task always adds a title and {@code -notimestamp}; they are taken and ignored. */
final class Options {
    private static final Pattern MODULE = Pattern.compile("[a-z][a-z0-9-]*");

    Path out = Path.of("api");
    String module = "";
    /** Package names that get no page; a name also covers its subpackages. */
    final List<String> excluded = new ArrayList<>();
    /** Package prefixes whose types get a page link, also when the other module documents them. */
    final List<String> refPrefixes = new ArrayList<>();
    /** Package prefix to the base URL of its stock Javadoc, like javadoc's own {@code -link}. */
    final Map<String, String> links = new LinkedHashMap<>();

    Set<Option> supported() {
        return Set.of(
                option("-windowtitle", "title", a -> {}),
                option("-doctitle", "title", a -> {}),
                option("-notimestamp", 0, "", a -> {}),
                option("-d", "dir", a -> out = Path.of(a)),
                option("--module-label", "name", a -> module = a),
                option("--exclude-package", "package", excluded::add),
                option("--ref-prefix", "prefix", refPrefixes::add),
                option("--link", "prefix=url", a -> {
                    int eq = a.indexOf('=');
                    if (eq < 1) throw new IllegalStateException("--link takes prefix=url, not \"" + a + "\"");
                    links.put(a.substring(0, eq), a.substring(eq + 1));
                }));
    }

    /** Fails the run before any file is written when the module label cannot be a directory and a URL segment. */
    void validate() {
        if (!MODULE.matcher(module).matches()) {
            throw new IllegalStateException("--module-label must be lower case letters, digits and '-', starting with a letter; got \"" + module + "\"");
        }
    }

    private static Option option(String name, String parameter, Consumer<String> set) {
        return option(name, 1, parameter, set);
    }

    private static Option option(String name, int count, String parameter, Consumer<String> set) {
        return new Option() {
            @Override
            public int getArgumentCount() {
                return count;
            }

            @Override
            public String getDescription() {
                return name;
            }

            @Override
            public Kind getKind() {
                return Kind.STANDARD;
            }

            @Override
            public List<String> getNames() {
                return List.of(name);
            }

            @Override
            public String getParameters() {
                return parameter;
            }

            @Override
            public boolean process(String option, List<String> arguments) {
                set.accept(arguments.isEmpty() ? "" : arguments.get(0));
                return true;
            }
        };
    }
}
