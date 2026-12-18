package sh.ocx.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import groovy.lang.Closure;
import java.io.IOException;
import java.io.Serializable;
import java.io.UncheckedIOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Member;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.gradle.api.Action;
import org.gradle.api.provider.ValueSource;
import org.gradle.api.provider.ValueSourceParameters;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.gradle.internal.OcxServiceState;

/**
 * The shape rules of the public surface, run over the compiled classes of {@code sh.ocx.gradle}. The
 * rules are functions over a class list, so the negative controls below run them over classes that break each rule.
 */
class ApiShapeTest {
    private static final String PUBLIC_PACKAGE = "sh.ocx.gradle";
    private static final String INTERNAL_PACKAGE = "sh.ocx.gradle.internal";

    /** The one public member allowed to name an internal type. */
    private static final String ALLOWED_INTERNAL_MEMBER = "sh.ocx.gradle.OcxService#internalState";

    /** The main sources of this module; Gradle runs the tests with the module directory as the working directory. */
    private static final Path MAIN_SOURCES = Path.of("src/main/java").toAbsolutePath();

    /**
     * The one file that reads the message of a wire error document. It shows the text to the reader and never decides on
     * it (SDK-ERR-01), so the file may hold exactly this many calls.
     */
    private static final Map<String, Integer> MESSAGE_READS =
            Map.of("sh/ocx/gradle/internal/ExecRunner.java", 1);

    /**
     * The files that read the process environment of the Gradle daemon (SDK-WRAP-01). The launcher reads it on every
     * call so that Gradle sees a change when it fingerprints a task, the service state reads the daemon PATH, and the
     * capture value source reads it inside {@code obtain()}, where the configuration cache does not record it.
     */
    private static final Set<String> ENVIRONMENT_READS =
            Set.of(
                    "sh/ocx/gradle/internal/CaptureValueSource.java",
                    "sh/ocx/gradle/internal/LauncherImpl.java",
                    "sh/ocx/gradle/internal/OcxServiceState.java");

    /**
     * The files that may read the whole environment with {@code System.getenv()}, and how many such calls each may hold.
     * A whole-map read in the launcher records every variable as a configuration input, so the launcher holds one, the
     * getter of the settings, which Gradle calls when it fingerprints a task. The service state reads the daemon PATH.
     */
    private static final Map<String, Integer> WHOLE_ENVIRONMENT_READS =
            Map.of(
                    "sh/ocx/gradle/internal/LauncherImpl.java", 1,
                    "sh/ocx/gradle/internal/OcxServiceState.java", 1);

    private static final Pattern WHOLE_ENVIRONMENT_CALL =
            Pattern.compile("\\bSystem\\s*\\.\\s*getenv\\s*\\(\\s*\\)");

    private static final Pattern MESSAGE_CALL =
            Pattern.compile("\\b(?:getMessage|getLocalizedMessage)\\s*\\(");
    private static final Pattern ENVIRONMENT_CALL =
            Pattern.compile("\\bSystem\\s*\\.\\s*getenv\\b");

    /** The calls that would make the plugin spawn a process or run a command itself (SDK-SPAWN-01). */
    private static final Map<String, Pattern> SPAWN_CALLS =
            Map.of(
                    "ProcessBuilder", Pattern.compile("\\bProcessBuilder\\b"),
                    "Runtime.exec",
                            Pattern.compile(
                                    "\\bRuntime\\s*\\.\\s*getRuntime\\s*\\(\\s*\\)\\s*\\.\\s*exec\\b"),
                    "ExecOperations", Pattern.compile("\\bExecOperations\\b"));

    /** A text block, a string, a char, a line comment or a block comment, in one pass. */
    private static final Pattern LITERAL_OR_COMMENT =
            Pattern.compile(
                    "\"\"\"(?:\\\\.|[^\\\\])*?\"\"\"|\"(?:\\\\.|[^\"\\\\\\n])*\"|'(?:\\\\.|[^'\\\\\\n])*'|//[^\\n]*|/\\*.*?\\*/",
                    Pattern.DOTALL);

