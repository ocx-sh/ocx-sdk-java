package sh.ocx.gradle.capture;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** Reads the files of a configuration cache directory as bytes. */
final class CacheFiles {
    private CacheFiles() {}

    /** Returns every regular file below a directory. */
    static List<Path> files(Path dir) throws IOException {
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir)) {
            for (Path file : (Iterable<Path>) walk.filter(Files::isRegularFile)::iterator) {
                files.add(file);
            }
        }
        return files;
    }

    /** Returns the files below a directory whose bytes hold the UTF-8 bytes of a text. */
    static List<Path> filesHolding(Path dir, String text) throws IOException {
        byte[] needle = text.getBytes(StandardCharsets.UTF_8);
        List<Path> found = new ArrayList<>();
        for (Path file : files(dir)) {
            if (indexOf(Files.readAllBytes(file), needle) >= 0) {
                found.add(file);
            }
        }
        return found;
    }

    /**
     * Returns the first index at which the needle starts, or -1. Gradle writes a string of ASCII characters with the
     * high bit of its last byte set, so the last byte matches with that bit ignored. The needle must be ASCII.
     */
    static int indexOf(byte[] haystack, byte[] needle) {
        if (needle.length == 0) {
            throw new IllegalArgumentException("an empty needle matches everywhere");
        }
        for (byte b : needle) {
            if (b < 0) {
                throw new IllegalArgumentException("the needle is not ASCII");
            }
        }
        int last = needle.length - 1;
        for (int start = 0; start + needle.length <= haystack.length; start++) {
            int at = 0;
            while (at < last && haystack[start + at] == needle[at]) {
                at++;
            }
            if (at == last && (haystack[start + last] & 0x7f) == needle[last]) {
                return start;
            }
        }
        return -1;
    }
}
