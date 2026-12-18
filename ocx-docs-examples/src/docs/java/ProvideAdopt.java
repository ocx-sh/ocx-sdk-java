// doc: provide-adopt-java
// doc-begin
import java.nio.file.Path;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;

public class ProvideAdopt {
    public static void main(String[] args) {
        Path cache = Path.of("build", "ocx-cache").toAbsolutePath();
        Found found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache));
        System.out.println(found.getSource() + " " + found.getVersion());
    }
}
// doc-end
