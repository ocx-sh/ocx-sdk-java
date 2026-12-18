package sh.ocx.consumers.hand

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackagePullArgs
import sh.ocx.sdk.PublicEnv
import sh.ocx.sdk.provision.OcxProvisionException
import sh.ocx.sdk.provision.Provision
import sh.ocx.sdk.provision.ProvisionOptions
import sh.ocx.sdk.retry.RetryPolicy
import sh.ocx.sdk.session.Session
import sh.ocx.sdk.types.ExitCode
import java.nio.file.Path

/** C-202: the Kotlin body of design section 12 compiles whole, warnings as errors; the registry-free subset runs. */
@Tag("consumer")
class ConsumerKotlinTest {
    /** Compiled and never run: the pull needs a registry. */
    @Suppress("unused")
    fun example(
        cache: Path,
        home: Path,
        token: String,
    ): Any? {
        val found =
            try {
                Provision.ensure(ProvisionOptions.defaults().withCacheDir(cache))
            } catch (e: OcxProvisionException) {
                if (e.kind == OcxProvisionException.Kind.UNSUPPORTED_PLATFORM) {
                    // ask for OCX_BINARY_PIN
                }
                throw e
            }
        val ocx =
            Session
                .empty()
                .withVar(PublicEnv.OCX_HOME, home.toString())
                .withSecret(PublicEnv.OCX_IDENTITY_TOKEN, token)
                .applyTo(found.toOcx())
        try {
            val pulled = RetryPolicy.defaults().call { ocx.packagePull(PackagePullArgs(listOf("ocx.sh/jqlang/jq:1.8.2"))) }
            return pulled
        } catch (e: OcxFailedException) {
            if (e.exitCode != ExitCode.NOT_FOUND) throw e
            return null
        }
    }

    @Test
    fun endToEndRuns() {
        val found = Provision.ensure(ProvisionOptions.defaults().withBinary(ConsumerBinary.binary().toAbsolutePath()))
        assertNotNull(found.toOcx().about())
    }
}
