package sh.ocx.sdk.handshape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.AnnotatedType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.TypeVariable;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.provision.Channel;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.retry.RetryPolicy;
import sh.ocx.sdk.retry.Sleeper;
import sh.ocx.sdk.session.Session;

/**
 * C-202, C-225, S-239, S-249, S-251: the public surface of the three hand packages reads as plain Java to Kotlin and
 * Groovy, only {@code OcxProvisionException} is a throwable, and the nullness of every public member matches the
 * committed snapshot.
 */
class HandApiShapeTest {
    private static final List<String> PACKAGES = List.of("session", "retry", "provision");
    private static final Set<String> NO_PUBLIC_CONSTRUCTOR =
            Set.of(
                    "sh.ocx.sdk.provision.OcxProvisionException",
                    "sh.ocx.sdk.provision.Found",
                    "sh.ocx.sdk.provision.Rejection",
                    "sh.ocx.sdk.provision.Provision",
                    "sh.ocx.sdk.session.Session",
                    "sh.ocx.sdk.retry.RetryPolicy",
                    "sh.ocx.sdk.provision.ProvisionOptions");
    private static final Set<String> SCOPE_FUNCTION_NAMES =
            Set.of("run", "apply", "let", "also", "with", "takeIf", "takeUnless", "use");

    /** Every class the build compiled into the three hand packages, loaded without initialization. */
    private static List<Class<?>> handClasses() throws IOException, URISyntaxException {
        Path root =
                Path.of(
                        Provision.class
                                .getProtectionDomain()
                                .getCodeSource()
                                .getLocation()
                                .toURI());
        assertTrue(
                Files.isDirectory(root), "the hand classes are read from a directory, not " + root);
        List<Class<?>> found = new ArrayList<>();
        for (String name : PACKAGES) {
            Path directory = root.resolve("sh").resolve("ocx").resolve("sdk").resolve(name);
            assertTrue(Files.isDirectory(directory), "no compiled package " + directory);
            try (Stream<Path> files = Files.list(directory)) {
                for (Path file : files.sorted().toList()) {
                    String simple = file.getFileName().toString();
                    if (!simple.endsWith(".class")
                            || simple.equals("package-info.class")
                            || simple.matches(".*\\$\\d.*")) {
                        continue;
                    }
                    String className =
                            "sh.ocx.sdk." + name + "." + simple.substring(0, simple.length() - 6);
                    try {
                        found.add(
                                Class.forName(className, false, Provision.class.getClassLoader()));
                    } catch (ClassNotFoundException e) {
                        throw new AssertionError("cannot load " + className, e);
                    }
                }
            }
        }
        assertTrue(
                found.size() >= 30,
                "the three hand packages hold at least 30 classes: " + found.size());
        return found;
    }

    private static List<Class<?>> publicClasses() throws IOException, URISyntaxException {
        List<Class<?>> result = new ArrayList<>();
        for (Class<?> type : handClasses()) {
            if (Modifier.isPublic(type.getModifiers())) {
                result.add(type);
            }
        }
        assertTrue(result.size() >= 10, "at least the ten public types: " + result);
        return result;
    }

    // ---- the checks, as functions over a class so a fixture can prove each one can fail

    static List<String> optionalInSignature(Class<?> type) {
        List<String> found = new ArrayList<>();
        for (Method m : type.getDeclaredMethods()) {
            if (isExposed(m.getModifiers()) && m.toGenericString().contains("Optional")) {
                found.add(type.getName() + "#" + m.getName());
            }
        }
        for (Constructor<?> c : type.getDeclaredConstructors()) {
            if (isExposed(c.getModifiers()) && c.toGenericString().contains("Optional")) {
                found.add(type.getName() + "#<init>");
            }
        }
        for (Field f : type.getDeclaredFields()) {
            if (isExposed(f.getModifiers()) && f.toGenericString().contains("Optional")) {
                found.add(type.getName() + "#" + f.getName());
            }
        }
        return found;
    }

