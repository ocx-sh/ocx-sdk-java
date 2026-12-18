package sh.ocx.gradle;

import org.gradle.api.provider.Provider;

/** A configuration-time run, shaped like Gradle's {@code ExecOutput}. Each part is its own value source. */
public interface OcxCapture {
    /**
     * The standard output of the tool.
     *
     * @return the content
     */
    Content getStandardOutput();

    /**
     * The standard error of the tool.
     *
     * @return the content
     */
    Content getStandardError();

    /**
     * The result of the run.
     *
     * @return the provider
     */
    Provider<OcxExecResult> getResult();

    /** One captured stream. */
    interface Content {
        /**
         * The content as UTF-8 text.
         *
         * @return the provider
         */
        Provider<String> getAsText();

        /**
         * The content as bytes; each read maps a fresh copy.
         *
         * @return the provider
         */
        Provider<byte[]> getAsBytes();
    }
}
