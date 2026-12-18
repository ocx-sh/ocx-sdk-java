package apidoc;

import static apidoc.JsonWriter.obj;

import com.sun.source.doctree.AttributeTree;
import com.sun.source.doctree.DeprecatedTree;
import com.sun.source.doctree.DocCommentTree;
import com.sun.source.doctree.DocTree;
import com.sun.source.doctree.EndElementTree;
import com.sun.source.doctree.EntityTree;
import com.sun.source.doctree.LinkTree;
import com.sun.source.doctree.LiteralTree;
import com.sun.source.doctree.ParamTree;
import com.sun.source.doctree.ReferenceTree;
import com.sun.source.doctree.ReturnTree;
import com.sun.source.doctree.SeeTree;
import com.sun.source.doctree.SinceTree;
import com.sun.source.doctree.StartElementTree;
import com.sun.source.doctree.TextTree;
import com.sun.source.doctree.ThrowsTree;
import com.sun.source.doctree.UnknownBlockTagTree;
import com.sun.source.util.DocTreePath;
import com.sun.source.util.TreePath;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import javax.lang.model.element.Element;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeMirror;
import javax.lang.model.util.ElementFilter;

/**
 * Turns doc comments into the fragments of design section 8. A comment is walked as a {@code DocTree}, never as text:
 * text is escaped, only the allow-listed elements and attributes survive, and a link the doclet resolved is written as
 * {@code data-ref}. The site checks every fragment again with the same allow-list.
 */
final class Fragments {
    private static final Set<String> ALLOWED = Set.of("p", "br", "ul", "ol", "li", "dl", "dt", "dd", "code", "pre", "em", "strong", "b", "i",
            "sup", "sub", "table", "thead", "tbody", "tr", "th", "td", "caption", "blockquote", "hr", "a", "kbd", "var", "samp");
    /** Dropped with their content, so a script's text never reaches a page as visible prose. */
    private static final Set<String> DROP_CONTENT = Set.of("script", "style", "iframe", "object", "template");
    private static final Pattern SAFE_HREF = Pattern.compile("(?i)^(https?://|mailto:|#)[^\\s\"'<>]*$");
    private static final Pattern BLOCK_TAG = Pattern.compile("</?(p|ul|ol|dl|li|dd|dt|td|th|tr|table|pre|blockquote|hr)\\b[^>]*>");

    private final Walk walk;

    Fragments(Walk walk) {
        this.walk = walk;
    }

    /** The comment of a method, or when it has none the comment of the method it overrides or implements. */
    Map<String, Object> docInherited(ExecutableElement m) {
        var own = doc(m);
        if (own != null) return own;
        var owner = (TypeElement) m.getEnclosingElement();
        var queue = new ArrayDeque<TypeMirror>(walk.types.directSupertypes(owner.asType()));
        while (!queue.isEmpty()) {
            var s = queue.poll();
            if (!(walk.types.asElement(s) instanceof TypeElement st)) continue;
            for (var o : ElementFilter.methodsIn(st.getEnclosedElements())) {
                if (walk.elements.overrides(m, o, owner) && walk.trees.getDocCommentTree(o) != null) return doc(o);
            }
            queue.addAll(walk.types.directSupertypes(s));
        }
        return null;
    }

    Map<String, Object> doc(Element e) {
        var comment = walk.trees.getDocCommentTree(e);
        if (comment == null) return null;
        var html = new Html(walk.trees.getPath(e), comment);
        var params = new LinkedHashMap<String, Object>();
        var thrown = new ArrayList<Object>();
        var see = new ArrayList<Object>();
        var tags = new ArrayList<Object>();
        String returns = null;
        String since = null;
        String deprecated = null;
        for (var tag : comment.getBlockTags()) {
            switch (tag) {
                case ParamTree p -> params.put(p.isTypeParameter() ? "<" + p.getName().getName() + ">" : p.getName().getName().toString(),
                        html.render(p.getDescription()));
                case ReturnTree r -> returns = html.render(r.getDescription());
                case ThrowsTree t -> thrown.add(obj("type", html.exception(t.getExceptionName()), "doc", html.render(t.getDescription())));
                case SinceTree s -> since = html.render(s.getBody());
                case DeprecatedTree d -> deprecated = html.render(d.getBody());
                case SeeTree s -> see.add(html.see(s.getReference()));
                case UnknownBlockTagTree u -> tags.add(obj("name", u.getTagName(), "text", html.render(u.getContent())));
                default -> {}
            }
        }
        return obj("summary", html.render(comment.getFirstSentence()), "body", html.render(comment.getBody()), "params", params,
                "returns", returns, "throws", thrown, "see", see, "since", since, "deprecated", deprecated, "tags", tags);
    }

