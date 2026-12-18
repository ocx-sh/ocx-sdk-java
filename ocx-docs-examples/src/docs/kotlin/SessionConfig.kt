// doc: session-config-kotlin
// doc-begin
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
// doc-end
