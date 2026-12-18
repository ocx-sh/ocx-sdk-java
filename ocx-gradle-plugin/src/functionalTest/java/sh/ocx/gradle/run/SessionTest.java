package sh.ocx.gradle.run;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import sh.ocx.gradle.support.FixtureProject;
import sh.ocx.gradle.support.FunctionalSupport;

/** A session that sets a secret name or a name the plugin owns fails the configuration and names the setting. */
@Timeout(1800)
class SessionTest {
    private static String session(String name) {
        return """

        ocx {
            session {
                put(sh.ocx.sdk.PublicEnv.%s, "x")
            }
        }
        """
                .formatted(name);
    }

    private static String refusal(String name) {
        FixtureProject project = FixtureProject.create("kts-basic");
        project.write("build.gradle.kts", project.read("build.gradle.kts") + session(name));
        return FunctionalSupport.runner(project.dir(), Map.of(), List.of("help"))
                .buildAndFail()
                .getOutput();
    }

    @Test
    void reservedNamesAreRefused() {
        String secret = refusal("OCX_ANNOUNCE_TOKEN");
        assertTrue(secret.contains("OCX_ANNOUNCE_TOKEN"), secret);
        assertTrue(secret.contains("secret"), secret);

        String owned = refusal("OCX_PROJECT");
        assertTrue(owned.contains("OCX_PROJECT"), owned);
        assertTrue(owned.contains("plugin"), owned);
    }
}
