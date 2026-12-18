<!-- doc_type: how-to -->
<!-- doc_tier: everyday -->

# Change how ocx runs for one client {#session}

This page shows how to set an offline switch, a home directory or a credential
for one client.

A `Session` is a list of environment variables for the children of one `Ocx`
client. It changes nothing in your own process.

## Apply a session {#apply}

Build the session, then apply it to a client with `applyTo`. The example sets
`OCX_OFFLINE` and a credential, prints the session and makes one call that
needs no network. It reads the credential from the system property
`docs.token`, which the test sets to a fixed fake string.

### Session in Java

```java-run
// doc: session-config-java
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.session.Session;

public class SessionConfig {
    public static void main(String[] args) {
        String token = System.getProperty("docs.token", "");
        Session session = Session.empty()
                .withVar(PublicEnv.OCX_OFFLINE, "1")
                .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token);
        Ocx ocx = session.applyTo(Ocx.discover());
        System.out.println(session);
        System.out.println("ocx " + ocx.about().getVersion());
    }
}
```

### Session in Kotlin

```kotlin-run
// doc: session-config-kotlin
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.session.Session

fun main() {
    val token = System.getProperty("docs.token", "")
    val session =
        Session.empty()
            .withVar(PublicEnv.OCX_OFFLINE, "1")
            .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
    val ocx = session.applyTo(Ocx.discover())
    println(session)
    println("ocx " + ocx.about().version)
}
```

### Session in Groovy

```groovy-run
// doc: session-config-groovy
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.session.Session

def token = System.getProperty('docs.token', '')
def session = Session.empty()
        .withVar(PublicEnv.OCX_OFFLINE, '1')
        .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
def ocx = session.applyTo(Ocx.discover())
println session
println "ocx ${ocx.about().version}"
```

The output has the session and then the version, for example:

```text
[OCX_OFFLINE=1, OCX_IDENTITY_TOKEN=<redacted>]
ocx 0.7.0
```

The token does not appear in the output.

## Rules of a session {#rules}

- Names are `PublicEnv` constants, such as `PublicEnv.OCX_OFFLINE`. A typo is a
  compile error, and a name outside the public variables of `ocx` cannot be
  written.
- Values pass through unparsed. The session never trims, checks or converts a
  value. The client refuses a value that holds a NUL when you apply the session.
- `withSecret` hides the value in `toString` and in the `toString` of the client
  the session is applied to. A variable that `ocx` declares secret, such as
  `OCX_IDENTITY_TOKEN`, is hidden in `toString` even when you set it with
  `withVar`.
- The redaction covers only those renderings. `applyTo` sets a secret with
  `Ocx.withSecretEnv`, so the child still gets the real value as an environment
  variable. Hand a token only to a client whose children may read it.
- A name set twice keeps the last value.
- A session is immutable. Each `with` method returns a new session and leaves
  the receiver as it was.

## Remove a variable {#remove}

A session only adds variables. To stop a child from inheriting a variable of
your process, call `Ocx.withoutEnv` on the client:

```java
Ocx ocx = Ocx.discover().withoutEnv("OCX_IDENTITY_TOKEN");
```

The last call for a name wins, so a later `withEnv` sets it again. You cannot
remove `OCX_BINARY_PIN`, because every child gets the path of the binary the
client runs.
