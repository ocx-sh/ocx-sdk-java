package sh.ocx.sdk.apishape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.Outcome;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.Streamed;
import sh.ocx.sdk.json.JsonValue;

/**
 * C-104 to C-109, C-113, C-128, C-136, S-108, S-118: the shape of the public API, read by reflection from the compiled output
 * directory of the main source set, so a class the generator adds is checked without a hand list.
 */
class ApiShapeTest {
    private static final String SDK = "sh.ocx.sdk";
    private static final String TYPES = "sh.ocx.sdk.types";
    private static final String JSON = "sh.ocx.sdk.json";
    private static final List<String> PACKAGES = List.of(SDK, TYPES, JSON);

    /** Every class of the three packages, nested ones included, as loaded by the test JVM. */
    private static List<Class<?>> allClasses() throws IOException, URISyntaxException {
        Path root = Path.of(Ocx.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(root), "the main classes are not a directory: " + root);
        List<Class<?>> classes = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".class")).sorted().toList()) {
                String name = root.relativize(file).toString().replace('/', '.').replace('\\', '.');
                name = name.substring(0, name.length() - ".class".length());
                if (PACKAGES.contains(name.substring(0, Math.max(0, name.lastIndexOf('.'))))
                        && !name.endsWith("module-info")
                        && !name.endsWith("package-info")) {
                    try {
                        classes.add(Class.forName(name, false, Ocx.class.getClassLoader()));
                    } catch (ClassNotFoundException e) {
                        throw new AssertionError(name, e);
                    }
                }
            }
        }
        assertTrue(classes.size() > 100, "read " + classes.size() + " classes from " + root);
        return classes;
    }

    private static List<Class<?>> publicClasses() throws IOException, URISyntaxException {
        return allClasses().stream().filter(ApiShapeTest::isPublicApi).toList();
    }

    private static boolean isPublicApi(Class<?> c) {
        for (Class<?> k = c; k != null; k = k.getEnclosingClass()) {
            if (!Modifier.isPublic(k.getModifiers())) {
                return false;
            }
        }
        return true;
    }

    /** C-106 to C-109, S-108. */
    @Test
    void contractTypesAreOpenFinalClasses() throws Exception {
        List<String> violations = new ArrayList<>();
        Set<String> sealedTypes = new TreeSet<>();
        Set<Class<?>> choices = choiceTypes();
        for (Class<?> c : publicClasses()) {
            String name = c.getName();
            if (c.isSealed()) {
                sealedTypes.add(name);
            }
            boolean contractPackage =
                    c.getPackageName().equals(TYPES) || c.getPackageName().equals(SDK);
            if (contractPackage && (c.isRecord() || (c.isEnum() && !choices.contains(c)))) {
                violations.add(name + ": a record or Java enum (C-106, C-107)");
            }
            if (contractPackage && c.isSealed()) {
                violations.add(name + ": sealed (C-108)");
            }
            if (!c.getPackageName().equals(TYPES) || c.isAnnotation() || c.isInterface()) {
                continue;
            }
            for (Constructor<?> k : c.getDeclaredConstructors()) {
                if (Modifier.isPublic(k.getModifiers()) || Modifier.isProtected(k.getModifiers())) {
                    violations.add(name + ": public or protected constructor " + k + " (C-106)");
                }
            }
            for (Field f : c.getDeclaredFields()) {
                int m = f.getModifiers();
                if (Modifier.isPublic(m)
                        && Modifier.isStatic(m)
                        && Modifier.isFinal(m)
                        && (f.getType().isPrimitive() || f.getType() == String.class)) {
                    violations.add(
                            name
                                    + ": public static final "
                                    + f.getType().getSimpleName()
                                    + " "
                                    + f.getName()
                                    + " (C-109)");
                }
            }
            boolean hasArms = false;
            for (Class<?> nested : c.getDeclaredClasses()) {
                hasArms |=
                        Modifier.isPublic(nested.getModifiers())
                                && c.isAssignableFrom(nested)
                                && nested != c;
            }
            if (hasArms && !Modifier.isAbstract(c.getModifiers())) {
                violations.add(name + ": a union that is not abstract (C-108)");
            }
            if (!hasArms
                    && !c.getName().equals(TYPES + ".Model")
                    && !Modifier.isFinal(c.getModifiers())
                    && !c.isMemberClass()) {
                violations.add(name + ": not final (C-106)");
            }
            // design_generated_java_layer.md: an integer open enum keeps `long getValue()`; boxing
            // covers report fields.
            boolean openEnum =
                    Stream.of(c.getDeclaredMethods()).anyMatch(g -> g.getName().equals("isKnown"));
            for (Method g : c.getDeclaredMethods()) {
                if (!(openEnum && g.getName().equals("getValue"))
                        && Modifier.isPublic(g.getModifiers())
                        && !Modifier.isStatic(g.getModifiers())
                        && g.getParameterCount() == 0
                        && g.getName().startsWith("get")
                        && g.getReturnType().isPrimitive()
                        && g.getReturnType() != void.class) {
                    violations.add(
                            name
                                    + ": getter "
                                    + g.getName()
                                    + " returns primitive "
                                    + g.getReturnType()
                                    + " (C-106)");
                }
            }
        }
        if (!sealedTypes.equals(Set.of(JsonValue.class.getName()))) {
            violations.add(
                    "sealed types are "
                            + sealedTypes
                            + ", expected only "
                            + JsonValue.class.getName()
                            + " (C-108)");
        }
        assertEquals(List.of(), violations, "contract type shape violations");
    }

    /** The enums a caller passes to a setter of an argument class; no other class makes an enum a choice type. */
    private static Set<Class<?>> choiceTypes() throws IOException, URISyntaxException {
        Set<Class<?>> choices = new LinkedHashSet<>();
        for (Class<?> c : publicClasses()) {
            if (c != GlobalOptions.class
                    && !(c.getPackageName().equals(SDK) && c.getSimpleName().endsWith("Args"))) {
                continue;
            }
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isPublic(m.getModifiers()) && m.getName().startsWith("with")) {
                    Stream.of(m.getParameterTypes()).filter(Class::isEnum).forEach(choices::add);
                }
            }
        }
        return choices;
    }

    /** C-136: a choice type is a Java enum because {@code ocx} never sends one back, so no value can be unknown. */
    @Test
    void choiceTypesAreInputOnly() throws Exception {
        Set<Class<?>> choices = choiceTypes();
        assertEquals(16, choices.size(), "choice types: " + choices);
        List<String> problems = new ArrayList<>();
        for (Class<?> choice : choices) {
            if (!choice.getPackageName().equals(SDK)
                    || !choice.getSimpleName().endsWith("Choice")) {
                problems.add(choice.getName() + ": not a <Flag>Choice of " + SDK);
            }
            Method value = choice.getMethod("value");
            Set<Object> texts = new HashSet<>();
            for (Object constant : choice.getEnumConstants()) {
                Object text = value.invoke(constant);
                if (!(text instanceof String s) || s.isEmpty() || !texts.add(s)) {
                    problems.add(choice.getName() + "." + constant + ": wire text " + text);
                }
            }
        }
        for (Class<?> c : publicClasses()) {
            for (Method m : c.getDeclaredMethods()) {
                for (Class<?> choice : choices) {
                    if (c != choice
                            && Modifier.isPublic(m.getModifiers())
                            && m.getGenericReturnType().getTypeName().contains(choice.getName())) {
                        problems.add(c.getName() + "." + m.getName() + " returns " + choice);
                    }
                }
            }
            for (Field f : c.getDeclaredFields()) {
                for (Class<?> choice : choices) {
                    if (c != choice
                            && Modifier.isPublic(f.getModifiers())
                            && f.getGenericType().getTypeName().contains(choice.getName())) {
                        problems.add(c.getName() + "." + f.getName() + " holds " + choice);
                    }
                }
            }
        }
        assertEquals(List.of(), problems, "choice type violations");
    }

    /** One command with its Args class, as the generator names them. */
    private static String argsClassOf(String command) {
        StringBuilder b = new StringBuilder(SDK).append('.');
        for (String word : command.split(" ", -1)) {
            for (String part : word.split("-", -1)) {
                b.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return b.append("Args").toString();
    }

    private static List<Method> publicCommandMethods() {
        return Stream.of(Ocx.class.getDeclaredMethods())
                .filter(m ->
                        Modifier.isPublic(m.getModifiers()) && !Modifier.isStatic(m.getModifiers()))
                .toList();
    }

    /** C-113, C-128, S-118. */
    @Test
    void everyCommandTakesItsArgs() throws Exception {
        List<String> problems = new ArrayList<>();
        List<Method> methods = publicCommandMethods();
        for (String command : Contract.commands()) {
            Class<?> args;
            try {
                args = Class.forName(argsClassOf(command), false, Ocx.class.getClassLoader());
            } catch (ClassNotFoundException e) {
                problems.add(command + ": no Args class " + argsClassOf(command));
                continue;
            }
            List<Method> withArgs =
                    methods.stream()
                            .filter(m ->
                                    m.getParameterCount() == 1 && m.getParameterTypes()[0] == args)
                            .toList();
            List<Method> withStdio =
                    methods.stream()
                            .filter(m ->
                                    m.getParameterCount() == 2
                                            && m.getParameterTypes()[0] == args
                                            && m.getParameterTypes()[1]
                                                    .getSimpleName()
                                                    .equals("Stdio"))
                            .toList();
            if (withArgs.size() != 1) {
                problems.add(
                        command
                                + ": "
                                + withArgs.size()
                                + " methods taking "
                                + args.getSimpleName()
                                + ", expected 1");
                continue;
            }
            String name = withArgs.get(0).getName();
            boolean noRequired =
                    Stream.of(args.getConstructors()).anyMatch(k -> k.getParameterCount() == 0);
            long bare =
                    methods.stream()
                            .filter(m -> m.getParameterCount() == 0 && m.getName().equals(name))
                            .count();
            if (noRequired != (bare == 1) || bare > 1) {
                problems.add(
                        command
                                + ": "
                                + bare
                                + " no-argument overloads but required arguments are "
                                + (noRequired ? "absent" : "present"));
            }
            boolean passthrough = Contract.isPassthrough(command);
            if (passthrough != (withStdio.size() == 1)
                    || (passthrough && withStdio.get(0).getReturnType() != Streamed.class)
                    || withStdio.size() > 1) {
                problems.add(
                        command
                                + ": passthrough is "
                                + passthrough
                                + " but "
                                + withStdio.size()
                                + " (Args, Stdio) overloads");
            }
        }
        for (Class<?> c : publicClasses()) {
            for (Method m : c.getDeclaredMethods()) {
                if (Modifier.isPublic(m.getModifiers()) || Modifier.isProtected(m.getModifiers())) {
                    List<Type> types = new ArrayList<>(List.of(m.getGenericParameterTypes()));
                    types.add(m.getGenericReturnType());
                    types.stream()
                            .filter(t -> t.getTypeName().contains("java.util.Optional"))
                            .forEach(t ->
                                    problems.add(
                                            c.getName()
                                                    + "."
                                                    + m.getName()
                                                    + ": Optional in the signature"));
                }
            }
            for (java.lang.reflect.Constructor<?> k : c.getDeclaredConstructors()) {
                if (Modifier.isPublic(k.getModifiers()) || Modifier.isProtected(k.getModifiers())) {
                    for (Type t : k.getGenericParameterTypes()) {
                        if (t.getTypeName().contains("java.util.Optional")) {
                            problems.add(c.getName() + ": Optional in a constructor signature");
                        }
                    }
                }
            }
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isPublic(f.getModifiers())
                        && f.getGenericType().getTypeName().contains("java.util.Optional")) {
                    problems.add(c.getName() + "." + f.getName() + ": Optional field");
                }
            }
        }
        assertEquals(List.of(), problems, "command surface violations");
    }

    /** SDK-IDIOM-01: the plumbing is package-private. */
    @Test
    void plumbingIsNotPublic() throws Exception {
        Map<String, String> plumbing = new TreeMap<>();
        for (String n : List.of("Argv", "Spawn", "ChildEnvironment", "Launcher", "Pump")) {
            plumbing.put(SDK + "." + n, n);
        }
        for (String n : List.of("Wire", "Unknowns")) {
            plumbing.put(TYPES + "." + n, n);
        }
        for (String n : List.of("JsonReader", "JsonWriter")) {
            plumbing.put(JSON + "." + n, n);
        }
        List<String> problems = new ArrayList<>();
        for (String name : plumbing.keySet()) {
            Class<?> c = Class.forName(name, false, Ocx.class.getClassLoader());
            if (Modifier.isPublic(c.getModifiers())) {
                problems.add(name + " is public");
            }
        }
        for (Constructor<?> k : Streamed.class.getDeclaredConstructors()) {
            if (Modifier.isPublic(k.getModifiers()) || Modifier.isProtected(k.getModifiers())) {
                problems.add("Streamed has a public constructor " + k);
            }
        }
        assertEquals(List.of(), problems, "plumbing exposure");
    }

    /** C-104: 37 report, 10 outcome, 7 empty, 24 raw. */
    @Test
    void returnShapesFollowTheClassification() throws Exception {
        Map<String, Integer> counts =
                new HashMap<>(Map.of("report", 0, "outcome", 0, "empty", 0, "raw", 0));
        for (String command : Contract.commands()) {
            Class<?> args = Class.forName(argsClassOf(command), false, Ocx.class.getClassLoader());
            Method m =
                    publicCommandMethods().stream()
                            .filter(x ->
                                    x.getParameterCount() == 1 && x.getParameterTypes()[0] == args)
                            .findFirst()
                            .orElseGet(() -> fail("no method for " + command));
            Class<?> r = m.getReturnType();
            String shape =
                    r == void.class
                            ? "empty"
                            : r == Raw.class ? "raw" : r == Outcome.class ? "outcome" : "report";
            counts.merge(shape, 1, Integer::sum);
        }
        assertEquals(Map.of("report", 37, "outcome", 10, "empty", 7, "raw", 24), counts);
    }

    /** C-105: no simple name in two packages, no two class paths equal under case folding. */
    @Test
    void noSimpleNameInTwoPackages() throws Exception {
        Map<String, String> bySimple = new HashMap<>();
        Map<String, String> byFolded = new HashMap<>();
        List<String> problems = new ArrayList<>();
        for (Class<?> c : allClasses()) {
            if (c.getEnclosingClass() != null) {
                continue;
            }
            String folded = c.getName().toLowerCase(Locale.ROOT);
            String other = byFolded.put(folded, c.getName());
            if (other != null) {
                problems.add(c.getName() + " and " + other + " differ only in case");
            }
            if (!Modifier.isPublic(c.getModifiers())) {
                continue;
            }
            String clash = bySimple.put(c.getSimpleName(), c.getName());
            if (clash != null) {
                problems.add(c.getSimpleName() + " is in both " + clash + " and " + c.getName());
            }
        }
        assertEquals(List.of(), problems, "name collisions");
    }
}