    /** Types of design section 2 that must be found, so an empty scan cannot pass. */
    private static final Set<String> EXPECTED_TYPES =
            Set.of(
                    "OcxPlugin",
                    "OcxExtension",
                    "OcxToolSpec",
                    "OcxSession",
                    "OcxLauncher",
                    "OcxExec",
                    "OcxService",
                    "OcxService$Parameters",
                    "OcxExecSpec",
                    "OcxExecResult",
                    "OcxCaptureSpec",
                    "OcxCapture",
                    "OcxCapture$Content",
                    "OcxEnvironment",
                    "OcxEnvironment$Entry",
                    "OcxToolException",
                    "OcxCommandException");

    // ---- the real surface
    // -------------------------------------------------------------------------------------

    @Test
    void theScanFindsEveryTypeOfDesignSectionTwo() {
        Set<String> simpleNames = new TreeSet<>();
        for (Class<?> type : publicSurface()) {
            simpleNames.add(type.getName().substring(PUBLIC_PACKAGE.length() + 1));
        }

        assertTrue(
                simpleNames.containsAll(EXPECTED_TYPES),
                () -> "the scan is missing types, found " + simpleNames);
    }

    @Test
    void publicSurfaceRules() {
        List<String> violations = new ArrayList<>();
        violations.addAll(optionalViolations(publicSurface()));
        violations.addAll(dslBlockViolations(publicSurface()));
        violations.addAll(overloadViolations(publicSurface()));
        violations.addAll(internalNameViolations(publicSurface()));
        violations.addAll(classShapeViolations(publicSurface()));

        assertEquals(List.of(), violations, "the public surface breaks its shape rules");
    }

    @Test
    void theServiceHasExactlyOneMemberThatNamesAnInternalType() {
        List<String> naming = membersNamingInternalTypes(publicSurface());

        assertEquals(List.of(ALLOWED_INTERNAL_MEMBER), naming, "one member names an internal type");
    }

    @Test
    void everyValueSourceResultTypeOverridesEqualsAndHashCode() {
        List<Class<?>> internal = internalClasses();
        Set<String> found = new TreeSet<>();
        for (Class<?> type : valueSourceResultTypes(internal)) {
            found.add(type.getName().substring(INTERNAL_PACKAGE.length() + 1));
        }

        assertTrue(
                found.containsAll(Set.of("CapturedBytes", "ExecResultValue", "EnvironmentValue")),
                () -> "the scan is missing result types, found " + found);
        assertEquals(List.of(), valueSourceResultViolations(internal));
    }

    @Test
    void theMainSourcesNameNoMessageRead() {
        assertTrue(mainSources(MAIN_SOURCES).size() > 20, "the scan found too few main sources");

        assertEquals(List.of(), messageReadViolations(MAIN_SOURCES));
    }

    @Test
    void theMainSourcesSpawnNothingAndReadTheEnvironmentOnlyWhereTheDesignSaysSo() {
        assertTrue(mainSources(MAIN_SOURCES).size() > 20, "the scan found too few main sources");

        assertEquals(List.of(), spawnAndEnvironmentViolations(MAIN_SOURCES));
    }

    // ---- negative controls: each rule can fail
    // ----------------------------------------------------------------

    /** Breaks the Optional rule. */
    public static final class BadOptional {
        /**
         * Takes an Optional.
         *
         * @param value the value
         */
        public void take(Optional<String> value) {}

        /**
         * Returns an Optional.
         *
         * @return the value
         */
        public Optional<String> give() {
            return Optional.empty();
        }
    }

    /** Breaks the block rule: a closure, an Action without a lower bound and a raw supplier. */
    public static final class BadBlock {
        /**
         * Takes a closure.
         *
         * @param block the block
         */
        public void closure(Closure<?> block) {}

        /**
         * Takes an Action of an exact type.
         *
         * @param block the block
         */
        public void exact(Action<String> block) {}

        /**
         * Takes a supplier.
         *
         * @param block the block
         */
        public void supplier(Supplier<String> block) {}

        /**
         * Takes a correct block.
         *
         * @param block the block
         */
        public void fine(Action<? super String> block) {}
    }

    /** Breaks the overload rule. */
    public static final class BadOverload {
        /**
         * One functional type.
         *
         * @param block the block
         */
        public void run(Action<? super String> block) {}

