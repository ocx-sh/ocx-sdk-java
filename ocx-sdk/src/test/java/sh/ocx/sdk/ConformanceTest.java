package sh.ocx.sdk;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonArray;
import sh.ocx.sdk.json.JsonObject;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;
import sh.ocx.sdk.types.ExitCode;
import sh.ocx.sdk.types.Model;

/**
 * C-106 to C-114, C-121: decodes every case of the language-neutral corpus the way a caller would and
 * compares the result with its {@code expect.json}, following the algorithm of the Rust SDK.
 */
class ConformanceTest {
    /** Fewer cases than this means the walk read a different directory than the corpus. */
    private static final int DECODE_FLOOR = 35;

    private static final int CAPTURED_FLOOR = 25;

    @Test
    void decodeCorpus() throws IOException {
        List<CorpusCases.Case> cases = CorpusCases.load();
        assertTrue(
                cases.size() >= DECODE_FLOOR,
                "read " + cases.size() + " cases, expected at least " + DECODE_FLOOR);

        List<String> failures = new ArrayList<>();
        for (CorpusCases.Case c : cases) {
            List<String> problems = check(c);
            if (!problems.isEmpty()) {
                failures.add(c.name() + ": " + String.join("; ", problems));
            }
        }
        if (!failures.isEmpty()) {
            fail(
                    failures.size()
                            + " of "
                            + cases.size()
                            + " cases disagree:\n"
                            + String.join("\n", failures));
        }
    }

    /** C-110, S-113: every captured case survives decode, encode and decode, and encodes back to its own tree. */
    @Test
    void capturedCasesRoundTrip() throws IOException {
        List<String> failures = new ArrayList<>();
        int checked = 0;
        for (CorpusCases.Case c : CorpusCases.load()) {
            if (!c.name().startsWith("captured_") || !"ok".equals(text(c.expect(), "decode"))) {
                continue;
            }
            checked++;
            String rootName = text(c.expect(), "root");
            JsonObject instance = (JsonObject) Json.parse(c.instance());
            Model decoded = Contract.decodeRoot(rootName, instance);
            JsonValue encoded = decoded.toJson();
            // The model does not keep the envelope version, so the re-decode gets the instance's
            // back.
            Map<String, JsonValue> versioned =
                    new java.util.LinkedHashMap<>(((JsonObject) encoded).members());
            versioned.put("schema_version", instance.get("schema_version"));
            if (!Contract.decodeRoot(rootName, new JsonObject(versioned)).equals(decoded)) {
                failures.add(c.name() + ": fromJson(toJson(m)) does not equal m");
            }
            Map<String, JsonValue> expected = new java.util.LinkedHashMap<>(instance.members());
            expected.remove("schema_version");
            if (!(encoded instanceof JsonObject out)) {
                failures.add(c.name() + ": the root encodes to " + encoded);
                continue;
            }
            Map<String, JsonValue> actual = new java.util.LinkedHashMap<>(out.members());
            actual.remove("schema_version");
            if (!expected.equals(actual)) {
                failures.add(
                        c.name()
                                + ": "
                                + firstDifference(
                                        "", new JsonObject(expected), new JsonObject(actual)));
            }
        }
        assertTrue(
                checked >= CAPTURED_FLOOR,
                "checked " + checked + " captured cases, expected at least " + CAPTURED_FLOOR);
        if (!failures.isEmpty()) {
            fail(
                    failures.size()
                            + " captured cases do not round-trip:\n"
                            + String.join("\n", failures));
        }
    }

    /** The RFC 6901 pointer of the first place where two trees differ, with both sides. */
    private static String firstDifference(String pointer, JsonValue expected, JsonValue actual) {
        if (expected instanceof JsonObject e && actual instanceof JsonObject a) {
            for (Map.Entry<String, JsonValue> member : e.members().entrySet()) {
                String child =
                        pointer + "/" + member.getKey().replace("~", "~0").replace("/", "~1");
                JsonValue other = a.get(member.getKey());
                if (other == null) {
                    return child + " is dropped, expected " + member.getValue();
                }
                if (!member.getValue().equals(other)) {
                    return firstDifference(child, member.getValue(), other);
                }
            }
            for (String key : a.members().keySet()) {
                if (e.get(key) == null) {
                    return pointer + "/" + key.replace("~", "~0").replace("/", "~1") + " is added";
                }
            }
        } else if (expected instanceof JsonArray e
                && actual instanceof JsonArray a
                && e.items().size() == a.items().size()) {
            for (int i = 0; i < e.items().size(); i++) {
                if (!e.items().get(i).equals(a.items().get(i))) {
                    return firstDifference(pointer + "/" + i, e.items().get(i), a.items().get(i));
                }
            }
        }
        return (pointer.isEmpty() ? "/" : pointer) + " is " + actual + ", expected " + expected;
    }

