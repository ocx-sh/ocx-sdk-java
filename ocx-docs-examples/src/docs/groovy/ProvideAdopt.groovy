// doc: provide-adopt-groovy
// doc-begin
import java.nio.file.Path
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions

def cache = Path.of('build', 'ocx-cache').toAbsolutePath()
def found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache))
println "${found.source} ${found.version}"
// doc-end
