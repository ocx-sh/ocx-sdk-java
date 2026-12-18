package sh.ocx.sdk.provision;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** An input stream that fails with {@code TOO_LARGE} when it would deliver more bytes than its cap (design 7). */
final class CappedInput extends FilterInputStream {
    private final long cap;
    private final String what;
    private long delivered;

    CappedInput(InputStream in, long cap, String what) {
        super(in);
        this.cap = cap;
        this.what = what;
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        if (value >= 0) {
            count(1);
        }
        return value;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        int n = super.read(buffer, offset, length);
        if (n > 0) {
            count(n);
        }
        return n;
    }

    private void count(long n) {
        delivered += n;
        if (delivered > cap) {
            throw OcxProvisionException.tooLarge(what, cap, null);
        }
    }
}
