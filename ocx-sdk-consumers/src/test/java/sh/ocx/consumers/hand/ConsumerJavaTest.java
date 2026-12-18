package sh.ocx.consumers.hand;

import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.PackagePullArgs;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.provision.Found;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.provision.Provision;
import sh.ocx.sdk.provision.ProvisionOptions;
import sh.ocx.sdk.retry.RetryPolicy;
import sh.ocx.sdk.session.Session;
import sh.ocx.sdk.types.ExitCode;

/** C-202: the Java body of design section 12 compiles whole; the registry-free subset runs against the binary. */
@Tag("consumer")
class ConsumerJavaTest {
    /** Compiled and never run: the pull needs a registry. */
    @SuppressWarnings("unused")
    static boolean example(Path cache, Path home, String token) {
        Found found;
        try {
            found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache));
        } catch (OcxProvisionException e) {
            if (e.getKind() == OcxProvisionException.Kind.UNSUPPORTED_PLATFORM) {
                // ask for OCX_BINARY_PIN
            }
            throw e;
        }
        Ocx ocx =
                Session.empty()
                        .withVar(PublicEnv.OCX_HOME, home.toString())
                        .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
                        .applyTo(found.toOcx());
        try {
            var pulled =
                    RetryPolicy.defaults()
                            .call(() ->
                                    ocx.packagePull(
                                            new PackagePullArgs(
                                                    List.of("ocx.sh/jqlang/jq:1.8.2"))));
            return pulled != null;
        } catch (OcxFailedException e) {
            if (ExitCode.NOT_FOUND.equals(e.getExitCode())) {
                return false;
            }
            throw e;
        }
    }

    @Test
    void endToEndRuns() {
        Found found =
                Provision.ensure(
                        ProvisionOptions.defaults()
                                .withBinary(ConsumerBinary.binary().toAbsolutePath()));
        assertNotNull(found.toOcx().about());
    }
}
