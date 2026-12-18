package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.Contract;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.types.ContractVersions;

/** C-212: the pure judge of the acceptance compares a handshake with the generated contract. */
class SmokeTest {
    private static final String VERSION = "0.7.0";

    private static Map<String, Long> commands() {
        Map<String, Long> map = new LinkedHashMap<>();
        for (String command : Contract.commands()) {
            map.put(command, (long) Contract.commandVersion(command));
        }
        return map;
    }

    private static Map<String, Long> reports() {
        Map<String, Long> map = new LinkedHashMap<>();
        for (String root : Contract.reports()) {
            map.put(root, (long) Contract.reportVersion(root));
        }
        return map;
    }

    private static String object(Map<String, Long> map) {
        StringBuilder text = new StringBuilder("{");
        for (Map.Entry<String, Long> entry : map.entrySet()) {
            text.append(text.length() > 1 ? "," : "")
                    .append('"')
                    .append(entry.getKey())
                    .append("\":")
                    .append(entry.getValue());
        }
        return text.append('}').toString();
    }

    private static ContractVersions contract(
            long errors, Map<String, Long> commands, Map<String, Long> reports) {
        return ContractVersions.fromJson(
                Json.parse(
                        "{\"errors\":"
                                + errors
                                + ",\"commands\":"
                                + object(commands)
                                + ",\"reports\":"
                                + object(reports)
                                + "}"));
    }

    private static ContractVersions matching() {
        return contract(Contract.errorsVersion(), commands(), reports());
    }

    private static List<String> judge(
            String version, ContractVersions versions, Smoke.Requirement requirement) {
        return Smoke.judge(version, versions, requirement);
    }

    @Test
    void theGeneratedContractMatchesItself() {
        assertTrue(judge(VERSION, matching(), Smoke.Requirement.none()).isEmpty());
        assertFalse(Contract.commands().isEmpty());
        assertFalse(Contract.reports().isEmpty());
    }

    @Test
    void aWrongErrorsVersionIsOneMismatch() {
        ContractVersions versions = contract(Contract.errorsVersion() + 1L, commands(), reports());
        assertEquals(1, judge(VERSION, versions, Smoke.Requirement.none()).size());
    }

    @Test
    void aWrongCommandVersionIsOneMismatch() {
        Map<String, Long> commands = commands();
        String first = Contract.commands().first();
        commands.put(first, Contract.commandVersion(first) + 1L);
        List<String> found =
                judge(
                        VERSION,
                        contract(Contract.errorsVersion(), commands, reports()),
                        Smoke.Requirement.none());
        assertEquals(1, found.size());
        assertTrue(found.get(0).contains(first));
    }

    @Test
    void aWrongReportVersionIsOneMismatch() {
        Map<String, Long> reports = reports();
        String last = Contract.reports().last();
        reports.put(last, Contract.reportVersion(last) + 1L);
        List<String> found =
                judge(
                        VERSION,
                        contract(Contract.errorsVersion(), commands(), reports),
                        Smoke.Requirement.none());
        assertEquals(1, found.size());
        assertTrue(found.get(0).contains(last));
    }

    @Test
    void aMissingCommandIsAMismatch() {
        Map<String, Long> commands = commands();
        commands.remove(Contract.commands().first());
        assertEquals(
                1,
                judge(
                                VERSION,
                                contract(Contract.errorsVersion(), commands, reports()),
                                Smoke.Requirement.none())
                        .size());
    }

    @Test
    void aMissingReportIsAMismatch() {
        Map<String, Long> reports = reports();
        reports.remove(Contract.reports().first());
        assertEquals(
                1,
                judge(
                                VERSION,
                                contract(Contract.errorsVersion(), commands(), reports),
                                Smoke.Requirement.none())
                        .size());
    }

    @Test
    void anExtraEntryIsFine() {
        Map<String, Long> commands = commands();
        commands.put("future command", 9L);
        Map<String, Long> reports = reports();
        reports.put("FutureReport", 9L);
        assertTrue(
                judge(
                                VERSION,
                                contract(Contract.errorsVersion(), commands, reports),
                                Smoke.Requirement.none())
                        .isEmpty());
    }

    @Test
    void everyMismatchIsListed() {
        Map<String, Long> commands = commands();
        commands.remove(Contract.commands().first());
        Map<String, Long> reports = reports();
        reports.remove(Contract.reports().first());
        ContractVersions versions = contract(Contract.errorsVersion() + 1L, commands, reports);
        assertEquals(3, judge(VERSION, versions, Smoke.Requirement.none()).size());
    }

    @Test
    void aVersionThatDoesNotParseIsAMismatch() {
        assertEquals(1, judge("unknown", matching(), Smoke.Requirement.none()).size());
    }

    @Test
    void anExactVersionIsComparedOnTheCore() {
        assertTrue(
                judge("0.7.0-canary+x", matching(), new Smoke.Requirement("0.7.0+y", null))
                        .isEmpty());
        assertEquals(1, judge("0.7.1", matching(), new Smoke.Requirement("0.7.0", null)).size());
    }

    @Test
    void aChannelRejectsEveryCandidate() {
        assertEquals(1, judge(VERSION, matching(), new Smoke.Requirement("latest", null)).size());
        assertEquals(
                1, judge(VERSION, matching(), new Smoke.Requirement("latest-next", null)).size());
    }

    @Test
    void aCoreBelowTheMinimumIsAMismatch() {
        assertEquals(1, judge("0.6.9", matching(), new Smoke.Requirement(null, "0.7.0")).size());
        assertTrue(judge("0.7.0", matching(), new Smoke.Requirement(null, "0.7.0")).isEmpty());
        assertTrue(judge("1.0.0-rc.1", matching(), new Smoke.Requirement(null, "0.7.0")).isEmpty());
    }
}
