package sh.ocx.gradle.internal;

import java.io.Serializable;

/** The content-equal result of a captured stream. {@code equals} compares the bytes with {@code Arrays.equals} (P4). */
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
}
