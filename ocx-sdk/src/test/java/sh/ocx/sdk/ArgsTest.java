package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** C-113, S-117: every {@code <Words>Args} class returns a new object from each {@code withX} and leaves the base as it was. */
class ArgsTest {
    private static final int FLOOR = 78;
    private static final int SETTER_FLOOR = 380;
    private static final int BARE_SETTER_FLOOR = 7;

    private static List<Class<?>> argsClasses()
            throws IOException, URISyntaxException, ClassNotFoundException {
        Path root = Path.of(Ocx.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        assertTrue(Files.isDirectory(root), "the main classes are not a directory: " + root);
        List<Class<?>> classes = new ArrayList<>();
        try (Stream<Path> files = Files.list(root.resolve("sh/ocx/sdk"))) {
            for (Path file : files.sorted().toList()) {
                String name = file.getFileName().toString();
                if (name.endsWith("Args.class")) {
                    classes.add(
                            Class.forName(
                                    "sh.ocx.sdk."
                                            + name.substring(
                                                    0, name.length() - ".class".length())));
                }
            }
        }
        return classes;
    }

    /** A plausible value of a parameter type: the types of the generated layer are strings, paths, lists, flags, choices and secrets. */
    private static Object placeholder(Type type) throws ReflectiveOperationException {
        String name = type.getTypeName();
        if (name.equals("boolean") || name.equals("java.lang.Boolean")) {
            return true;
        }
        if (name.equals("long") || name.equals("java.lang.Long")) {
            return 1L;
        }
        if (name.equals("int") || name.equals("java.lang.Integer")) {
            return 1;
        }
        if (name.equals("java.lang.String")) {
            return "x";
        }
        if (name.equals("java.nio.file.Path")) {
            return Path.of("x");
        }
        if (name.startsWith("java.util.List")) {
            return name.contains("Path") ? List.of(Path.of("x")) : List.of("x");
        }
        Class<?> cls = Class.forName(name);
        if (cls.isEnum()) {
            return cls.getEnumConstants()[0];
        }
        Method of = cls.getMethod("of", String.class);
        assertTrue(Modifier.isStatic(of.getModifiers()), name + ".of is not static");
        return of.invoke(null, "x");
    }

    @Test
    void settersReturnACopy() throws Exception {
        List<Class<?>> classes = argsClasses();
        assertTrue(
                classes.size() >= FLOOR,
                "found " + classes.size() + " Args classes, floor is " + FLOOR);
        int setters = 0;
        int bareSetters = 0;
        List<String> lost = new java.util.ArrayList<>();
        for (Class<?> cls : classes) {
            Constructor<?> ctor = null;
            for (Constructor<?> c : cls.getConstructors()) {
                if (ctor == null || c.getParameterCount() > ctor.getParameterCount()) {
                    ctor = c;
                }
            }
            assertNotNull(ctor, cls.getName() + " has no public constructor");
            Object[] required = new Object[ctor.getParameterCount()];
            for (int i = 0; i < required.length; i++) {
                required[i] = placeholder(ctor.getGenericParameterTypes()[i]);
            }
            Object base = ctor.newInstance(required);
            for (Method m : cls.getMethods()) {
                if (!m.getName().startsWith("with") || m.getParameterCount() > 1) {
                    continue;
                }
                boolean bare = m.getParameterCount() == 0;
                String before = base.toString();
                setters++;
                bareSetters += bare ? 1 : 0;
                Object copy;
                try {
                    copy =
                            bare
                                    ? m.invoke(base)
                                    : m.invoke(base, placeholder(m.getGenericParameterTypes()[0]));
                } catch (InvocationTargetException e) {
                    throw new AssertionError(
                            cls.getSimpleName() + "." + m.getName() + " threw", e.getCause());
                }
                String where = cls.getSimpleName() + "." + m.getName() + (bare ? "()" : "");
                assertNotNull(copy, where + " returned null");
                assertNotSame(base, copy, where + " returned the receiver");
                assertEquals(cls, copy.getClass(), where + " returned another class");
                assertEquals(before, base.toString(), where + " changed the receiver");
                // Field diff, not toString: the rendering drops a refused value and hides a secret.
                if (!fieldsDiffer(base, copy)) {
                    lost.add(where);
                }
            }
        }
        assertTrue(lost.isEmpty(), "setters that lost their value: " + lost);
        assertTrue(
                setters >= SETTER_FLOOR,
                "exercised " + setters + " setters, floor is " + SETTER_FLOOR);
        assertTrue(
                bareSetters >= BARE_SETTER_FLOOR,
                "exercised "
                        + bareSetters
                        + " setters with no argument, floor is "
                        + BARE_SETTER_FLOOR);
    }

    private static boolean fieldsDiffer(Object a, Object b) throws IllegalAccessException {
        for (java.lang.reflect.Field f : a.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) {
                continue;
            }
            f.setAccessible(true);
            if (!java.util.Objects.equals(f.get(a), f.get(b))) {
                return true;
            }
        }
        return false;
    }
}