    static List<String> functionalOverloads(Class<?> type) {
        Map<String, List<Method>> groups = new LinkedHashMap<>();
        for (Method m : type.getDeclaredMethods()) {
            if (Modifier.isPublic(m.getModifiers()) && !m.isSynthetic()) {
                groups.computeIfAbsent(
                                m.getName() + "/" + m.getParameterCount(), k -> new ArrayList<>())
                        .add(m);
            }
        }
        List<String> found = new ArrayList<>();
        for (List<Method> group : groups.values()) {
            for (int i = 0; i < group.size(); i++) {
                for (int j = i + 1; j < group.size(); j++) {
                    if (differOnlyInFunctionalTypes(group.get(i), group.get(j))) {
                        found.add(type.getName() + "#" + group.get(i).getName());
                    }
                }
            }
        }
        return found;
    }

    private static boolean differOnlyInFunctionalTypes(Method a, Method b) {
        Class<?>[] left = a.getParameterTypes();
        Class<?>[] right = b.getParameterTypes();
        boolean differs = false;
        for (int i = 0; i < left.length; i++) {
            if (left[i].equals(right[i])) {
                continue;
            }
            if (!isFunctional(left[i]) || !isFunctional(right[i])) {
                return false;
            }
            differs = true;
        }
        return differs;
    }

    private static boolean isFunctional(Class<?> type) {
        if (!type.isInterface()) {
            return false;
        }
        return Arrays.stream(type.getMethods())
                        .filter(m -> Modifier.isAbstract(m.getModifiers()))
                        .filter(m -> !isObjectMethod(m))
                        .count()
                == 1;
    }

    private static boolean isObjectMethod(Method m) {
        try {
            Object.class.getMethod(m.getName(), m.getParameterTypes());
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        }
    }