    private static JsonValue required(JsonObject expect, String key) {
        JsonValue value = expect.get(key);
        if (value == null) {
            throw new AssertionError("expect.json has no " + key);
        }
        return value;
    }

    private static String text(JsonObject expect, String key) {
        return ((JsonString) required(expect, key)).value();
    }

    private static List<String> pointers(JsonObject expect, String key) {
        List<String> out = new ArrayList<>();
        if (expect.get(key) instanceof JsonArray array) {
            for (JsonValue item : array.items()) {
                out.add(((JsonString) item).value());
            }
        }
        return out;
    }

    /** The value at an RFC 6901 pointer, or null when any step is missing. */
    private static @Nullable JsonValue at(JsonValue root, String pointer) {
        JsonValue current = root;
        if (pointer.isEmpty()) {
            return current;
        }
        for (String raw : pointer.substring(1).split("/", -1)) {
            String token = raw.replace("~1", "/").replace("~0", "~");
            if (current instanceof JsonObject object) {
                current = object.get(token);
            } else if (current instanceof JsonArray array && token.matches("0|[1-9][0-9]{0,8}")) {
                int index = Integer.parseInt(token);
                current = index < array.items().size() ? array.items().get(index) : null;
            } else {
                return null;
            }
            if (current == null) {
                return null;
            }
        }
        return current;
    }

    private static <T extends Model> Outcome<T> outcome(Raw raw, Root<T> root) {
        return raw.toOutcome(root);
    }

    private static List<String> check(CorpusCases.Case c) {
        JsonObject expect = c.expect();
        String rootName = text(expect, "root");
        ExitCode exitCode =
                ExitCode.of(
                        ((sh.ocx.sdk.json.JsonNumber) required(expect, "exit_code"))
                                .longValueExact());
        Raw raw =
                new Raw(
                        exitCode,
                        c.instance().getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        new byte[0],
                        "conformance");
        Root<?> root = Roots.byName(rootName);
        List<String> problems = new ArrayList<>();
        if (root == null) {
            problems.add("no root named " + rootName);
            return problems;
        }
        JsonValue instance = Json.parse(c.instance());

        if ("refused".equals(text(expect, "decode"))) {
            if (!"contract_mismatch".equals(text(expect, "error"))) {
                problems.add("unknown refusal " + expect.get("error"));
            }
            try {
                Contract.decodeRoot(rootName, instance);
                problems.add("decodeRoot did not refuse with a contract mismatch");
            } catch (OcxContractMismatchException expected) {
                // refused as expected
            } catch (RuntimeException e) {
                problems.add("decodeRoot threw " + e);
            }
            try {
                outcome(raw, root);
                problems.add("the outcome path did not refuse with a contract mismatch");
            } catch (OcxContractMismatchException expected) {
                // refused as expected
            } catch (RuntimeException e) {
                problems.add("the outcome path threw " + e);
            }
            return problems;
        }
        if (!"ok".equals(text(expect, "decode"))) {
            problems.add("unknown decode " + expect.get("decode"));
            return problems;
        }

        Model decoded;
        try {
            decoded = Contract.decodeRoot(rootName, instance);
        } catch (RuntimeException e) {
            problems.add("decodeRoot did not decode the root: " + e);
            return problems;
        }

        List<String> unknown = pointers(expect, "unknown");
        if (!decoded.unknownPointers().equals(unknown)) {
            problems.add("unknown pointers " + decoded.unknownPointers() + ", expected " + unknown);
        }
        JsonValue again = decoded.toJson();
        if (expect.get("fields") instanceof JsonObject fields) {
            for (Map.Entry<String, JsonValue> field : fields.members().entrySet()) {
                JsonValue actual = at(again, field.getKey());
                if (!field.getValue().equals(actual)) {
                    problems.add(
                            field.getKey() + " is " + actual + ", expected " + field.getValue());
                }
            }
        }
        for (String pointer : pointers(expect, "absent")) {
            if (at(again, pointer) != null) {
                problems.add(pointer + " is set; an unset optional must stay absent");
            }
        }

        String expected = text(expect, "outcome");
        try {
            Outcome<?> outcome = outcome(raw, root);
            boolean matches =
                    switch (expected) {
                        case "success" -> outcome.isSuccess();
                        case "failed_with_report" ->
                                !outcome.isSuccess()
                                        && outcome.getExitCode().getValue() == exitCode.getValue();
                        default -> false;
                    };
            if (!matches) {
                problems.add(
                        "outcome " + expected + " expected, got success=" + outcome.isSuccess());
            }
        } catch (OcxFailedException e) {
            if (!"error_document".equals(expected)
                    || e.getExitCode().getValue() != exitCode.getValue()) {
                problems.add("outcome " + expected + " expected, got " + e);
            }
        } catch (RuntimeException e) {
            problems.add("outcome " + expected + " expected, got " + e);
        }
        return problems;
    }
}
