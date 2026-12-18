// doc: session-config-groovy
// doc-begin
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
// doc-end
