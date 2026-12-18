// doc: errors-call-java
// doc-begin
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
// doc-end
