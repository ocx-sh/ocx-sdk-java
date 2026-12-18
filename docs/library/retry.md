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
and counts how often it ran. Each fence starts at the counter. Above it, `ocx`
is `Session.empty().withVar(PublicEnv.OCX_OFFLINE, "1")` applied to
`Ocx.discover()`.

The whole file, with its imports, is
`ocx-docs-examples/src/docs/java/ErrorsRetry.java` in this repository. The
Kotlin and Groovy files sit beside it, in `kotlin/` and `groovy/`.

### Retry in Java

```java-run
// doc: errors-retry-java
        AtomicInteger runs = new AtomicInteger();
        try {
            RetryPolicy.defaults().call(() -> {
                runs.incrementAndGet();
                return ocx.packageInstall(new PackageInstallArgs(List.of("ocx.sh/no/such:1.0.0")));
            });
        } catch (OcxFailedException failure) {
            System.out.println("ran " + runs.get() + " time, retryable " + failure.isRetryable());
        }
```

### Retry in Kotlin

```kotlin-run
// doc: errors-retry-kotlin
    val runs = AtomicInteger()
    try {
        RetryPolicy.defaults().call {
            runs.incrementAndGet()
            ocx.packageInstall(PackageInstallArgs(listOf("ocx.sh/no/such:1.0.0")))
        }
    } catch (failure: OcxFailedException) {
        println("ran ${runs.get()} time, retryable ${failure.isRetryable}")
    }
```

### Retry in Groovy

```groovy-run
// doc: errors-retry-groovy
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

The call ran once. The contract does not list `package install` as mutating, so
the retryable flag alone decides. The error is not marked retryable, so the
policy rethrows it at once.

## Rules {#rules}

- Retry only an error that `ocx` marks retryable. `isRetryable()` tells you.
- A policy never retries a mutating command by default. The contract lists
  which commands mutate, for example `packagePush` and `packageUninstall`.
  `withMutating(true)` lifts this for a call you know is safe to repeat.
- Never retry a child run through exec or spawn. The child may have changed
  state, and the policy never retries such a passthrough command.
- A cancelled call is not retried. A token set with `RetryPolicy.withCancel`
  or a thread interrupt ends a wait and throws `OcxCancelledException`. A token
  on the client, set with `Ocx.withCancel`, does not end the wait, so pass the
  same token to both. To stop a running call, see [Bound the output of a call
  and cancel it](stream-and-cancel.md).
