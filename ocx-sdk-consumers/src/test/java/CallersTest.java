import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import sh.ocx.sdk.Contract;

/** C-166: the module's own JUnit source set runs, so its test tasks have input. */
class CallersTest {
    @Test
    void theContractKnowsExec() {
        assertTrue(Contract.isKnownCommand("exec"));
    }
}
