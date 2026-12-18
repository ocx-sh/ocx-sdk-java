package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** C-216: the display form of a URL has no userinfo, query or fragment and never echoes what is no URL. */
class DisplayUrlTest {
    @Test
    void removesUserinfoQueryAndFragment() {
        Map<String, String> cases = new LinkedHashMap<>();
        cases.put("https://setup.ocx.sh/dist.json", "https://setup.ocx.sh/dist.json");
        cases.put("https://user:pw@host/path", "https://host/path");
        cases.put("https://user@host/path", "https://host/path");
        cases.put("https://host/path?token=abc", "https://host/path");
        cases.put("https://host/path#frag", "https://host/path");
        cases.put("https://host/path?q=1#frag", "https://host/path");
        cases.put("https://user:pw@host:8443/a/b?sig=x#y", "https://host:8443/a/b");
        cases.put("https://host", "https://host");
        cases.put("https://host?sig=x", "https://host");
        cases.put("https://host#f", "https://host");
        cases.put("https://u:p@host", "https://host");
        cases.put("http://u:p@host/x", "http://host/x");
        cases.put("https://a:b@c@host/x", "https://host/x");
        cases.put("https://host/p@th?x=y@z", "https://host/p@th");
        cases.put("https://user:pw@[::1]:8443/x", "https://[::1]:8443/x");
        cases.put("https://user:pw@host\\@evil/x", "https://host\\@evil/x");
        assertTrue(cases.size() >= 12, "the table holds at least 12 cases");
        for (Map.Entry<String, String> entry : cases.entrySet()) {
            String shown = DisplayUrl.of(entry.getKey());
            assertFalse(shown.contains("pw"), entry.getKey() + " -> " + shown);
            assertFalse(shown.contains("token"), entry.getKey() + " -> " + shown);
            assertFalse(shown.contains("frag"), entry.getKey() + " -> " + shown);
        }
        for (Map.Entry<String, String> entry : cases.entrySet()) {
            assertEquals(entry.getValue(), DisplayUrl.of(entry.getKey()), entry.getKey());
        }
    }

    @Test
    void noPartOfAPasswordSurvivesWhateverItHolds() {
        for (String character : new String[] {"/", "?", "#", "@", ":", "\\"}) {
            String password = "pre" + character + "hunter2";
            String[] inputs = {
                "https://user:" + password + "@host/x",
                "https://user:" + password + "@host:8443/x?a=b#c",
                "https://user:" + password + "@host",
            };
            for (String input : inputs) {
                String shown = DisplayUrl.of(input);
                assertFalse(shown.contains("pre"), input + " -> " + shown);
                assertFalse(shown.contains("hunter2"), input + " -> " + shown);
            }
        }
    }

    @Test
    void aPasswordOfDigitsBeforeASlashIsNotTakenForAPort() {
        String shown = DisplayUrl.of("https://user:1234/hunter2@host/x");
        assertFalse(shown.contains("1234"), shown);
        assertFalse(shown.contains("hunter2"), shown);
    }

    @Test
    void neverEchoesWhatIsNoUrl() {
        String[] inputs = {
            "",
            "not a url with a secret hunter2",
            "user:hunter2@host/path",
            "//user:hunter2@host/path",
            "://user:hunter2@host/",
            "ht tp://user:hunter2@host/",
            "user:hunter2@host://x",
            "c:\\Users\\hunter2",
        };
        for (String input : inputs) {
            String shown = DisplayUrl.of(input);
            assertFalse(shown.contains("hunter2"), input + " -> " + shown);
        }
        assertEquals(inputs.length, 8, "the input list is not empty");
    }
}
