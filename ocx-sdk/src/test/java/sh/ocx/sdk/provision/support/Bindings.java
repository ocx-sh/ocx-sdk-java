package sh.ocx.sdk.provision.support;

import java.util.Set;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

/**
 * The JUnit tags of the binary tiers and the extension that fails a tagged test with a clear message when the
 * binary variable is missing. The build excludes these tags from the default test task and runs each in its own task.
 */
public final class Bindings {
    /** The tag of the tests that start the tested binary and need no registry. */
    public static final String PROVISION = "provision";

    /** The tag of the tests that run once per binding. */
    public static final String INTEGRATION = "integration";

    /** The tag of the consumer-module tests. */
    public static final String CONSUMER = "consumer";

    /** The tag of the T3 real-binary tests. */
    public static final String REAL_BINARY = "real-binary";

    private Bindings() {}

    /**
     * Fails when one of the tags needs the binary and the variable is unset.
     *
     * @param tags the tags of the running test
     * @param environment the lookup of a variable, null for unset
     * @throws AssertionError with the message that names {@code task test:integration}
     */
    public static void require(Set<String> tags, UnaryOperator<String> environment) {
        boolean needed =
                tags.contains(PROVISION) || tags.contains(INTEGRATION) || tags.contains(CONSUMER);
        if (!needed) {
            return;
        }
        String value = environment.apply(Binaries.ACCEPT_VARIABLE);
        if (value == null || value.isEmpty()) {
            throw new AssertionError(Binaries.missingMessage(Binaries.ACCEPT_VARIABLE));
        }
    }

    /** Applies {@link #require} to every test of a class that carries it through {@code @ExtendWith}. */
    public static final class RequireBinary implements BeforeEachCallback {
        /** Creates the extension; JUnit calls this. */
        public RequireBinary() {}

        @Override
        public void beforeEach(ExtensionContext context) {
            require(context.getTags(), System::getenv);
        }
    }
}
