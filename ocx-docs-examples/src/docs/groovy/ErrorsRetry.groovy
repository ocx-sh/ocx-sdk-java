// doc: errors-retry-groovy
import java.util.concurrent.atomic.AtomicInteger
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.retry.RetryPolicy
import sh.ocx.sdk.session.Session

def ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, '1').applyTo(Ocx.discover())
// doc-begin
def runs = new AtomicInteger()
try {
    RetryPolicy.defaults().call {
        runs.incrementAndGet()
        ocx.packageInstall(new PackageInstallArgs(['ocx.sh/no/such:1.0.0']))
    }
} catch (OcxFailedException failure) {
    println "ran ${runs.get()} time, retryable ${failure.retryable}"
}
// doc-end
