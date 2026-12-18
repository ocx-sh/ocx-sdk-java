package apidoc;

import static apidoc.JsonWriter.obj;

import apidoc.JsonWriter.Token;
import com.sun.source.util.DocTrees;
import com.sun.source.util.TreePath;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.ModuleElement;
import javax.lang.model.element.PackageElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.element.TypeParameterElement;
import javax.lang.model.element.VariableElement;
import javax.lang.model.type.ArrayType;
import javax.lang.model.type.DeclaredType;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.type.TypeVariable;
import javax.lang.model.type.WildcardType;
import javax.lang.model.util.ElementFilter;
import javax.lang.model.util.Elements;
import javax.lang.model.util.SimpleTypeVisitor14;
import javax.lang.model.util.Types;
import jdk.javadoc.doclet.DocletEnvironment;

/** Walks the documented model once and builds the files of one module: the contract of design section 3 as maps and lists. */
final class Walk {
    private static final String JDK_DOCS = "https://docs.oracle.com/en/java/javase/17/docs/api/";

    private final Options options;
    private final DocletEnvironment env;
    final DocTrees trees;
    final Elements elements;
    final Types types;
    private final Fragments fragments;
    /** Canonical names of the types of this run that get a page. */
    private final Set<String> documented = new HashSet<>();
    private final Map<String, TreeSet<String>> subtypes = new HashMap<>();

    Walk(Options options, DocletEnvironment env) {
        this.options = options;
        this.env = env;
        this.trees = env.getDocTrees();
        this.elements = env.getElementUtils();
        this.types = env.getTypeUtils();
        this.fragments = new Fragments(this);
    }

    /** File name to file text: {@code index.json} and one {@code <id>.json} per type. */
    Map<String, String> files() {
        var packages = new TreeMap<String, PackageElement>();
        for (var p : ElementFilter.packagesIn(env.getIncludedElements())) {
            if (inScope(p)) packages.put(p.getQualifiedName().toString(), p);
        }
        var byPackage = new TreeMap<String, List<TypeElement>>();
        for (var p : packages.values()) {
            var all = new ArrayList<TypeElement>();
            for (var t : ElementFilter.typesIn(p.getEnclosedElements())) {
                if (env.isIncluded(t)) collect(t, all);
            }
            if (!all.isEmpty()) byPackage.put(p.getQualifiedName().toString(), all);
        }
        for (var all : byPackage.values()) {
            for (var t : all) {
                for (var s : types.directSupertypes(t.asType())) {
                    if (types.asElement(s) instanceof TypeElement st && documented.contains(canonical(st))) {
                        subtypes.computeIfAbsent(canonical(st), k -> new TreeSet<>()).add(canonical(t));
                    }
                }
            }
        }
        var files = new TreeMap<String, String>();
        var index = new ArrayList<Object>();
        for (var entry : byPackage.entrySet()) {
            var ids = new TreeSet<String>();
            for (var t : entry.getValue()) {
                ids.add(canonical(t));
                files.put(canonical(t) + ".json", JsonWriter.write(type(t, entry.getKey())));
            }
            index.add(obj("name", entry.getKey(), "doc", fragments.doc(packages.get(entry.getKey())), "types", List.copyOf(ids)));
        }
        files.put("index.json", JsonWriter.write(obj("schema", 1, "module", options.module, "packages", index)));
        return files;
    }

    // ---- scope ----

    /** A documented module counts its unqualified exports only; with no module every included package counts. */
    private boolean inScope(PackageElement p) {
        var name = p.getQualifiedName().toString();
        if (options.excluded.stream().anyMatch(x -> name.equals(x) || name.startsWith(x + "."))) return false;
        var modules = ElementFilter.modulesIn(env.getIncludedElements()).stream().filter(m -> !m.isUnnamed()).toList();
        if (modules.isEmpty()) return true;
        return modules.stream().anyMatch(m -> exports(m, name));
    }

    private static boolean exports(ModuleElement m, String pkg) {
        return ElementFilter.exportsIn(m.getDirectives()).stream()
                .anyMatch(d -> d.getTargetModules() == null && d.getPackage().getQualifiedName().contentEquals(pkg));
    }

