import org.junit.jupiter.api.Test
import sh.ocx.sdk.Contract

import static org.junit.jupiter.api.Assertions.assertTrue

/** C-166: a Groovy test, so the Groovy test compile has input. */
class GroovyCallersTest {
    @Test
    void theContractKnowsExec() {
        assertTrue(Contract.isKnownCommand("exec"))
    }
}