        /**
         * Another functional type.
         *
         * @param block the block
         */
        public void run(Runnable block) {}

        /**
         * A distinct overload.
         *
         * @param name a name
         */
        public void other(String name) {}

        /**
         * A distinct overload.
         *
         * @param block the block
         */
        public void other(Action<? super String> block) {}
    }

    /** Breaks the internal-type rule. */
    public static final class BadInternal {
        /**
         * Leaks an internal type.
         *
         * @return the state
         */
        public @Nullable OcxServiceState leak() {
            return null;
        }
    }

    /** Breaks the class-shape rule: public, neither final nor abstract. */
    public static class BadShape {}

    @Test
    void theOptionalRuleNamesTheOffendingMembers() {
        List<String> violations = optionalViolations(List.of(BadOptional.class));

        assertEquals(2, violations.size(), violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("take")), violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("give")), violations.toString());
    }

    @Test
    void theBlockRuleNamesEveryBlockThatIsNotAnActionOfASuperType() {
        List<String> violations = dslBlockViolations(List.of(BadBlock.class));

        assertEquals(3, violations.size(), violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("closure")), violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("exact")), violations.toString());
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("supplier")), violations.toString());
    }

    @Test
    void theOverloadRuleNamesOnlyTheMethodsThatDifferInFunctionalTypes() {
        List<String> violations = overloadViolations(List.of(BadOverload.class));

        assertEquals(1, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains("run"), violations.toString());
    }

    @Test
    void theInternalRuleNamesTheLeakingMember() {
        List<String> violations = internalNameViolations(List.of(BadInternal.class));

        assertEquals(1, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains("leak"), violations.toString());
    }

    @Test
    void theShapeRuleNamesAPublicClassThatIsNeitherFinalNorAbstract() {
        List<String> violations = classShapeViolations(List.of(BadShape.class));

        assertEquals(1, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains("BadShape"), violations.toString());
    }

    /** The result of a value source that breaks the equality rule. */
    public static final class BadResult implements Serializable {}

    /** A serializable type that a value source with a loose result type may return, and that breaks the rule. */
    public static final class BadLooseResult implements Serializable {}

    /** A serializable type that keeps the rule. */
    public static final class GoodResult implements Serializable {
        @Override
        public boolean equals(Object other) {
            return other instanceof GoodResult;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    /** A value source with a concrete result type. */
    public abstract static class BadSource
            implements ValueSource<BadResult, ValueSourceParameters.None> {}

    /** A value source whose declared result type is an interface. */
    public abstract static class LooseSource
            implements ValueSource<Serializable, ValueSourceParameters.None> {}

    @Test
    void theEqualityRuleNamesAConcreteResultTypeWithoutEquals() {
        List<String> violations =
                valueSourceResultViolations(List.of(BadSource.class, BadResult.class));

        assertEquals(2, violations.size(), violations.toString());
        assertTrue(
                violations.stream().allMatch(v -> v.contains("BadResult")), violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("equals")), violations.toString());
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("hashCode")), violations.toString());
    }

    @Test
    void theEqualityRuleNamesEveryImplementationOfAnInterfaceResultType() {
        List<String> violations =
                valueSourceResultViolations(
                        List.of(LooseSource.class, BadLooseResult.class, GoodResult.class));

        assertEquals(2, violations.size(), violations.toString());
        assertTrue(
                violations.stream().allMatch(v -> v.contains("BadLooseResult")),
                violations.toString());
        assertTrue(violations.stream().anyMatch(v -> v.contains("equals")), violations.toString());
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("hashCode")), violations.toString());
    }

    @Test
    void theMessageRuleNamesAReadOutsideTheAllowedFile(@TempDir Path root) throws IOException {
        write(
                root,
                "sh/ocx/gradle/OcxService.java",
                "class A { String m(Exception e) { return e.getMessage(); } }");
        write(
                root,
                "sh/ocx/gradle/Quiet.java",
                "// e.getMessage() in a comment\nclass B { String s = \"getMessage()\"; }");

        List<String> violations = messageReadViolations(root);

        assertEquals(1, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains("OcxService.java:1"), violations.toString());
    }

    @Test
    void theMessageRuleNamesAnExtraReadInTheAllowedFile(@TempDir Path root) throws IOException {
        write(
                root,
                "sh/ocx/gradle/internal/ExecRunner.java",
                "class A { String m(Exception e) { return e.getMessage() + e.getLocalizedMessage(); } }");

        List<String> violations = messageReadViolations(root);

        assertEquals(1, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains("ExecRunner.java"), violations.toString());
    }

    @Test
    void theSpawnRuleNamesEachSpawnPathAndAnEnvironmentReadOutsideTheAllowedFiles(
            @TempDir Path root) throws IOException {
        write(root, "sh/ocx/gradle/A.java", "class A { Object o = new ProcessBuilder(\"x\"); }");
        write(
                root,
                "sh/ocx/gradle/B.java",
                "class B { void r() { Runtime.getRuntime().exec(\"x\"); } }");
        write(root, "sh/ocx/gradle/C.java", "class C { ExecOperations ops; }");
        write(root, "sh/ocx/gradle/D.java", "class D { String v = System.getenv(\"X\"); }");
        write(
                root,
                "sh/ocx/gradle/internal/LauncherImpl.java",
                "class L { Object v = System.getenv(); }");

        List<String> violations = spawnAndEnvironmentViolations(root);

        assertEquals(4 + 2, violations.size(), violations.toString());
        for (String name : List.of("A.java", "B.java", "C.java", "D.java")) {
            assertTrue(violations.stream().anyMatch(v -> v.contains(name)), violations.toString());
        }
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("CaptureValueSource.java")),
                violations.toString());
        assertTrue(
                violations.stream().anyMatch(v -> v.contains("OcxServiceState.java")),
                violations.toString());
    }

    @Test
    void theEnvironmentRuleNamesASecondWholeMapReadInTheLauncherButNotAReadByName(
            @TempDir Path root) throws IOException {
        write(
                root,
                "sh/ocx/gradle/internal/LauncherImpl.java",
                "class L { Object a = System.getenv(); String b = System.getenv(\"OCX_X\"); }");
        write(
                root,
                "sh/ocx/gradle/internal/CaptureValueSource.java",
                "class C { String p = System.getenv(\"PATH\"); }");
        write(
                root,
                "sh/ocx/gradle/internal/OcxServiceState.java",
                "class S { Object a = System.getenv(); }");
        assertEquals(List.of(), spawnAndEnvironmentViolations(root));

        write(
                root,
                "sh/ocx/gradle/internal/LauncherImpl.java",
                "class L { Object a = System.getenv(); Object b = System . getenv ( ); }");
        List<String> violations = spawnAndEnvironmentViolations(root);

        assertEquals(1, violations.size(), violations.toString());
        assertTrue(violations.get(0).contains("LauncherImpl.java"), violations.toString());
        assertTrue(violations.get(0).contains("whole environment"), violations.toString());
    }

    private static void write(Path root, String name, String text) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    // ---- rules
    // ------------------------------------------------------------------------------------------------

    private static List<String> optionalViolations(Collection<Class<?>> types) {
        List<String> found = new ArrayList<>();
        for (Class<?> type : types) {
            for (Member member : exposedMembers(type)) {
                for (Class<?> named : namedTypes(member)) {
                    if (named.getName().startsWith("java.util.Optional")) {
                        found.add(describe(member) + " names " + named.getName());
                    }
                }
            }
        }
        return found;
    }

    private static List<String> dslBlockViolations(Collection<Class<?>> types) {
        List<String> found = new ArrayList<>();
        for (Class<?> type : types) {
            for (Member member : exposedMembers(type)) {
                if (member instanceof Field) {
                    continue;
                }
                Type[] parameters =
                        member instanceof Method method
                                ? method.getGenericParameterTypes()
                                : ((Constructor<?>) member).getGenericParameterTypes();
                for (Type parameter : parameters) {
                    Class<?> raw = rawClass(parameter);
                    if (isBlockType(raw) && !isActionOfASuperType(parameter)) {
                        found.add(
                                describe(member)
                                        + " takes a block that is not Action<? super T>: "
                                        + parameter.getTypeName());
                    }
                }
            }
        }
        return found;
    }

    private static List<String> overloadViolations(Collection<Class<?>> types) {
        List<String> found = new ArrayList<>();
        for (Class<?> type : types) {
            List<Method> methods = new ArrayList<>();
            for (Member member : exposedMembers(type)) {
                if (member instanceof Method method) {
                    methods.add(method);
                }
            }
            for (int i = 0; i < methods.size(); i++) {
                for (int j = i + 1; j < methods.size(); j++) {
                    Method a = methods.get(i);
                    Method b = methods.get(j);
                    if (a.getName().equals(b.getName())
                            && differOnlyInBlockTypes(
                                    a.getParameterTypes(), b.getParameterTypes())) {
                        found.add(
                                type.getName()
                                        + "#"
                                        + a.getName()
                                        + " has two overloads that differ only in functional types");
                    }
                }
            }
        }
        return found;
    }

    private static boolean differOnlyInBlockTypes(Class<?>[] a, Class<?>[] b) {
        if (a.length != b.length) {
            return false;
        }
        boolean differs = false;
        for (int i = 0; i < a.length; i++) {
            if (a[i].equals(b[i])) {
                continue;
            }
            differs = true;
            if (!isBlockType(a[i]) || !isBlockType(b[i])) {
                return false;
            }
        }
        return differs;
    }

    private static List<String> internalNameViolations(Collection<Class<?>> types) {
        List<String> found = new ArrayList<>(membersNamingInternalTypes(types));
        found.remove(ALLOWED_INTERNAL_MEMBER);
        return found;
    }

    private static List<String> membersNamingInternalTypes(Collection<Class<?>> types) {
        List<String> found = new ArrayList<>();
        for (Class<?> type : types) {
            for (Type supertype : supertypes(type)) {
                if (namesInternal(supertype)) {
                    found.add(type.getName() + " extends or implements " + supertype.getTypeName());
                }
            }
            for (Member member : exposedMembers(type)) {
                for (Class<?> named : namedTypes(member)) {
                    if (named.getPackageName().equals(INTERNAL_PACKAGE)) {
                        found.add(type.getName() + "#" + member.getName());
                        break;
                    }
                }
            }
        }
        return found;
    }

    private static List<String> classShapeViolations(Collection<Class<?>> types) {
        List<String> found = new ArrayList<>();
        for (Class<?> type : types) {
            int modifiers = type.getModifiers();
            boolean fine =
                    type.isInterface()
                            || type.isEnum()
                            || type.isAnnotation()
                            || type.isRecord()
                            || Modifier.isFinal(modifiers)
                            || Modifier.isAbstract(modifiers)
                            // An exception type is public and extensible by design: Gradle reports
                            // it as the cause of a failure.
                            || Throwable.class.isAssignableFrom(type);
            if (!fine) {
                found.add(type.getName() + " is public and neither final nor abstract");
            }
        }
        return found;
    }

    private static List<String> valueSourceResultViolations(Collection<Class<?>> candidates) {
        List<String> found = new ArrayList<>();
        for (Class<?> type : valueSourceResultTypes(candidates)) {
            if (!declares(type, "equals", Object.class)) {
                found.add(
                        type.getName()
                                + " is returned by a value source and does not override equals");
            }
            if (!declares(type, "hashCode")) {
                found.add(
                        type.getName()
                                + " is returned by a value source and does not override hashCode");
            }
        }
        return found;
    }

    private static boolean declares(Class<?> type, String name, Class<?>... parameters) {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals(name)
                    && java.util.Arrays.equals(method.getParameterTypes(), parameters)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The types a value source returns: the type argument of each {@code ValueSource}, or, when that argument is an
     * interface, every concrete candidate that implements it; and the classes nested in those types.
     */
    private static Set<Class<?>> valueSourceResultTypes(Collection<Class<?>> candidates) {
        Set<Class<?>> results = new LinkedHashSet<>();
        for (Class<?> source : candidates) {
            if (source.isInterface() || !ValueSource.class.isAssignableFrom(source)) {
                continue;
            }
            Class<?> declared = valueSourceResult(source);
            if (declared == null || declared.equals(Object.class)) {
                continue;
            }
            if (isConcrete(declared)) {
                results.add(declared);
                continue;
            }
            for (Class<?> candidate : candidates) {
                if (isConcrete(candidate)
                        && declared.isAssignableFrom(candidate)
                        && !ValueSource.class.isAssignableFrom(candidate)) {
                    results.add(candidate);
                }
            }
        }
        Set<Class<?>> withNested = new LinkedHashSet<>(results);
        for (Class<?> result : results) {
            for (Class<?> nested : result.getDeclaredClasses()) {
                if (isConcrete(nested)) {
                    withNested.add(nested);
                }
            }
        }
        return withNested;
    }

    private static boolean isConcrete(Class<?> type) {
        return !type.isInterface()
                && !type.isEnum()
                && !type.isAnnotation()
                && !Modifier.isAbstract(type.getModifiers());
    }

    /** The first type argument of the {@code ValueSource} that a class implements, or null when it is not a class. */
    private static @Nullable Class<?> valueSourceResult(Class<?> source) {
        for (Class<?> c = source; c != null; c = c.getSuperclass()) {
            for (Type implemented : c.getGenericInterfaces()) {
                if (implemented instanceof ParameterizedType parameterized
                        && parameterized.getRawType().equals(ValueSource.class)) {
                    Type argument = parameterized.getActualTypeArguments()[0];
                    return argument instanceof Class<?> || argument instanceof ParameterizedType
                            ? rawClass(argument)
                            : null;
                }
            }
        }
        return null;
    }

    /** SDK-ERR-01: a message is read in the allowed files only, and an allowed file holds exactly the allowed count. */
    private static List<String> messageReadViolations(Path root) {
        List<String> found = new ArrayList<>();
        for (Path file : mainSources(root)) {
            String name = relative(root, file);
            List<Integer> lines = hitLines(file, MESSAGE_CALL);
            int allowed = MESSAGE_READS.getOrDefault(name, 0);
            if (lines.size() != allowed && (allowed > 0 || !lines.isEmpty())) {
                found.add(
                        name
                                + ":"
                                + (lines.isEmpty() ? 0 : lines.get(0))
                                + " reads a message "
                                + lines.size()
                                + " time(s), the rule allows "
                                + allowed);
            }
        }
        return found;
    }

    /** SDK-WRAP-01 and SDK-SPAWN-01: no spawn, and a read of the environment only in the allowed files. */
    private static List<String> spawnAndEnvironmentViolations(Path root) {
        List<String> found = new ArrayList<>();
        Set<String> readers = new TreeSet<>();
        for (Path file : mainSources(root)) {
            String name = relative(root, file);
            for (Map.Entry<String, Pattern> call : SPAWN_CALLS.entrySet()) {
                for (int line : hitLines(file, call.getValue())) {
                    found.add(name + ":" + line + " uses " + call.getKey());
                }
            }
            List<Integer> lines = hitLines(file, ENVIRONMENT_CALL);
            if (!lines.isEmpty()) {
                readers.add(name);
                if (!ENVIRONMENT_READS.contains(name)) {
                    found.add(name + ":" + lines.get(0) + " reads System.getenv");
                }
            }
            List<Integer> whole = hitLines(file, WHOLE_ENVIRONMENT_CALL);
            int allowedWhole = WHOLE_ENVIRONMENT_READS.getOrDefault(name, 0);
            if (whole.size() > allowedWhole) {
                found.add(
                        name
                                + ":"
                                + whole.get(allowedWhole)
                                + " reads the whole environment "
                                + whole.size()
                                + " time(s), the rule allows "
                                + allowedWhole);
            }
        }
        // An entry that no longer reads the environment is dropped, so the list cannot go stale.
        for (String allowed : ENVIRONMENT_READS) {
            if (!readers.contains(allowed)) {
                found.add(allowed + " is allowed to read System.getenv and does not");
            }
        }
        return found;
    }

    private static List<Path> mainSources(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }

    /** The 1-based lines of a pattern in a file, with comments and literal contents blanked and line numbers kept. */
    private static List<Integer> hitLines(Path file, Pattern pattern) {
        String text;
        try {
            text = Files.readString(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        StringBuilder blanked = new StringBuilder();
        Matcher literal = LITERAL_OR_COMMENT.matcher(text);
        int last = 0;
        while (literal.find()) {
            blanked.append(text, last, literal.start());
            String group = literal.group();
            String blank = group.replaceAll("[^\\n]", " ");
            // a literal keeps its quotes, so that getenv("X") differs from getenv()
            boolean quoted = group.charAt(0) == '"' || group.charAt(0) == '\'';
            blanked.append(
                    quoted
                            ? group.charAt(0)
                                    + blank.substring(1, blank.length() - 1)
                                    + group.charAt(group.length() - 1)
                            : blank);
            last = literal.end();
        }
        blanked.append(text, last, text.length());
        List<Integer> lines = new ArrayList<>();
        Matcher hit = pattern.matcher(blanked);
        while (hit.find()) {
            int line = 1;
            for (int i = 0; i < hit.start(); i++) {
                if (blanked.charAt(i) == '\n') {
                    line++;
                }
            }
            lines.add(line);
        }
        return lines;
    }

    // ---- reflection helpers
    // -----------------------------------------------------------------------------------

    private static boolean isBlockType(Class<?> type) {
        if (type.equals(Closure.class)) {
            return true;
        }
        return type.isInterface()
                && (type.equals(Action.class)
                        || type.isAnnotationPresent(FunctionalInterface.class)
                        || type.getPackageName().equals("java.util.function")
                        || type.equals(Runnable.class)
                        || type.equals(java.util.concurrent.Callable.class)
                        || type.equals(org.gradle.api.Transformer.class)
                        || type.equals(org.gradle.api.specs.Spec.class));
    }

    private static boolean isActionOfASuperType(Type parameter) {
        if (!(parameter instanceof ParameterizedType parameterized)
                || !parameterized.getRawType().equals(Action.class)) {
            return false;
        }
        Type argument = parameterized.getActualTypeArguments()[0];
        return argument instanceof WildcardType wildcard && wildcard.getLowerBounds().length > 0;
    }

    private static List<Member> exposedMembers(Class<?> type) {
        List<Member> members = new ArrayList<>();
        for (Method method : type.getDeclaredMethods()) {
            if (!method.isSynthetic() && isExposed(method.getModifiers())) {
                members.add(method);
            }
        }
        for (Constructor<?> constructor : type.getDeclaredConstructors()) {
            if (!constructor.isSynthetic() && isExposed(constructor.getModifiers())) {
                members.add(constructor);
            }
        }
        for (Field field : type.getDeclaredFields()) {
            if (!field.isSynthetic() && isExposed(field.getModifiers())) {
                members.add(field);
            }
        }
        return members;
    }

    private static boolean isExposed(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    private static String describe(Member member) {
        return member.getDeclaringClass().getName() + "#" + member.getName();
    }

    private static List<Type> supertypes(Class<?> type) {
        List<Type> supertypes = new ArrayList<>();
        if (type.getGenericSuperclass() != null) {
            supertypes.add(type.getGenericSuperclass());
        }
        supertypes.addAll(List.of(type.getGenericInterfaces()));
        return supertypes;
    }

    private static boolean namesInternal(Type type) {
        List<Class<?>> named = new ArrayList<>();
        collect(type, named);
        return named.stream().anyMatch(c -> c.getPackageName().equals(INTERNAL_PACKAGE));
    }

    /** Every class a member names in its signature: the field type, the return type, the parameters and the exceptions. */
    private static List<Class<?>> namedTypes(Member member) {
        List<Class<?>> named = new ArrayList<>();
        if (member instanceof Method method) {
            collect(method.getGenericReturnType(), named);
            for (Type parameter : method.getGenericParameterTypes()) {
                collect(parameter, named);
            }
            for (Type exception : method.getGenericExceptionTypes()) {
                collect(exception, named);
            }
        } else if (member instanceof Constructor<?> constructor) {
            for (Type parameter : constructor.getGenericParameterTypes()) {
                collect(parameter, named);
            }
            for (Type exception : constructor.getGenericExceptionTypes()) {
                collect(exception, named);
            }
        } else if (member instanceof Field field) {
            collect(field.getGenericType(), named);
        }
        return named;
    }

    private static void collect(Type type, List<Class<?>> into) {
        if (type instanceof Class<?> raw) {
            into.add(raw.isArray() ? raw.getComponentType() : raw);
            if (raw.isArray()) {
                collect(raw.getComponentType(), into);
                into.remove(into.size() - 2);
            }
        } else if (type instanceof ParameterizedType parameterized) {
            collect(parameterized.getRawType(), into);
            for (Type argument : parameterized.getActualTypeArguments()) {
                collect(argument, into);
            }
        } else if (type instanceof GenericArrayType array) {
            collect(array.getGenericComponentType(), into);
        } else if (type instanceof WildcardType wildcard) {
            for (Type bound : wildcard.getUpperBounds()) {
                collect(bound, into);
            }
            for (Type bound : wildcard.getLowerBounds()) {
                collect(bound, into);
            }
        } else if (type instanceof TypeVariable<?> variable) {
            for (Type bound : variable.getBounds()) {
                collect(bound, into);
            }
        }
    }

    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> raw) {
            return raw;
        }
        if (type instanceof ParameterizedType parameterized) {
            return rawClass(parameterized.getRawType());
        }
        return Object.class;
    }

    // ---- the scan
    // ---------------------------------------------------------------------------------------------

    /** Every public or protected class of {@code sh.ocx.gradle}, nested ones included, from the compiled output. */
    private static List<Class<?>> publicSurface() {
        List<Class<?>> types = new ArrayList<>();
        for (String name : classNamesOfPackage()) {
            Class<?> type;
            try {
                type = Class.forName(name, false, ApiShapeTest.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(
                        "The scan found " + name + " but cannot load it", e);
            }
            if (!type.isAnonymousClass() && !type.isSynthetic() && isExposedType(type)) {
                types.add(type);
            }
        }
        return types;
    }

    private static boolean isExposedType(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getEnclosingClass()) {
            if (!isExposed(c.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    /** Every class of {@code sh.ocx.gradle.internal}, whatever its visibility, from the compiled output. */
    private static List<Class<?>> internalClasses() {
        List<Class<?>> types = new ArrayList<>();
        for (String name : classNamesOfPackage(INTERNAL_PACKAGE)) {
            try {
                Class<?> type = Class.forName(name, false, ApiShapeTest.class.getClassLoader());
                if (!type.isAnonymousClass() && !type.isSynthetic()) {
                    types.add(type);
                }
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException(
                        "The scan found " + name + " but cannot load it", e);
            }
        }
        return types;
    }

    private static List<String> classNamesOfPackage() {
        return classNamesOfPackage(PUBLIC_PACKAGE);
    }

    private static List<String> classNamesOfPackage(String packageName) {
        String directory = packageName.replace('.', '/');
        Path location;
        try {
            location =
                    Path.of(
                            OcxPlugin.class
                                    .getProtectionDomain()
                                    .getCodeSource()
                                    .getLocation()
                                    .toURI());
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        List<String> names = new ArrayList<>();
        try {
            if (Files.isDirectory(location)) {
                try (Stream<Path> walk = Files.list(location.resolve(directory))) {
                    walk.map(p -> p.getFileName().toString())
                            .filter(n -> n.endsWith(".class") && !n.equals("package-info.class"))
                            .forEach(n ->
                                    names.add(
                                            packageName
                                                    + "."
                                                    + n.substring(
                                                            0, n.length() - ".class".length())));
                }
            } else {
                try (JarFile jar = new JarFile(location.toFile())) {
                    jar.stream()
                            .map(entry -> entry.getName())
                            .filter(n -> n.startsWith(directory + "/") && n.endsWith(".class"))
                            .filter(n -> n.indexOf('/', directory.length() + 1) < 0)
                            .filter(n -> !n.endsWith("package-info.class"))
                            .forEach(n ->
                                    names.add(
                                            n.substring(0, n.length() - ".class".length())
                                                    .replace('/', '.')));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return names;
    }
}
