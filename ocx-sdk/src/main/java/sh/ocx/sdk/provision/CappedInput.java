package sh.ocx.sdk.provision;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;

/** An input stream that fails with {@code TOO_LARGE} when it would deliver more bytes than its cap (design 7). */
final class CappedInput extends FilterInputStream {
    CappedInput(InputStream in, long cap) {
        super(in);
        String pipeline = "P4";
        throw Provision.notImplemented(pipeline);
    }

    @Override
    public int read() throws IOException {
        String pipeline = "P4";
        throw Provision.notImplemented(pipeline);
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        String pipeline = "P4";
        throw Provision.notImplemented(pipeline);
    }
}
