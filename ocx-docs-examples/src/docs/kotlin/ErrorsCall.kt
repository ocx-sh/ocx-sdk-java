// doc: errors-call-kotlin
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.session.Session
import sh.ocx.sdk.types.ExitCode

fun main() {
    val ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, "1").applyTo(Ocx.discover())
// doc-begin
    try {
        ocx.packageInstall(PackageInstallArgs(listOf("ocx.sh/no/such:1.0.0")))
    } catch (failure: OcxFailedException) {
        val code = failure.exitCode
        if (code == ExitCode.NOT_FOUND) {
            println("missing package, exit code " + code.value)
        } else if (code == ExitCode.POLICY_BLOCKED) {
            println("offline, exit code " + code.value)
        } else {
            println("other failure, exit code " + code.value)
        }
        println("category " + failure.category.value + ", retryable " + failure.isRetryable)
    }
// doc-end
}