    /** Adds a type and its included nested types, and refuses an annotation type, which the data has no shape for. */
    private void collect(TypeElement t, List<TypeElement> into) {
        if (t.getKind() == ElementKind.ANNOTATION_TYPE) throw refuse(t, "an annotation type has no page shape: " + canonical(t));
        documented.add(canonical(t));
        into.add(t);
        for (var n : ElementFilter.typesIn(t.getEnclosedElements())) {
            if (env.isIncluded(n)) collect(n, into);
        }
    }

    /** The error of a refused construct: one line that starts with the source file and the line of the element. */
    IllegalStateException refuse(Element e, String what) {
        var path = trees.getPath(e);
        if (path == null) return new IllegalStateException(what);
        return new IllegalStateException(where(path) + ": " + what);
    }

    String where(TreePath path) {
        var unit = path.getCompilationUnit();
        long pos = trees.getSourcePositions().getStartPosition(unit, path.getLeaf());
        return unit.getSourceFile().getName() + ":" + unit.getLineMap().getLineNumber(pos);
    }

    // ---- types and members ----

    private Map<String, Object> type(TypeElement t, String pkg) {
        var groups = new LinkedHashMap<String, List<Object>>();
        for (var k : List.of("constants", "fields", "constructors", "methods")) groups.put(k, new ArrayList<>());
        var ids = new HashSet<String>();
        for (var m : t.getEnclosedElements()) {
            if (!env.isIncluded(m)) continue;
            var group = switch (m.getKind()) {
                case ENUM_CONSTANT -> "constants";
                case FIELD -> "fields";
                case CONSTRUCTOR -> "constructors";
                case METHOD -> "methods";
                default -> null;
            };
            if (group == null) continue;
            var member = m instanceof ExecutableElement x ? executable(x) : variable((VariableElement) m);
            if (!ids.add((String) member.get("id"))) throw refuse(m, "member id \"" + member.get("id") + "\" is used twice in " + canonical(t));
            groups.get(group).add(member);
        }
        var components = new ArrayList<Object>();
        for (var rc : t.getRecordComponents()) components.add(obj("name", rc.getSimpleName().toString(), "type", tokens(rc.asType(), true)));
        var typeParams = new ArrayList<Object>();
        for (var tp : t.getTypeParameters()) typeParams.add(typeParam(tp));
        var supers = new ArrayList<Object>();
        var interfaces = new ArrayList<Object>();
        if (t.getKind() == ElementKind.CLASS && t.getSuperclass().getKind() != TypeKind.NONE
                && !t.getSuperclass().toString().equals("java.lang.Object")) {
            supers.add(tokens(t.getSuperclass(), false));
        }
        for (var i : t.getInterfaces()) (t.getKind() == ElementKind.INTERFACE ? supers : interfaces).add(tokens(i, false));
        var nested = new ArrayList<Object>();
        for (var n : ElementFilter.typesIn(t.getEnclosedElements())) {
            if (env.isIncluded(n)) nested.add(canonical(n));
        }
        return obj("schema", 1, "module", options.module, "package", pkg, "id", canonical(t), "name", name(t),
                "kind", t.getKind().name(), "modifiers", modifiers(t), "typeParams", typeParams, "extends", supers,
                "implements", interfaces,
                "enclosing", t.getEnclosingElement() instanceof TypeElement o ? canonical(o) : null,
                "recordComponents", components, "doc", fragments.doc(t),
                "subtypes", List.copyOf(subtypes.getOrDefault(canonical(t), new TreeSet<>())),
                "inherited", inherited(t), "nested", nested,
                "constants", groups.get("constants"), "fields", groups.get("fields"),
                "constructors", groups.get("constructors"), "methods", groups.get("methods"));
    }

