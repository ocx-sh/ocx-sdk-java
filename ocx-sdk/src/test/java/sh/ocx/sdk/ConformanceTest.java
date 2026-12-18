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

    @Test
    void decodeCorpus() throws IOException {
        List<CorpusCases.Case> cases = CorpusCases.load();
        assertTrue(cases.size() >= DECODE_FLOOR, "read " + cases.size() + " cases, expected at least " + DECODE_FLOOR);

        List<String> failures = new ArrayList<>();
        for (CorpusCases.Case c : cases) {
            List<String> problems = check(c);
            if (!problems.isEmpty()) {
                failures.add(c.name() + ": " + String.join("; ", problems));
            }
        }
        if (!failures.isEmpty()) {
            fail(failures.size() + " of " + cases.size() + " cases disagree:\n" + String.join("\n", failures));
        }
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
        ExitCode exitCode = ExitCode.of(((sh.ocx.sdk.json.JsonNumber) required(expect, "exit_code")).longValueExact());
        Raw raw = new Raw(exitCode, c.instance().getBytes(java.nio.charset.StandardCharsets.UTF_8), new byte[0], "conformance");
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
                    problems.add(field.getKey() + " is " + actual + ", expected " + field.getValue());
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
                            !outcome.isSuccess() && outcome.getExitCode().getValue() == exitCode.getValue();
                        default -> false;
                    };
            if (!matches) {
                problems.add("outcome " + expected + " expected, got success=" + outcome.isSuccess());
            }
        } catch (OcxFailedException e) {
            if (!"error_document".equals(expected) || e.getExitCode().getValue() != exitCode.getValue()) {
                problems.add("outcome " + expected + " expected, got " + e);
            }
        } catch (RuntimeException e) {
            problems.add("outcome " + expected + " expected, got " + e);
        }
        return problems;
    }
}
