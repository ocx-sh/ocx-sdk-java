package sh.ocx.sdk.provision;

import org.jspecify.annotations.Nullable;

/**
 * One release row of the dist manifest that passed the checks of design 6 step 8.
 *
 * @param version the release version
 * @param target the row target
 * @param url the https archive URL, with no userinfo
 * @param sha256 the lower-case archive digest
 * @param tag the release tag, a plain path segment
 * @param filename the archive name, ending in {@code .tar.gz} or {@code .zip}
 */
record Row(String version, String target, String url, String sha256, String tag, String filename) {
    /**
     * Returns the URL to fetch the archive from.
     *
     * @param mirror the mirror base URL, or null for the row's own URL
     * @return the row URL, or the mirror without trailing {@code /}, then {@code /<tag>/<filename>}; a query or fragment
     *     of the mirror stays at the end
     */
    String archiveUrl(@Nullable String mirror) {
        if (mirror == null) {
            return url;
        }
        int tailStart = mirror.length();
        for (int i = 0; i < mirror.length(); i++) {
            if (mirror.charAt(i) == '?' || mirror.charAt(i) == '#') {
                tailStart = i;
                break;
            }
        }
        String base = mirror.substring(0, tailStart);
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/" + tag + "/" + filename + mirror.substring(tailStart);
    }
}
