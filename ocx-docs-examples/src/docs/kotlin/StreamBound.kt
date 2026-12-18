// doc: stream-bound-kotlin
// doc-begin
import sh.ocx.sdk.CancelToken
import sh.ocx.sdk.Limits
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxCancelledException
import sh.ocx.sdk.OcxOutputTooLargeException

fun main() {
    val ocx = Ocx.discover()
    try {
        ocx.withLimits(Limits.defaults().withMaxStdout(4)).version()
    } catch (tooLarge: OcxOutputTooLargeException) {
        println("stopped: ${tooLarge.stream} passed ${tooLarge.limit} bytes")
    }
    val token = CancelToken()
    token.cancel()
    try {
        ocx.withCancel(token).version()
    } catch (cancelled: OcxCancelledException) {
        println("stopped: cancelled before the call")
    }
}
// doc-end
