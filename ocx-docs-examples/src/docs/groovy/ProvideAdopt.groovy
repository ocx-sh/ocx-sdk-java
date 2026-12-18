// doc: provide-adopt-groovy
// doc-begin
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions

def found = Provision.ensure(ProvisionOptions.defaults())
println "${found.source} ${found.version}"
// doc-end
