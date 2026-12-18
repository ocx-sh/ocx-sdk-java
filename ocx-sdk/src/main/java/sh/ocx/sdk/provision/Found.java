package sh.ocx.sdk.provision;

import java.nio.file.Path;
import org.jspecify.annotations.Nullable;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.PublicEnv;

/** An {@code ocx} binary that passed the acceptance checks. Immutable; not serializable, because it holds a client. */
public final class Found {
    private final Path path;
    private final String version;
    private final Source source;
    private final Ocx ocx;
    private final @Nullable String caBundle;

    Found(Path path, String version, Source source, Ocx ocx, @Nullable String caBundle) {
        this.path = path;
        this.version = version;
        this.source = source;
        this.ocx = ocx;
        this.caBundle = caBundle;
    }

    /**
     * Returns the absolute path of the binary.
     *
     * @return the path
     */
    public Path getPath() {
        return path;
    }

    /**
     * Returns the version the binary reported in its handshake.
     *
     * @return the version
     */
    public String getVersion() {
        return version;
    }

    /**
     * Returns where the binary came from.
     *
     * @return the source
     */
    public Source getSource() {
        return source;
    }

    /**
     * Returns a client for the binary that reuses the handshake the acceptance check ran. When a download trusted a CA
     * bundle, the client carries it as {@code OCX_EXTRA_CA_CERTS}, unless the environment snapshot already named that
     * variable.
     *
     * @return the client
     */
    public Ocx toOcx() {
        return caBundle == null
                ? ocx
                : ocx.withEnv(PublicEnv.OCX_EXTRA_CA_CERTS.getName(), caBundle);
    }

    /**
     * Renders the path, the version and the source. The CA bundle never appears.
     *
     * @return the rendering
     */
    @Override
    public String toString() {
        return "Found{path=" + path + ", version=" + version + ", source=" + source + "}";
    }
}