    /** The public methods a type inherits and does not override, grouped by declaring type; {@code Object} is left out. */
    private List<Object> inherited(TypeElement t) {
        var byOwner = new TreeMap<String, TreeSet<String>>();
        for (var m : elements.getAllMembers(t)) {
            if (m.getKind() == ElementKind.METHOD && m.getEnclosingElement() instanceof TypeElement owner && !owner.equals(t)
                    && !owner.getQualifiedName().contentEquals("java.lang.Object") && m.getModifiers().contains(Modifier.PUBLIC)) {
                byOwner.computeIfAbsent(owner.getQualifiedName().toString(), k -> new TreeSet<>()).add(m.getSimpleName().toString());
            }
        }
        var out = new ArrayList<Object>();
        byOwner.forEach((owner, names) -> out.add(obj("from", tokens(elements.getTypeElement(owner).asType(), false), "names", List.copyOf(names))));
        return out;
    }

    private Map<String, Object> variable(VariableElement v) {
        var name = v.getSimpleName().toString();
        return obj("name", name, "id", name, "modifiers", modifiers(v), "type", tokens(v.asType(), true), "doc", fragments.doc(v));
    }

    private Map<String, Object> executable(ExecutableElement m) {
        var typeParams = new ArrayList<Object>();
        for (var tp : m.getTypeParameters()) typeParams.add(typeParam(tp));
        var params = new ArrayList<Object>();
        var parameters = m.getParameters();
        for (int i = 0; i < parameters.size(); i++) {
            var p = parameters.get(i);
            boolean varargs = m.isVarArgs() && i == parameters.size() - 1;
            params.add(obj("name", p.getSimpleName().toString(), "type", tokens(p.asType(), true), "varargs", varargs ? true : null));
        }
        var thrown = new ArrayList<Object>();
        for (var t : m.getThrownTypes()) thrown.add(tokens(t, false));
        boolean constructor = m.getKind() == ElementKind.CONSTRUCTOR;
        return obj("name", m.getSimpleName().toString(), "id", memberId(m), "modifiers", modifiers(m), "typeParams", typeParams,
                "returns", constructor ? null : tokens(m.getReturnType(), true), "params", params, "throws", thrown,
                "doc", fragments.docInherited(m));
    }

    private Map<String, Object> typeParam(TypeParameterElement tp) {
        var bounds = new ArrayList<Object>();
        for (var b : tp.getBounds()) {
            if (!b.toString().equals("java.lang.Object")) bounds.add(tokens(b, false));
        }
        return obj("name", tp.getSimpleName().toString(), "bounds", bounds);
    }

    /** Java modifiers in the order of {@link Modifier}; javac gives no source order. */
    private static List<String> modifiers(Element e) {
        var out = new ArrayList<String>();
        for (var m : new TreeSet<>(e.getModifiers())) {
            if (m != Modifier.PRIVATE) out.add(m.toString());
        }
        return out;
    }

    // ---- names, anchors and links ----

    String canonical(TypeElement t) {
        return t.getQualifiedName().toString();
    }

    /** The simple name with its enclosing types, {@code OcxProvisionException.Kind}. */
    String name(TypeElement t) {
        var s = new StringBuilder(t.getSimpleName());
        for (var o = t.getEnclosingElement(); o instanceof TypeElement ot; o = o.getEnclosingElement()) s.insert(0, ot.getSimpleName() + ".");
        return s.toString();
    }

    /** The anchor of a method or constructor: its name, then {@code -T} for each erased parameter type; {@code new} for a constructor. */
    String memberId(ExecutableElement m) {
        var id = new StringBuilder(m.getKind() == ElementKind.CONSTRUCTOR ? "new" : m.getSimpleName().toString());
        for (var p : m.getParameters()) id.append('-').append(erasedName(p.asType()));
        return id.toString();
    }

    private String erasedName(TypeMirror t) {
        var e = types.erasure(t);
        return switch (e.getKind()) {
            case ARRAY -> erasedName(((ArrayType) e).getComponentType()) + "Array";
            case DECLARED -> ((DeclaredType) e).asElement().getSimpleName().toString();
            default -> e.toString();
        };
    }

