package sh.ocx.sdk.integration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sh.ocx.sdk.IndexListArgs;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxDecodeException;
import sh.ocx.sdk.PackageReceiptArgs;
import sh.ocx.sdk.json.Json;
import sh.ocx.sdk.json.JsonArray;
import sh.ocx.sdk.json.JsonBoolean;
import sh.ocx.sdk.json.JsonNull;
import sh.ocx.sdk.json.JsonNumber;
import sh.ocx.sdk.json.JsonObject;
import sh.ocx.sdk.json.JsonString;
import sh.ocx.sdk.json.JsonValue;
import sh.ocx.sdk.types.Model;

/**
 * Decoding of reports through the client: every position of a captured report is replaced by a value of another JSON
 * type, and the call must either accept it (an open or optional position) or refuse it as a decode error or a contract mismatch.
 */
class DecodeCoverageTest {
    @TempDir Path dir;

    private static final List<JsonValue> WRONG =
            List.of(
                    new JsonObject(Map.of()),
                    new JsonArray(List.of()),
                    new JsonString("text"),
                    JsonNumber.of(7),
                    new JsonNumber("1.5"),
                    new JsonBoolean(true),
                    JsonNull.INSTANCE);

    @Test
    void aWronglyTypedPositionIsRefusedAndNeverAnotherFailure() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        Path stdout = script.file("stdout.txt", "");
        Ocx ocx = script.current().withEnv("FAKE_STDOUT", stdout.toString());
        Map<String, Consumer<Ocx>> calls = new LinkedHashMap<>();
        calls.put("captured_about", Ocx::about);
        calls.put("captured_clean_empty", Ocx::clean);
        calls.put("captured_config_update_not_configured", Ocx::configUpdate);
        calls.put("captured_status", Ocx::status);
        calls.put("captured_logout", Ocx::logout);
        calls.put("captured_index_catalog_empty", Ocx::indexCatalog);
        calls.put(
                "captured_package_receipt",
                client -> client.packageReceipt(new PackageReceiptArgs(dir)));
        int refused = 0;
        for (Map.Entry<String, Consumer<Ocx>> entry : calls.entrySet()) {
            JsonValue document = Json.parse(ScriptBinary.corpus(entry.getKey() + "/instance.json"));
            assertEquals(
                    0,
                    attempt(ocx, stdout, document, entry.getValue()),
                    entry.getKey() + " decodes unchanged");
            List<List<Object>> paths = new ArrayList<>();
            collect(document, new ArrayList<>(), paths);
            for (List<Object> path : paths) {
                for (JsonValue wrong : WRONG) {
                    refused +=
                            attempt(
                                    ocx,
                                    stdout,
                                    replace(document, path, 0, wrong),
                                    entry.getValue());
                }
                refused += attempt(ocx, stdout, replace(document, path, 0, null), entry.getValue());
            }
        }
        assertTrue(refused > 50, "decode errors seen: " + refused);
    }

    @Test
    void aDecodedReportWritesBackToTheDocumentItCameFrom() throws IOException {
        ScriptBinary script = ScriptBinary.in(dir);
        Path stdout = script.file("stdout.txt", "");
        Ocx ocx = script.current().withEnv("FAKE_STDOUT", stdout.toString());
        Map<String, Function<Ocx, Model>> calls = new LinkedHashMap<>();
        calls.put("captured_about", Ocx::about);
        calls.put("synthetic_omitted_optional", Ocx::about);
        calls.put("captured_clean_empty", Ocx::clean);
        calls.put(
                "captured_config_update_not_configured",
                client -> client.configUpdate().getReport());
        calls.put("synthetic_unknown_enum_value", client -> client.configUpdate().getReport());
        calls.put("captured_status", Ocx::status);
        calls.put("captured_logout", Ocx::logout);
        calls.put("captured_index_catalog_empty", Ocx::indexCatalog);
        calls.put(
                "synthetic_index_list_no_match",
                client -> client.indexList(new IndexListArgs(List.of("a"))));
        calls.put(
                "captured_package_receipt",
                client -> client.packageReceipt(new PackageReceiptArgs(dir)));
        for (Map.Entry<String, Function<Ocx, Model>> entry : calls.entrySet()) {
            String text = ScriptBinary.corpus(entry.getKey() + "/instance.json");
            Files.writeString(stdout, text);
            Model model = entry.getValue().apply(ocx);
            // The model writes the document without its schema version, which the root and not the
            // report holds.
            Map<String, JsonValue> members =
                    new LinkedHashMap<>(((JsonObject) Json.parse(text)).members());
            members.remove("schema_version");
            String original = new JsonObject(members).toString();
            assertEquals(original, model.toJson().toString(), entry.getKey());
            assertEquals(original, model.toString(), entry.getKey());
            if (entry.getKey().contains("unknown_enum")) {
                assertEquals(List.of("/status"), model.unknownPointers());
            } else {
                assertEquals(List.of(), model.unknownPointers(), entry.getKey());
            }
        }
    }

    private static int attempt(Ocx ocx, Path stdout, JsonValue document, Consumer<Ocx> call) {
        try {
            Files.write(stdout, Json.writeUtf8(document));
            call.accept(ocx);
            return 0;
        } catch (OcxDecodeException | OcxContractMismatchException e) {
            return 1;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        } catch (RuntimeException e) {
            return fail("a wrongly typed report must be a decode error or a mismatch, got " + e, e);
        }
    }

    /** Every position below the root, as a path of member names and item indexes. */
    private static void collect(JsonValue value, List<Object> path, List<List<Object>> into) {
        if (value instanceof JsonObject object) {
            for (Map.Entry<String, JsonValue> member : object.members().entrySet()) {
                List<Object> next = new ArrayList<>(path);
                next.add(member.getKey());
                into.add(next);
                collect(member.getValue(), next, into);
            }
        } else if (value instanceof JsonArray array) {
            for (int index = 0; index < array.items().size(); index++) {
                List<Object> next = new ArrayList<>(path);
                next.add(index);
                into.add(next);
                collect(array.items().get(index), next, into);
            }
        }
    }

    /** A copy of {@code value} with the position replaced, or removed when {@code replacement} is null. */
    private static JsonValue replace(
            JsonValue value, List<Object> path, int depth, JsonValue replacement) {
        Object step = path.get(depth);
        boolean last = depth == path.size() - 1;
        if (value instanceof JsonObject object) {
            Map<String, JsonValue> members = new LinkedHashMap<>(object.members());
            if (last && replacement == null) {
                members.remove((String) step);
            } else {
                members.put(
                        (String) step,
                        last
                                ? replacement
                                : replace(
                                        members.get((String) step), path, depth + 1, replacement));
            }
            return new JsonObject(members);
        }
        JsonArray array = (JsonArray) value;
        List<JsonValue> items = new ArrayList<>(array.items());
        int index = (Integer) step;
        if (last && replacement == null) {
            items.remove(index);
        } else {
            items.set(
                    index,
                    last ? replacement : replace(items.get(index), path, depth + 1, replacement));
        }
        return new JsonArray(items);
    }
}
