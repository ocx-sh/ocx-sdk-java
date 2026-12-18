package fx;

import java.util.List;
import java.util.Map;

/**
 * Summary with {@code List<String> & "quotes"} and a <script>alert(1)</script> script.
 *
 * <p>Para one <a href="javascript:alert(1)" onclick="x()">bad link</a> and
 * <a href="https://example.org/a?b=1&amp;c=2" target="_blank">good link</a>, <img src=x onerror=alert(1)>
 * <b onmouseover="y()">bold</b> &lt;escaped&gt; &copy; {@link #pick(List, Comparable...) the picker}, {@link Hostile.Inner},
 * {@linkplain java.util.Map plain map} {@link NoSuchThing}.
 * <ul><li><p>item<li>second</ul>
 *
 * @param <T> the element type
 */
public class Hostile<T extends Comparable<T>> implements Comparable<Hostile<T>> {
    /** Nested type. */
    public static class Inner {}

    /**
     * Picks one.
     *
     * @param items the items, never {@code null}
     * @param more extra ones
     * @return the pick
     * @throws IllegalStateException when empty
     * @see Hostile#pick(List, Comparable...)
     */
    @SafeVarargs
    public static <E extends Comparable<? super E>> E pick(List<? extends E> items, E... more) { return null; }

    /** Compares. */
    @Override public int compareTo(Hostile<T> o) { return 0; }

    public Map<String, int[]> noDoc(java.nio.file.Path p) { return null; }
}
