// doc: provide-adopt-kotlin
// doc-begin
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions

fun main() {
    val found = Provision.ensure(ProvisionOptions.defaults())
    println("${found.source} ${found.version}")
}
// doc-end
