<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Retry a call that is safe to repeat {#retry}

This page shows how to retry a failed call with `RetryPolicy`, and when the
policy refuses.

A failed call throws an `OcxFailedException`. Its `isRetryable()` flag says
whether `ocx` marks the failure as one that may pass on a second try. To tell
failures apart by exit code, see [Branch on the exit code of a failed
call](errors.md).

## Retry a call {#retry-call}

`RetryPolicy.defaults()` retries a failed call up to three attempts in total,
with a growing wait between attempts. The example wraps the same failing call
and counts how often it ran.

### Retry in Java

```java-run
// doc: errors-retry-java
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.PackageInstallArgs;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.retry.RetryPolicy;
import sh.ocx.sdk.session.Session;

public class ErrorsRetry {
    public static void main(String[] args) {
        Ocx ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, "1").applyTo(Ocx.discover());
        AtomicInteger runs = new AtomicInteger();
        try {
            RetryPolicy.defaults().call(() -> {
                runs.incrementAndGet();
                return ocx.packageInstall(new PackageInstallArgs(List.of("ocx.sh/no/such:1.0.0")));
            });
        } catch (OcxFailedException failure) {
            System.out.println("ran " + runs.get() + " time, retryable " + failure.isRetryable());
        }
    }
}
```

### Retry in Kotlin

```kotlin-run
// doc: errors-retry-kotlin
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
```

### Retry in Groovy

```groovy-run
// doc: errors-retry-groovy
import java.util.concurrent.atomic.AtomicInteger
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.retry.RetryPolicy
import sh.ocx.sdk.session.Session

def ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, '1').applyTo(Ocx.discover())
def runs = new AtomicInteger()
try {
    RetryPolicy.defaults().call {
        runs.incrementAndGet()
        ocx.packageInstall(new PackageInstallArgs(['ocx.sh/no/such:1.0.0']))
    }
} catch (OcxFailedException failure) {
    println "ran ${runs.get()} time, retryable ${failure.retryable}"
}
```

The output is one line:

```text
ran 1 time, retryable false
```

The call ran once. The error is not marked retryable, so the policy rethrows it
at once.

## Rules {#rules}

- Retry only an error that `ocx` marks retryable. `isRetryable()` tells you.
- A policy never retries a mutating command by default. `packageInstall` is one.
  `withMutating(true)` lifts this for a call you know is safe to repeat.
- Never retry a child run through exec or spawn. The child may have changed
  state, and the policy never retries such a passthrough command.
- A cancelled call is not retried. Cancellation ends a wait and throws
  `OcxCancelledException`. To stop a running call, see [Bound the output of a
  call and cancel it](stream-and-cancel.md).