    /** The walk of one comment, which knows the element it sits on for name resolution and for the failure message. */
    private final class Html {
        private final TreePath path;
        private final DocCommentTree comment;

        Html(TreePath path, DocCommentTree comment) {
            this.path = path;
            this.comment = comment;
        }

        String render(List<? extends DocTree> trees) {
            var b = new StringBuilder();
            var dropping = new ArrayDeque<String>();
            for (var n : trees) node(n, b, dropping);
            return closeParagraphs(b.toString().strip());
        }

        /** A {@code <p>} in a comment has no end tag: close it before the next block element and at the end. */
        private String closeParagraphs(String html) {
            var out = new StringBuilder();
            var open = false;
            var m = BLOCK_TAG.matcher(html);
            int last = 0;
            while (m.find()) {
                out.append(html, last, m.start());
                last = m.end();
                var tag = m.group(0);
                if (tag.equals("</p>")) {
                    if (open) out.append(tag);
                    open = false;
                    continue;
                }
                if (open) {
                    out.append("</p>");
                    open = false;
                }
                out.append(tag);
                if (tag.equals("<p>")) open = true;
            }
            out.append(html.substring(last));
            return open ? out.append("</p>").toString() : out.toString();
        }

        private void node(DocTree n, StringBuilder b, Deque<String> dropping) {
            switch (n.getKind()) {
                case START_ELEMENT -> start((StartElementTree) n, b, dropping);
                case END_ELEMENT -> {
                    var tag = ((EndElementTree) n).getName().toString().toLowerCase(Locale.ROOT);
                    if (!dropping.isEmpty()) {
                        if (dropping.peek().equals(tag)) dropping.pop();
                    } else if (ALLOWED.contains(tag) && !tag.equals("br") && !tag.equals("hr")) {
                        b.append("</").append(tag).append('>');
                    }
                }
                default -> {
                    if (dropping.isEmpty()) inline(n, b);
                }
            }
        }

        private void start(StartElementTree s, StringBuilder b, Deque<String> dropping) {
            var tag = s.getName().toString().toLowerCase(Locale.ROOT);
            if (!dropping.isEmpty()) return;
            if (DROP_CONTENT.contains(tag)) {
                if (!s.isSelfClosing()) dropping.push(tag);
                return;
            }
            if (!ALLOWED.contains(tag)) return;
            b.append('<').append(tag);
            for (var a : s.getAttributes()) {
                if (!(a instanceof AttributeTree at)) continue;
                var name = at.getName().toString().toLowerCase(Locale.ROOT);
                var value = at.getValue() == null ? "" : at.getValue().stream().map(Fragments::attributePart).reduce("", String::concat).trim();
                if (tag.equals("a") && name.equals("href") && SAFE_HREF.matcher(value).matches()) {
                    b.append(" href=\"").append(escape(value)).append('"');
                } else if ((tag.equals("td") || tag.equals("th")) && (name.equals("colspan") || name.equals("rowspan")) && value.matches("\\d{1,2}")) {
                    b.append(' ').append(name).append("=\"").append(value).append('"');
                }
            }
            b.append('>');
        }

