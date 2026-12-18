<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Bound the output of a call and cancel it {#stream}

This page shows how to limit the output of a call and how to stop a call
with a token.

`Limits` caps the output a call collects and the time it may run. A
`CancelToken` ends every call it is attached to. Both live on the `Ocx`
client. `withLimits` and `withCancel` each return a copy.

## Stop a call with a limit and a token {#bound}

The example runs `version` twice. The first call has a stdout limit of 4 bytes.
The output of `ocx version` is longer, so the handshake of the new client
throws `OcxOutputTooLargeException`. The second call has a token that is already
cancelled. It throws `OcxCancelledException`.

### Bound in Java

```java-run
// doc: stream-bound-java
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.Limits;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.OcxOutputTooLargeException;

public class StreamBound {
    public static void main(String[] args) {
        Ocx ocx = Ocx.discover();
        try {
            ocx.withLimits(Limits.defaults().withMaxStdout(4)).version();
        } catch (OcxOutputTooLargeException tooLarge) {
            String stream = tooLarge.getStream();
            long limit = tooLarge.getLimit();
            System.out.println("stopped: " + stream + " passed " + limit + " bytes");
        }
        CancelToken token = new CancelToken();
        token.cancel();
        try {
            ocx.withCancel(token).version();
        } catch (OcxCancelledException cancelled) {
            System.out.println("stopped: cancelled before the call");
        }
    }
}
```

### Bound in Kotlin

```kotlin-run
// doc: stream-bound-kotlin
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
```

### Bound in Groovy

```groovy-run
// doc: stream-bound-groovy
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
```

The output is two lines:

```text
stopped: stdout passed 4 bytes
stopped: cancelled before the call
```

## What each stop means {#rules}

- `OcxOutputTooLargeException` names the stream (`getStream()`) and the limit
  (`getLimit()`). The SDK kills the `ocx` process once the output passes the limit.
- The limits also bind the handshake, the `ocx version` call of about 4 KB that
  a client runs before its first command. A stdout cap under 4 KB makes the
  first command of such a client throw. To cap one command, call `handshake()`
  first. `withLimits` keeps the answer.
- `withMaxStdout` and `withMaxStderr` cap a buffered call. A stream call has no
  output limit. It keeps the timeout and the cancel grace.
- `withTimeout` ends a call that runs too long and throws
  `OcxTimedOutException`.
- `CancelToken.cancel()` is safe to call twice and from any thread. A call ends
  the `ocx` process and the processes it started. Where the platform has a
  normal stop, the SDK asks them to stop first. It kills what is left when
  `withCancelGrace` passes. On Windows there is no normal stop, so the SDK kills
  them at once.
- A cancelled call is never retried. See [Retry a call that is safe to
  repeat](retry.md).
