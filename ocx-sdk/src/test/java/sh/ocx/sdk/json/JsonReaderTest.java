package sh.ocx.sdk.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import sh.ocx.sdk.types.BlobCounts;
import sh.ocx.sdk.types.CommitInfo;
import sh.ocx.sdk.types.IntegrationAttribution;

/**
 * C-111 and C-171: the strict reader against the vendored JSONTestSuite. The suite is test data under
 * {@code src/test/resources/JSONTestSuite}; its {@code PROVENANCE} pins the commit and one sha256 per file.
 */
class JsonReaderTest {
    private static final Path SUITE = Path.of("src/test/resources/JSONTestSuite");
    private static final Path PARSING = SUITE.resolve("test_parsing");

    /** Policy refuses a duplicate key, so these two {@code y_} files are the only accepted-by-the-suite refusals. */
    private static final Set<String> REFUSED_BY_POLICY =
            Set.of("y_object_duplicated_key.json", "y_object_duplicated_key_and_value.json");

    /**
     * Each {@code i_} file with the C-111 outcome its rule decides: true when the reader keeps it. A number lexeme within
     * 1,000 characters is kept whatever its range; invalid UTF-8, a lone surrogate, a byte order mark, UTF-16 bytes and
     * nesting of 128 or more are refused.
     */
    private static final Map<String, Boolean> IMPLEMENTATION_DEFINED = implementationDefined();

    private static Map<String, Boolean> implementationDefined() {
        Map<String, Boolean> table = new TreeMap<>();
        for (String name :
                List.of(
                        "i_number_double_huge_neg_exp",
                        "i_number_huge_exp",
                        "i_number_neg_int_huge_exp",
                        "i_number_pos_double_huge_exp",
                        "i_number_real_neg_overflow",
                        "i_number_real_pos_overflow",
                        "i_number_real_underflow",
                        "i_number_too_big_neg_int",
                        "i_number_too_big_pos_int",
                        "i_number_very_big_negative_int")) {
            table.put(name + ".json", true);
        }
        for (String name :
                List.of(
                        // a lone surrogate escape
                        "i_object_key_lone_2nd_surrogate",
                        "i_string_1st_surrogate_but_2nd_missing",
                        "i_string_1st_valid_surrogate_2nd_invalid",
                        "i_string_incomplete_surrogate_and_escape_valid",
                        "i_string_incomplete_surrogate_pair",
                        "i_string_incomplete_surrogates_escape_valid",
                        "i_string_invalid_lonely_surrogate",
                        "i_string_invalid_surrogate",
                        "i_string_inverted_surrogates_U+1D11E",
                        "i_string_lone_second_surrogate",
                        // invalid UTF-8, an encoded surrogate included
                        "i_string_invalid_utf-8",
                        "i_string_iso_latin_1",
                        "i_string_lone_utf8_continuation_byte",
                        "i_string_not_in_unicode_range",
                        "i_string_overlong_sequence_2_bytes",
                        "i_string_overlong_sequence_6_bytes",
                        "i_string_overlong_sequence_6_bytes_null",
                        "i_string_truncated-utf-8",
                        "i_string_UTF-8_invalid_sequence",
                        "i_string_UTF8_surrogate_U+D800",
                        // UTF-16 is not UTF-8, and a byte order mark is refused
                        "i_string_utf16BE_no_BOM",
                        "i_string_utf16LE_no_BOM",
                        "i_string_UTF-16LE_with_BOM",
                        "i_structure_UTF-8_BOM_empty_object",
                        // depth 128 or more
                        "i_structure_500_nested_arrays")) {
            table.put(name + ".json", false);
        }
        return table;
    }

    @Test
    void jsonTestSuite() throws IOException {
        verifyProvenance();

        List<String> failures = new ArrayList<>();
        Set<String> refusedYes = new TreeSet<>();
        int yes = 0;
        int no = 0;
        int implementation = 0;
        Set<String> implementationSeen = new TreeSet<>();
        try (Stream<Path> files = Files.list(PARSING)) {
            for (Path file : files.sorted().collect(Collectors.toList())) {
                String name = file.getFileName().toString();
                boolean accepted = accepts(file);
                if (name.startsWith("y_")) {
                    yes++;
                    if (!accepted) {
                        refusedYes.add(name);
                    }
                } else if (name.startsWith("n_")) {
                    no++;
                    if (accepted) {
                        failures.add(name + " is accepted, the suite says refuse");
                    }
                } else if (name.startsWith("i_")) {
                    implementation++;
                    implementationSeen.add(name);
                    Boolean expected = IMPLEMENTATION_DEFINED.get(name);
                    if (expected == null) {
                        failures.add(name + " has no rule in the i_ table");
                    } else if (expected != accepted) {
                        failures.add(
                                name
                                        + " is "
                                        + (accepted ? "accepted" : "refused")
                                        + ", the rule says "
                                        + (expected ? "accept" : "refuse"));
                    }
                } else {
                    failures.add(name + " is not a y_, n_ or i_ file");
                }
            }
        }
        if (!refusedYes.equals(REFUSED_BY_POLICY)) {
            Set<String> unexpected = new TreeSet<>(refusedYes);
            unexpected.removeAll(REFUSED_BY_POLICY);
            Set<String> missing = new TreeSet<>(REFUSED_BY_POLICY);
            missing.removeAll(refusedYes);
            failures.add(
                    "refused y_ files differ from the policy set: refused "
                            + unexpected
                            + ", accepted "
                            + missing);
        }
        Set<String> staleRows = new TreeSet<>(IMPLEMENTATION_DEFINED.keySet());
        staleRows.removeAll(implementationSeen);
        if (!staleRows.isEmpty()) {
            failures.add("the i_ table names files the suite lacks: " + staleRows);
        }
        assertEquals(95, yes, "y_ file count");
        assertEquals(188, no, "n_ file count");
        assertEquals(35, implementation, "i_ file count");
        assertTrue(failures.isEmpty(), () -> String.join("\n", failures));
    }