        private void inline(DocTree n, StringBuilder b) {
            switch (n.getKind()) {
                case TEXT -> b.append(escape(((TextTree) n).getBody()));
                case ENTITY -> {
                    var name = ((EntityTree) n).getName().toString();
                    b.append(name.matches("#?[A-Za-z0-9]+") ? "&" + name + ";" : "&amp;");
                }
                case CODE -> b.append("<code>").append(escape(((LiteralTree) n).getBody().getBody())).append("</code>");
                case LITERAL -> b.append(escape(((LiteralTree) n).getBody().getBody()));
                case LINK, LINK_PLAIN -> link((LinkTree) n, b);
                case INHERIT_DOC, SNIPPET, VALUE -> throw refuse("{@" + tagName(n) + "} is not supported: write the comment out");
                default -> b.append(escape(n.toString().replaceAll("^\\{@\\w+\\s*|}$", "")));
            }
        }

        private static String tagName(DocTree n) {
            return switch (n.getKind()) {
                case INHERIT_DOC -> "inheritDoc";
                case SNIPPET -> "snippet";
                default -> "value";
            };
        }

        private IllegalStateException refuse(String what) {
            return new IllegalStateException(walk.where(path) + ": " + what);
        }

        private void link(LinkTree l, StringBuilder b) {
            var element = element(l.getReference());
            var label = l.getLabel().isEmpty() ? escape(referenceText(l.getReference())) : render(l.getLabel());
            boolean code = l.getKind() == DocTree.Kind.LINK;
            if (code) b.append("<code>");
            var id = element == null ? null : walk.pageId(element);
            var owner = element instanceof TypeElement t ? t : element == null ? null : element.getEnclosingElement() instanceof TypeElement o ? o : null;
            var url = id == null && owner != null ? walk.externalUrl(owner) : null;
            if (id != null) b.append("<a data-ref=\"").append(escape(id)).append("\">").append(label).append("</a>");
            else if (url != null) b.append("<a href=\"").append(escape(url)).append("\">").append(label).append("</a>");
            else b.append(label);
            if (code) b.append("</code>");
        }

        private Element element(ReferenceTree r) {
            try {
                return walk.trees.getElement(DocTreePath.getPath(path, comment, r));
            } catch (RuntimeException unresolved) {
                return null;
            }
        }

        /** The type of a {@code @throws}: tokens of the resolved exception, or its name as written. */
        List<Object> exception(ReferenceTree r) {
            return element(r) instanceof TypeElement t ? walk.tokens(t.asType(), false) : List.of(referenceText(r));
        }

        String see(List<? extends DocTree> reference) {
            var b = new StringBuilder();
            for (var n : reference) {
                if (n instanceof ReferenceTree r) {
                    var element = element(r);
                    var id = element == null ? null : walk.pageId(element);
                    if (id != null) b.append("<code><a data-ref=\"").append(escape(id)).append("\">").append(escape(referenceText(r))).append("</a></code>");
                    else b.append("<code>").append(escape(referenceText(r))).append("</code>");
                } else {
                    b.append(render(List.of(n)));
                }
            }
            return b.toString();
        }

        /**
         * The label of a link with no label of its own, as the standard doclet writes it: a type by its name, a member
         * of this comment's own type by {@code member(Params)}, a member of another type by {@code Type.member(Params)}.
         */
        private String referenceText(ReferenceTree r) {
            var target = element(r);
            if (target instanceof TypeElement t) return walk.name(t);
            var signature = r.getSignature();
            int hash = signature.indexOf('#');
            if (hash < 0) return signature;
            var member = signature.substring(hash + 1);
            if (signature.startsWith("#") || target != null && target.getEnclosingElement().equals(ownType())) return member;
            var type = target != null && target.getEnclosingElement() instanceof TypeElement o ? walk.name(o) : signature.substring(0, hash);
            return type + "." + member;
        }

        /** The type the comment sits on, or the type that holds the member it sits on. */
        private Element ownType() {
            var e = walk.trees.getElement(path);
            return e instanceof TypeElement ? e : e.getEnclosingElement();
        }
    }

    /** One piece of an attribute value, with the entities javadoc keeps as trees turned back into characters. */
    private static String attributePart(DocTree t) {
        if (t instanceof TextTree x) return x.getBody();
        if (t instanceof EntityTree e) {
            return switch (e.getName().toString()) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                default -> "";
            };
        }
        return "";
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
