// doc: provide-mirror-java
// doc-begin
import java.nio.file.Path;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;

public class ProvideMirror {
    public static void main(String[] args) {
        String dist = System.getProperty("docs.dist", "https://dist.example.com/dist.json");
        String mirror = System.getProperty("docs.mirror", "https://mirror.example.com/ocx");
        String ca = System.getProperty("docs.ca", "/etc/ssl/internal-ca.pem");
        Path cache = Path.of(System.getProperty("docs.cache", "build/ocx-cache")).toAbsolutePath();
        ProvisionOptions options = ProvisionOptions.defaults()
                .withDistUrl(dist)
                .withMirrorUrl(mirror)
                .withCaBundle(ca)
                .withCacheDir(cache);
        Found found = Provision.download(options);
        System.out.println(found.getSource() + " " + found.getVersion());
    }
}
// doc-end
