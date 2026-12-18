// doc: provide-adopt-kotlin
// doc-begin
import java.nio.file.Path
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions

fun main() {
    val cache = Path.of("build", "ocx-cache").toAbsolutePath()
    val found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache))
    println("${found.source} ${found.version}")
}
// doc-end
