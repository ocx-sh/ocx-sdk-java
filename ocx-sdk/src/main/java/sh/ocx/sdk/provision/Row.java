package sh.ocx.sdk.provision;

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
record Row(String version, String target, String url, String sha256, String tag, String filename) {}
