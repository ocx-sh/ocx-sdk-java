<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Branch on the exit code of a failed call {#errors}

This page shows how to tell one failed call from another by its exit code.

A call that fails throws an `OcxFailedException`. It carries the exit code, the
error category, the detail and a flag that says whether the failure is
retryable. To repeat a call that is safe to repeat, see [Retry a call that is
safe to repeat](retry.md).

## Branch on the exit code {#branch}

The example runs `packageInstall` for a package that cannot exist, with
`OCX_OFFLINE` set. It catches the exception and branches on `getExitCode()`
against the `ExitCode` constants.

### Branch in Java

```java-run
// doc: errors-call-java
import java.util.List;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.PackageInstallArgs;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.session.Session;
import sh.ocx.sdk.types.ExitCode;

public class ErrorsCall {
    public static void main(String[] args) {
        Ocx ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, "1").applyTo(Ocx.discover());
        try {
            ocx.packageInstall(new PackageInstallArgs(List.of("ocx.sh/no/such:1.0.0")));
        } catch (OcxFailedException failure) {
            ExitCode code = failure.getExitCode();
            if (code.equals(ExitCode.NOT_FOUND)) {
                System.out.println("missing package, exit code " + code.getValue());
            } else if (code.equals(ExitCode.POLICY_BLOCKED)) {
                System.out.println("offline, exit code " + code.getValue());
            } else {
                System.out.println("other failure, exit code " + code.getValue());
            }
            String category = failure.getCategory().getValue();
            System.out.println("category " + category + ", retryable " + failure.isRetryable());
        }
    }
}
```

### Branch in Kotlin

```kotlin-run
// doc: errors-call-kotlin
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.session.Session
import sh.ocx.sdk.types.ExitCode

fun main() {
    val ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, "1").applyTo(Ocx.discover())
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
}
```

### Branch in Groovy

```groovy-run
// doc: errors-call-groovy
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.session.Session
import sh.ocx.sdk.types.ExitCode

def ocx = Session.empty().withVar(PublicEnv.OCX_OFFLINE, '1').applyTo(Ocx.discover())
try {
    ocx.packageInstall(new PackageInstallArgs(['ocx.sh/no/such:1.0.0']))
} catch (OcxFailedException failure) {
    def code = failure.exitCode
    if (code == ExitCode.NOT_FOUND) {
        println "missing package, exit code ${code.value}"
    } else if (code == ExitCode.POLICY_BLOCKED) {
        println "offline, exit code ${code.value}"
    } else {
        println "other failure, exit code ${code.value}"
    }
    println "category ${failure.category.value}, retryable ${failure.retryable}"
}
```

The output is two lines:

```text
offline, exit code 81
category permission_denied, retryable false
```

Exit code 81 is `ExitCode.POLICY_BLOCKED`. `ocx` refuses the install
because the offline switch is on. Without the switch,
a package that does not exist fails with `ExitCode.NOT_FOUND` (79). For the
messages of an offline run, see [The lock is stale or the network is
off](../troubleshooting/lock-and-offline.md).

## Rules {#rules}

- Branch on the exit code and the detail slug. Never branch on the message,
  because its words can change in any release.
- Tolerate an unknown exit code or detail slug. `ExitCode.of` keeps a value that
  the SDK does not know, so an unknown code does not break your code.
- `isRetryable()` says whether `ocx` marks the failure retryable. For what to
  do with it, see [Retry a call that is safe to repeat](retry.md).
