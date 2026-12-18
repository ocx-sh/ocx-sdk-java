// doc: errors-retry-kotlin
// doc-begin
import java.util.concurrent.atomic.AtomicInteger
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.retry.RetryPolicy
import sh.ocx.sdk.session.Session

fun main() {
    val ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, "1").applyTo(Ocx.discover())
    val runs = AtomicInteger()
    try {
        RetryPolicy.defaults().call {
            runs.incrementAndGet()
            ocx.packageInstall(PackageInstallArgs(listOf("ocx.sh/no/such:1.0.0")))
        }
    } catch (failure: OcxFailedException) {
        println("ran ${runs.get()} time, retryable ${failure.isRetryable}")
    }
}
// doc-end
