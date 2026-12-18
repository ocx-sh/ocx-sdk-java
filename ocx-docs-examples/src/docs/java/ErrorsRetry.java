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
// doc-begin
        AtomicInteger runs = new AtomicInteger();
        try {
            RetryPolicy.defaults().call(() -> {
                runs.incrementAndGet();
                return ocx.packageInstall(new PackageInstallArgs(List.of("ocx.sh/no/such:1.0.0")));
            });
        } catch (OcxFailedException failure) {
            System.out.println("ran " + runs.get() + " time, retryable " + failure.isRetryable());
        }
// doc-end
    }
}
