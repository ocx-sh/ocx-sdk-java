// doc: provide-adopt-java
// doc-begin
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;

public class ProvideAdopt {
    public static void main(String[] args) {
        Found found = Provision.ensure(ProvisionOptions.defaults());
        System.out.println(found.getSource() + " " + found.getVersion());
    }
}
// doc-end