    /**
     * Whether a type has a page. A type of this run has one when it is documented. A type from the class path has one when
     * its package is under a {@code --ref-prefix}: the other module documents it, and the site fails the build when it does not.
     */
    boolean hasPage(TypeElement t) {
        if (documented.contains(canonical(t))) return true;
        if (trees.getPath(t) != null) return false;
        var pkg = elements.getPackageOf(t).getQualifiedName().toString();
        return options.refPrefixes.stream().anyMatch(pkg::startsWith);
    }

    /** The page id of an element: its type id, or {@code typeId#memberId}; null when the element has no page. */
    String pageId(Element el) {
        if (el instanceof TypeElement t) return hasPage(t) ? canonical(t) : null;
        if (!(el.getEnclosingElement() instanceof TypeElement owner) || !hasPage(owner)) return null;
        if (trees.getPath(owner) != null && !env.isIncluded(el)) return null;
        return canonical(owner) + "#" + (el instanceof ExecutableElement x ? memberId(x) : el.getSimpleName());
    }

    /** The stock Javadoc URL of a type of the JDK (Java 17, the bytecode floor) or of a {@code --link} prefix; null when neither. */
    String externalUrl(TypeElement t) {
        var rel = elements.getPackageOf(t).getQualifiedName().toString().replace('.', '/') + "/" + name(t) + ".html";
        var module = elements.getModuleOf(t);
        if (module != null && (module.getQualifiedName().toString().startsWith("java.") || module.getQualifiedName().toString().startsWith("jdk."))) {
            return JDK_DOCS + module.getQualifiedName() + "/" + rel;
        }
        var pkg = elements.getPackageOf(t).getQualifiedName().toString();
        for (var link : options.links.entrySet()) {
            if (pkg.equals(link.getKey()) || pkg.startsWith(link.getKey() + ".")) return link.getValue() + rel;
        }
        return null;
    }

    /** A type as it reads in a signature: a flat list of text and {@link Token}s, so the site never parses one. */
    List<Object> tokens(TypeMirror type, boolean annotate) {
        var out = new ArrayList<Object>();
        new SimpleTypeVisitor14<Void, Void>() {
            void annotations(TypeMirror m) {
                if (!annotate) return;
                for (var a : m.getAnnotationMirrors()) out.add("@" + a.getAnnotationType().asElement().getSimpleName() + " ");
            }

            @Override
            public Void visitDeclared(DeclaredType d, Void p) {
                annotations(d);
                var el = (TypeElement) d.asElement();
                out.add(link(el, el.getSimpleName().toString()));
                if (!d.getTypeArguments().isEmpty()) {
                    out.add("<");
                    var first = true;
                    for (var a : d.getTypeArguments()) {
                        if (!first) out.add(", ");
                        first = false;
                        a.accept(this, null);
                    }
                    out.add(">");
                }
                return null;
            }

            @Override
            public Void visitArray(ArrayType a, Void p) {
                a.getComponentType().accept(this, null);
                out.add("[]");
                return null;
            }

            @Override
            public Void visitWildcard(WildcardType w, Void p) {
                annotations(w);
                out.add("?");
                if (w.getExtendsBound() != null) {
                    out.add(" extends ");
                    w.getExtendsBound().accept(this, null);
                }
                if (w.getSuperBound() != null) {
                    out.add(" super ");
                    w.getSuperBound().accept(this, null);
                }
                return null;
            }

            @Override
            public Void visitTypeVariable(TypeVariable v, Void p) {
                annotations(v);
                out.add(v.asElement().getSimpleName().toString());
                return null;
            }

            @Override
            protected Void defaultAction(TypeMirror m, Void p) {
                annotations(m);
                out.add(m.getKind().isPrimitive() ? m.getKind().name().toLowerCase(Locale.ROOT) : m.getKind() == TypeKind.VOID ? "void" : m.toString());
                return null;
            }
        }.visit(type);
        return out;
    }

    /** A type element as a token: a page link, a link outside the site, or plain text. */
    Object link(TypeElement el, String text) {
        if (hasPage(el)) return new Token(text, "r", canonical(el));
        var url = externalUrl(el);
        return url == null ? text : new Token(text, "u", url);
    }
}
