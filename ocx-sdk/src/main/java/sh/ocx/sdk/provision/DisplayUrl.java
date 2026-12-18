package sh.ocx.sdk.provision;

import java.util.regex.Pattern;

/**
 * The display form of a URL: userinfo, query and fragment removed, so a signed mirror URL never leaks its signature in a
 * message, a {@code toString} or {@code source.json}. The function never echoes an input it cannot read as a URL.
 */
final class DisplayUrl {
    private static final Pattern SCHEME = Pattern.compile("[A-Za-z][A-Za-z0-9+.-]*");
    private static final String UNREADABLE = "<unreadable URL>";

    private DisplayUrl() {}

    /**
     * Returns the URL without userinfo, query and fragment. The function fails closed: an '@' after the end of the
     * authority, which is the first '/', backslash, '?' or '#', shows the whole URL as unreadable, so a URL with an '@' in
     * its path is shown as unreadable too.
     *
     * @param url the URL as given
     * @return the display form, or a fixed text when the input is no URL
     */
    static String of(String url) {
        int marker = url.indexOf("://");
        if (marker <= 0 || !SCHEME.matcher(url.substring(0, marker)).matches()) {
            return UNREADABLE;
        }
        String rest = url.substring(marker + 3);
        int authorityEnd = indexOfAny(rest, "/\\?#");
        String authority = authorityEnd < 0 ? rest : rest.substring(0, authorityEnd);
        String tail = authorityEnd < 0 ? "" : rest.substring(authorityEnd);
        if (tail.indexOf('@') >= 0) {
            // A user name or password with a '/', backslash, '?' or '#' ends the authority early,
            // so the
            // userinfo reaches into the tail. No '@' there can be told from such a userinfo.
            return UNREADABLE;
        }
        int at = authority.lastIndexOf('@');
        if (at >= 0) {
            authority = authority.substring(at + 1);
        }
        int cut = indexOfAny(tail, "?#");
        if (cut >= 0) {
            tail = tail.substring(0, cut);
        }
        return url.substring(0, marker + 3) + authority + tail;
    }

    private static int indexOfAny(String text, String characters) {
        for (int i = 0; i < text.length(); i++) {
            if (characters.indexOf(text.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }
}
