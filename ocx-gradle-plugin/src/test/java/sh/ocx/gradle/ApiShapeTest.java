package sh.ocx.gradle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import groovy.lang.Closure;
import java.io.IOException;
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
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.gradle.api.Action;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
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

    private static List<String> classNamesOfPackage() {
        String directory = PUBLIC_PACKAGE.replace('.', '/');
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
                                            PUBLIC_PACKAGE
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
