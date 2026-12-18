import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.ocx.sdk.Contract

/** C-166: a Kotlin test, so the Kotlin test compile has input. */
class KotlinCallersTest {
    @Test
    fun theContractHasCommands() {
        assertTrue(Contract.commands().isNotEmpty())
    }
}
