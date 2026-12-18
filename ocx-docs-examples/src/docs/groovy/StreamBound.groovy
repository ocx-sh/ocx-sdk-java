// doc: stream-bound-groovy
// doc-begin
import sh.ocx.sdk.CancelToken
import sh.ocx.sdk.Limits
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxCancelledException
import sh.ocx.sdk.OcxOutputTooLargeException

def ocx = Ocx.discover()
try {
    ocx.withLimits(Limits.defaults().withMaxStdout(4)).version()
} catch (OcxOutputTooLargeException tooLarge) {
    println "stopped: ${tooLarge.stream} passed ${tooLarge.limit} bytes"
}
def token = new CancelToken()
token.cancel()
try {
    ocx.withCancel(token).version()
} catch (OcxCancelledException cancelled) {
    println 'stopped: cancelled before the call'
}
// doc-end
