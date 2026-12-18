// doc: session-config-java
// doc-begin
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
// doc-end