    /** C-111: a repeated key is refused and the message names it. */
    @Test
    void duplicateKeyIsRefused() {
        JsonException refused =
                assertThrows(
                        JsonException.class, () -> Json.parse("{\"a\":1,\"dup\":2,\"dup\":3}"));
        assertTrue(message(refused).contains("\"dup\""), message(refused));
    }

    /** C-112: null on a required field throws with the pointer, on an optional it is unset, in opaque JSON it stays. */
    @Test
    void nullOnRequiredIsAnError() {
        String commit =
                "{\"sha\":\"s\",\"short\":\"s\",\"describe\":\"d\",\"dirty\":false,\"branch\":null}";
        CommitInfo decoded = CommitInfo.fromJson(Json.parse(commit));
        assertNull(decoded.getBranch());
        assertNull(decoded.getCommittedAt());

        JsonException refused =
                assertThrows(
                        JsonException.class,
                        () ->
                                CommitInfo.fromJson(
                                        Json.parse(
                                                commit.replace("\"sha\":\"s\"", "\"sha\":null"))));
        assertTrue(message(refused).startsWith("/sha"), message(refused));

        IntegrationAttribution opaque =
                IntegrationAttribution.fromJson(
                        Json.parse("{\"integration_key\":\"k\",\"payload\":null}"));
        assertSame(JsonNull.INSTANCE, opaque.getPayload());
    }

    /** C-111, S-114, S-115, S-116: the numeric and size limits, and where the writer departs from none of them. */
    @Test
    void limitsAndSerdeDivergences() {
        Json.parse(nestedText(127));
        JsonException deep = assertThrows(JsonException.class, () -> Json.parse(nestedText(128)));
        assertTrue(message(deep).contains("127"), message(deep));

        String thousand = "1" + "0".repeat(999);
        assertEquals(thousand, ((JsonNumber) Json.parse(thousand)).lexeme());
        assertThrows(JsonException.class, () -> Json.parse(thousand + "0"));

        for (String kept : List.of("1e999", "9".repeat(400), "1.50", "1E5", "-0")) {
            JsonValue parsed = Json.parse(kept);
            assertEquals(kept, ((JsonNumber) parsed).lexeme());
            assertEquals(kept, new String(Json.writeUtf8(parsed), StandardCharsets.UTF_8));
        }

        // No generated type has a decimal field today (Wire.decimal has no caller), so only
        // decimalValue() is reachable here.
        JsonNumber huge = (JsonNumber) Json.parse("1e99999999999");
        assertThrows(JsonException.class, huge::decimalValue);

        String counts = "{\"present_count\":%s,\"mounted_count\":0,\"uploaded_count\":0}";
        assertEquals(
                9007199254740991L,
                BlobCounts.fromJson(Json.parse(counts.formatted("9007199254740991")))
                        .getPresentCount());
        for (String refused :
                List.of("1.0", "1e3", "9223372036854775808", "-9223372036854775809")) {
            assertThrows(
                    JsonException.class,
                    () -> BlobCounts.fromJson(Json.parse(counts.formatted(refused))),
                    refused);
        }
    }

    private static String message(JsonException failure) {
        return String.valueOf(failure.getMessage());
    }

    private static String nestedText(int depth) {
        return "[".repeat(depth) + "]".repeat(depth);
    }

    private static boolean accepts(Path file) throws IOException {
        try {
            JsonReader.read(Files.readAllBytes(file));
            return true;
        } catch (JsonException refused) {
            return false;
        } catch (RuntimeException | StackOverflowError crashed) {
            throw new AssertionError(
                    file.getFileName() + " crashed the reader: " + crashed, crashed);
        }
    }

    /** C-171: every listed file exists with its hash, and no file is unlisted. */
    private static void verifyProvenance() throws IOException {
        Map<String, String> listed = new TreeMap<>();
        for (String line :
                Files.readAllLines(SUITE.resolve("PROVENANCE"), StandardCharsets.UTF_8)) {
            if (line.matches("[0-9a-f]{64}  .+")) {
                listed.put(line.substring(66), line.substring(0, 64));
            }
        }
        Map<String, String> present = new TreeMap<>();
        try (Stream<Path> walk = Files.walk(SUITE)) {
            for (Path path : walk.filter(Files::isRegularFile).collect(Collectors.toList())) {
                String relative = SUITE.relativize(path).toString().replace('\\', '/');
                if (!relative.equals("PROVENANCE")) {
                    present.put(relative, sha256(path));
                }
            }
        }
        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, String> entry : listed.entrySet()) {
            String actual = present.get(entry.getKey());
            if (actual == null) {
                problems.add(entry.getKey() + " is listed but missing");
            } else if (!actual.equals(entry.getValue())) {
                problems.add(entry.getKey() + " has a different sha256 than PROVENANCE");
            }
        }
        for (String name : present.keySet()) {
            if (!listed.containsKey(name)) {
                problems.add(name + " is present but not listed");
            }
        }
        assertTrue(
                problems.isEmpty(),
                () -> "JSONTestSuite/PROVENANCE: " + String.join("; ", problems));
        assertEquals(319, listed.size(), "318 test_parsing files and the LICENSE");
    }

    private static String sha256(Path path) throws IOException {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
