package sh.ocx.consumers.hand

import groovy.transform.CompileStatic
import java.nio.file.Path
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackagePullArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.provision.Found
import sh.ocx.sdk.provision.OcxProvisionException
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions
import sh.ocx.sdk.retry.RetryPolicy
import sh.ocx.sdk.session.Session
import sh.ocx.sdk.types.ExitCode

import static org.junit.jupiter.api.Assertions.assertNotNull

/** C-202: the Groovy body of design section 12 compiles whole under CompileStatic; the registry-free subset runs. */
@Tag('consumer')
@CompileStatic
class ConsumerGroovyTest {
    /** Compiled and never run: the pull needs a registry. */
    static boolean example(Path cache, Path home, String token) {
        Found found
        try {
            found = Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache))
        } catch (OcxProvisionException e) {
            if (e.kind == OcxProvisionException.Kind.UNSUPPORTED_PLATFORM) { /* ask for OCX_BINARY_PIN */ }
            throw e
        }
        def ocx = Session.empty()
            .withVar(PublicEnv.OCX_HOME, home.toString())
            .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
            .applyTo(found.toOcx())
        try {
            def pulled = RetryPolicy.defaults().call { ocx.packagePull(new PackagePullArgs(['ocx.sh/jqlang/jq:1.8.2'])) }
            return pulled != null
        } catch (OcxFailedException e) {
            if (e.exitCode != ExitCode.NOT_FOUND) throw e
            return false
        }
    }

    @Test
    void endToEndRuns() {
        Found found = Provision.ensure(ProvisionOptions.defaults().withBinary(ConsumerBinary.binary().toAbsolutePath()))
        assertNotNull(found.toOcx().about())
    }
}