    private static boolean isExposed(int modifiers) {
        return Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers);
    }

    // ---- fixtures that break each rule

    @SuppressWarnings("unused")
    static final class BadOptional {
        public Optional<String> name() {
            return Optional.empty();
        }
    }

    @SuppressWarnings("unused")
    static final class BadOverload {
        public void submit(Runnable work) {}

        public void submit(Supplier<String> work) {}
    }

    @SuppressWarnings("unused")
    static final class GoodOverload {
        public void submit(String name) {}

        public void submit(Runnable work) {}
    }

    @Test
    void theChecksCanFail() {
        assertEquals(1, optionalInSignature(BadOptional.class).size());
        assertEquals(1, functionalOverloads(BadOverload.class).size());
        assertEquals(0, functionalOverloads(GoodOverload.class).size());
        assertEquals(0, optionalInSignature(GoodOverload.class).size());
    }

    @Test
    void surfaceIsKotlinAndGroovySafe() throws Exception {
        List<String> problems = new ArrayList<>();
        int checkedMethods = 0;
        for (Class<?> type : publicClasses()) {
            String name = type.getName();
            problems.addAll(optionalInSignature(type));
            problems.addAll(functionalOverloads(type));
            if (!type.isInterface() && !type.isEnum() && !Modifier.isFinal(type.getModifiers())) {
                problems.add(name + " is public and not final");
            }
            if (NO_PUBLIC_CONSTRUCTOR.contains(name) && type.getConstructors().length != 0) {
                problems.add(name + " has a public constructor");
            }
            for (Field field : type.getDeclaredFields()) {
                int m = field.getModifiers();
                if (field.isSynthetic()) {
                    continue;
                }
                if (!Modifier.isStatic(m) && !(Modifier.isPrivate(m) && Modifier.isFinal(m))) {
                    problems.add(
                            name
                                    + "."
                                    + field.getName()
                                    + " is an instance field that is not private final");
                }
                if (Modifier.isPublic(m)
                        && Modifier.isStatic(m)
                        && Modifier.isFinal(m)
                        && (field.getType().isPrimitive() || field.getType() == String.class)) {
                    problems.add(
                            name
                                    + "."
                                    + field.getName()
                                    + " is a public constant the compiler inlines");
                }
            }
            for (Method method : type.getDeclaredMethods()) {
                if (!Modifier.isPublic(method.getModifiers()) || method.isSynthetic()) {
                    continue;
                }
                checkedMethods++;
                String methodName = method.getName();
                if (methodName.startsWith("set")
                        && methodName.length() > 3
                        && Character.isUpperCase(methodName.charAt(3))) {
                    problems.add(name + "#" + methodName + " is a setter");
                }
                if (SCOPE_FUNCTION_NAMES.contains(methodName)) {
                    problems.add(
                            name + "#" + methodName + " is named after a Kotlin scope function");
                }
            }
        }
        assertTrue(checkedMethods >= 40, "the scan reaches the public methods: " + checkedMethods);
        assertEquals(List.of(), problems);
        long abstractMethods =
                Arrays.stream(Sleeper.class.getMethods())
                        .filter(m -> Modifier.isAbstract(m.getModifiers()))
                        .count();
        assertEquals(1, abstractMethods, "Sleeper has one abstract method");
        assertTrue(Sleeper.class.isInterface());
    }

    @Test
    void everyWitherReturnsANewInstanceAndLeavesTheReceiverUnchanged() throws Exception {
        Map<Class<?>, Object> receivers = new LinkedHashMap<>();
        receivers.put(Session.class, Session.empty());
        receivers.put(RetryPolicy.class, RetryPolicy.defaults());
        receivers.put(ProvisionOptions.class, ProvisionOptions.defaults());
        Map<Class<?>, Object> samples = new LinkedHashMap<>();
        samples.put(String.class, "x");
        samples.put(Path.class, Path.of("sample"));
        samples.put(Channel.class, Channel.NEXT);
        samples.put(boolean.class, true);
        samples.put(int.class, 7);
        samples.put(Duration.class, Duration.ofSeconds(3));
        samples.put(Map.class, Map.of("A", "b"));
        samples.put(CancelToken.class, new CancelToken());
        samples.put(Sleeper.class, (Sleeper) d -> {});
        samples.put(sh.ocx.sdk.EnvName.class, PublicEnv.OCX_EXTRA_CA_CERTS);
        int withers = 0;
        for (Map.Entry<Class<?>, Object> entry : receivers.entrySet()) {
            Object receiver = entry.getValue();
            for (Method method : entry.getKey().getDeclaredMethods()) {
                if (!Modifier.isPublic(method.getModifiers())
                        || !method.getName().startsWith("with")) {
                    continue;
                }
                Object[] args = new Object[method.getParameterCount()];
                for (int i = 0; i < args.length; i++) {
                    Class<?> p = method.getParameterTypes()[i];
                    assertTrue(samples.containsKey(p), "no sample for " + p + " of " + method);
                    args[i] = samples.get(p);
                }
                Map<String, Object> before = state(receiver);
                boolean changed = false;
                // A boolean wither is tried with both values, because one of them equals the
                // default.
                for (Object value :
                        method.getParameterTypes()[0] == boolean.class
                                ? new Object[] {true, false}
                                : new Object[] {args[0]}) {
                    Object[] tried = args.clone();
                    tried[0] = value;
                    Object result = method.invoke(receiver, tried);
                    assertNotSame(receiver, result, method.toString());
                    assertEquals(entry.getKey(), result.getClass(), method.toString());
                    assertEquals(before, state(receiver), "the receiver changed: " + method);
                    changed |= !state(result).equals(before);
                }
                assertTrue(changed, "the wither changed nothing: " + method);
                withers++;
            }
        }
        assertTrue(withers >= 18, "withers exercised: " + withers);
    }

    private static Map<String, Object> state(Object value) throws IllegalAccessException {
        Map<String, Object> state = new LinkedHashMap<>();
        for (Field f : value.getClass().getDeclaredFields()) {
            if (!Modifier.isStatic(f.getModifiers())) {
                f.setAccessible(true);
                state.put(f.getName(), f.get(value));
            }
        }
        assertFalse(state.isEmpty(), value.getClass() + " has no instance state");
        return state;
    }

    @Test
    void onlyProvisionDefinesAnException() throws Exception {
        List<String> throwables = new ArrayList<>();
        for (Class<?> type : handClasses()) {
            // A private nested exception is control flow inside one class and never reaches a
            // caller.
            if (Throwable.class.isAssignableFrom(type)
                    && !Modifier.isPrivate(type.getModifiers())) {
                throwables.add(type.getName());
            }
        }
        assertEquals(List.of(OcxProvisionException.class.getName()), throwables);
        assertEquals(RuntimeException.class, OcxProvisionException.class.getSuperclass());
    }

    // ---- the nullness snapshot

    private static final String NULLABLE = "org.jspecify.annotations.Nullable";

    static String render(AnnotatedType type) {
        StringBuilder out = new StringBuilder();
        boolean nullable =
                Arrays.stream(type.getAnnotations())
                        .anyMatch(a -> a.annotationType().getName().equals(NULLABLE));
        if (nullable) {
            out.append("@Nullable ");
        }
        out.append(type.getType().getTypeName().replaceAll("<.*", ""));
        if (type instanceof AnnotatedParameterizedType parameterized) {
            out.append(
                    Arrays.stream(parameterized.getAnnotatedActualTypeArguments())
                            .map(HandApiShapeTest::render)
                            .collect(Collectors.joining(", ", "<", ">")));
        }
        return out.toString();
    }

    private static String renderTypeParameters(Method method) {
        TypeVariable<Method>[] variables = method.getTypeParameters();
        if (variables.length == 0) {
            return "";
        }
        return Arrays.stream(variables)
                .map(v ->
                        v.getName()
                                + " extends "
                                + Arrays.stream(v.getAnnotatedBounds())
                                        .map(HandApiShapeTest::render)
                                        .collect(Collectors.joining(" & ")))
                .collect(Collectors.joining(", ", "<", "> "));
    }

    static List<String> dump(Class<?> type) {
        List<String> lines = new ArrayList<>();
        for (Constructor<?> c : type.getDeclaredConstructors()) {
            if (isExposed(c.getModifiers())) {
                lines.add(type.getName() + "#<init>(" + parameters(c) + ")");
            }
        }
        for (Method m : type.getDeclaredMethods()) {
            if (!isExposed(m.getModifiers()) || m.isSynthetic() || m.isBridge()) {
                continue;
            }
            if (type.isEnum() && (m.getName().equals("values") || m.getName().equals("valueOf"))) {
                continue;
            }
            lines.add(
                    type.getName()
                            + "#"
                            + renderTypeParameters(m)
                            + m.getName()
                            + "("
                            + parameters(m)
                            + ") : "
                            + render(m.getAnnotatedReturnType()));
        }
        return lines;
    }

    private static String parameters(Executable executable) {
        return Arrays.stream(executable.getAnnotatedParameterTypes())
                .map(HandApiShapeTest::render)
                .collect(Collectors.joining(", "));
    }

    @SuppressWarnings("unused")
    static final class NullableFixture {
        public @Nullable String maybe(@Nullable String in) {
            return in;
        }

        public <T extends @Nullable Object> T generic(Supplier<T> s) {
            return s.get();
        }
    }

    @Test
    void theNullnessDumpSeesNullableAnnotations() {
        List<String> lines = dump(NullableFixture.class);
        assertTrue(
                lines.stream()
                        .anyMatch(l ->
                                l.endsWith(
                                        "maybe(@Nullable java.lang.String) : @Nullable java.lang.String")),
                lines.toString());
        assertTrue(
                lines.stream()
                        .anyMatch(
                                l -> l.contains("<T extends @Nullable java.lang.Object> generic(")),
                lines.toString());
    }

    @Test
    void nullnessMatchesTheSnapshot() throws Exception {
        List<String> actual = new ArrayList<>();
        for (Class<?> type : publicClasses()) {
            actual.addAll(dump(type));
        }
        Set<String> actualSet = new TreeSet<>(actual);
        Set<String> expectedSet = new TreeSet<>();
        try (InputStream in =
                HandApiShapeTest.class
                        .getClassLoader()
                        .getResourceAsStream("api/hand-nullness.txt")) {
            assertTrue(in != null, "no api/hand-nullness.txt on the test class path");
            for (String line :
                    new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n", -1)) {
                if (!line.isBlank() && !line.startsWith("#")) {
                    expectedSet.add(line.strip());
                }
            }
        }
        assertTrue(
                expectedSet.size() >= 45,
                "the snapshot lists the public members: " + expectedSet.size());
        assertTrue(
                expectedSet.stream().anyMatch(l -> l.contains("@Nullable")),
                "the snapshot names a nullable member");
        Set<String> missing = new TreeSet<>(expectedSet);
        missing.removeAll(actualSet);
        Set<String> extra = new TreeSet<>(actualSet);
        extra.removeAll(expectedSet);
        assertEquals(
                List.of(),
                new ArrayList<>(missing),
                "in the snapshot but not in the code (a removed or changed member)");
        assertEquals(
                List.of(),
                new ArrayList<>(extra),
                "in the code but not in the snapshot (a new member: add it to hand-nullness.txt in the same commit)");
    }
}
