package sh.ocx.sdk.provision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** C-212, C-214: versions parse as {@code X.Y.Z[-pre][+build]} and compare by core. */
class VersionsTest {
    @Test
    void parsesTheCoreAndIgnoresPreReleaseAndBuild() {
        String[] valid = {
            "0.7.0",
            "1.2.3",
            "10.20.30",
            "0.0.0",
            "1.0.0-alpha",
            "1.0.0-alpha.1",
            "1.0.0-0.3.7",
            "1.0.0+build.5",
            "0.7.0-canary_x".replace('_', '-'),
            "1.0.0-rc.1+build.1",
            "2.0.0-x-y-z.--",
            "123456789012345678.0.0",
        };
        for (String version : valid) {
            assertNotNull(Versions.core(version), version);
        }
        assertEquals(new Versions.Core(0, 7, 0), Versions.core("0.7.0-canary-123+sha.abc"));
        assertEquals(new Versions.Core(1, 2, 3), Versions.core("1.2.3"));
        assertTrue(valid.length >= 12);
    }

    @Test
    void refusesWhatIsNoVersion() {
        String[] invalid = {
            "",
            "1",
            "1.2",
            "1.2.3.4",
            "01.2.3",
            "1.02.3",
            "1.2.03",
            "a.b.c",
            "1.2.x",
            "1.2.3-",
            "1.2.3+",
            "1.2.3-a..b",
            "1.2.3-é",
            "v1.2.3",
            " 1.2.3",
            "1.2.3 ",
            "1.2.3-a b",
            "-1.2.3",
            "1.-2.3",
            "1234567890123456789.0.0",
            "../x",
            "1.2.3/../x",
            "latest",
            "latest-next",
        };
        for (String version : invalid) {
            assertNull(Versions.core(version), "'" + version + "'");
        }
        assertTrue(invalid.length >= 12);
    }

    @Test
    void sameCoreIgnoresPreReleaseAndBuild() {
        assertTrue(Versions.sameCore("0.7.0", "0.7.0"));
        assertTrue(Versions.sameCore("0.7.0", "0.7.0-canary+x"));
        assertTrue(Versions.sameCore("0.7.0+a", "0.7.0-rc.1"));
        assertFalse(Versions.sameCore("0.7.0", "0.7.1"));
        assertFalse(Versions.sameCore("0.7.0", "0.6.9"));
        assertFalse(Versions.sameCore("0.7.0", "latest"));
        assertFalse(Versions.sameCore("latest", "latest"));
    }

    @Test
    void atLeastComparesCores() {
        assertTrue(Versions.atLeast("0.7.0", "0.7.0"));
        assertTrue(Versions.atLeast("0.7.1", "0.7.0"));
        assertTrue(Versions.atLeast("1.0.0", "0.9.9"));
        assertTrue(Versions.atLeast("0.7.0-canary", "0.7.0"));
        assertFalse(Versions.atLeast("0.6.9", "0.7.0"));
        assertFalse(Versions.atLeast("0.7.0", "0.7.1"));
        assertFalse(Versions.atLeast("garbage", "0.7.0"));
        assertFalse(Versions.atLeast("0.7.0", "garbage"));
    }

    @Test
    void newestFirstOrdersByCoreThenNameAndPutsNonVersionsLast() {
        List<String> names =
                new ArrayList<>(
                        List.of(
                                "0.6.8",
                                "junk",
                                "0.7.0",
                                "1.0.0",
                                "0.7.0-canary",
                                "0.10.0",
                                ".tmp-1"));
        names.sort(Versions.newestFirst());
        assertEquals(
                List.of("1.0.0", "0.10.0", "0.7.0-canary", "0.7.0", "0.6.8", "junk", ".tmp-1"),
                names);
    }
}
