package sh.ocx.gradle.internal;

import java.io.Serializable;
import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/**
 * The content-equal result of a captured stream. Gradle compares a recomputed value-source result with the stored one
 * by {@code equals}, so the class compares the bytes with {@code Arrays.equals}.
 */
public final class CapturedBytes implements Serializable {
    private static final long serialVersionUID = 1L;

    private final byte[] bytes;

    /**
     * Creates the value. The array is copied.
     *
     * @param bytes the bytes
     */
    public CapturedBytes(byte[] bytes) {
        this.bytes = bytes.clone();
    }

    /**
     * Returns a fresh copy of the bytes.
     *
     * @return the bytes
     */
    public byte[] copy() {
        return bytes.clone();
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof CapturedBytes value && Arrays.equals(value.bytes, bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return "CapturedBytes[" + bytes.length + " bytes]";
    }
}
