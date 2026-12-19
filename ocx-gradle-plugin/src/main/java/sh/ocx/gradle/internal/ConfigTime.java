package sh.ocx.gradle.internal;

import java.io.File;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Transformer;
import org.gradle.api.invocation.Gradle;
import org.gradle.api.model.ObjectFactory;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxCapture;
import sh.ocx.gradle.OcxCaptureSpec;
import sh.ocx.gradle.OcxEnvironment;
import sh.ocx.gradle.OcxExecResult;
import sh.ocx.gradle.OcxExtension;
import sh.ocx.gradle.OcxLauncher;

/** The configuration-time features of the extension: {@code capture} and {@code environment}. */
public final class ConfigTime {
    private static final String CAPTURE = "ocx.capture";

    private ConfigTime() {}

    /**
     * Builds a capture: three providers, one value source per part read. The build-wide values (the binary, the
     * download flag, the offline flag and the cache directory) are read here, and the environment of the daemon is not.
     *
     * @param extension the extension
     * @param action the block that fills the spec
     * @return the capture
     * @throws InvalidUserDataException when the block sets no launcher, or no executable can be named
     */
    public static OcxCapture capture(
            OcxExtension extension, Action<? super OcxCaptureSpec> action) {
        LauncherFactory factory = LauncherFactory.of(extension);
        ObjectFactory objects = factory.objects();
        ProviderFactory providers = factory.providers();
        OcxCaptureSpec spec = objects.newInstance(OcxCaptureSpec.class);
        spec.getIgnoreExitValue().convention(false);
        action.execute(spec);
        if (!spec.getLauncher().isPresent()) {
            throw new InvalidUserDataException(
                    CAPTURE + " needs a launcher: set launcher = ocx.launcherFor(...).");
        }
        OcxLauncherView view = factory.viewOf(spec.getLauncher());
        String executable = spec.getExecutable().getOrNull();
        if (executable == null) {
            executable = view.getDefaultExecutable();
        }
        if (executable == null) {
            throw new InvalidUserDataException(
                    CAPTURE
                            + " needs an executable: '"
                            + view.getDisplayName()
                            + "' has more than one binding, so set executable.");
        }
        Gradle gradle = objects.newInstance(BuildFacts.class).gradle();
        String binary = providers.gradleProperty("sh.ocx.binary").getOrNull();
        boolean download =
                Boolean.parseBoolean(providers.gradleProperty("sh.ocx.download").getOrNull());
        boolean offline = gradle.getStartParameter().isOffline();
        String cacheDir = new File(gradle.getGradleUserHomeDir(), "caches/sh.ocx").getPath();
        Settings settings =
                new Settings(spec, view, executable, binary, download, offline, cacheDir);
        return new Capture(
                new CapturedStream(part(providers, settings, CaptureValueSource.Part.STDOUT)),
                new CapturedStream(part(providers, settings, CaptureValueSource.Part.STDERR)),
                part(providers, settings, CaptureValueSource.Part.RESULT).map(new AsResult()));
    }

    private static Provider<Serializable> part(
            ProviderFactory providers, Settings settings, CaptureValueSource.Part part) {
        return providers.of(
                CaptureValueSource.class,
                source ->
                        source.parameters(parameters -> {
                            parameters.getBinary().set(settings.binary());
                            parameters.getCacheDir().set(settings.cacheDir());
                            parameters.getOffline().set(settings.offline());
                            parameters.getDownload().set(settings.download());
                            DownloadSettings.collect(parameters.getDownloadSettings(), providers);
                            parameters.getLauncher().set(settings.view());
                            parameters.getExecutable().set(settings.executable());
                            parameters.getArgs().set(settings.spec().getArgs());
                            parameters.getEnvironment().set(settings.spec().getEnvironment());
                            parameters
                                    .getPassEnvironment()
                                    .set(settings.spec().getPassEnvironment());
                            parameters
                                    .getIgnoreExitValue()
                                    .set(settings.spec().getIgnoreExitValue());
                            parameters.getPart().set(part);
                        }));
    }

    /**
     * Builds the provider of an environment report: one value source, read when the provider is read.
     *
     * @param extension the extension
     * @param launcher a launcher provider the extension created
     * @return the provider of the report
     * @throws IllegalArgumentException when the provider does not hold a launcher of {@code ocx.launcherFor(...)} or
     *     {@code ocx.launcherForPackage(...)}
     */
    public static Provider<OcxEnvironment> environment(
            OcxExtension extension, Provider<OcxLauncher> launcher) {
        LauncherFactory factory = LauncherFactory.of(extension);
        OcxLauncherView view = factory.viewOf(launcher);
        ProviderFactory providers = factory.providers();
        Gradle gradle = factory.objects().newInstance(BuildFacts.class).gradle();
        String binary = providers.gradleProperty("sh.ocx.binary").getOrNull();
        boolean download =
                Boolean.parseBoolean(providers.gradleProperty("sh.ocx.download").getOrNull());
        boolean offline = gradle.getStartParameter().isOffline();
        String cacheDir = new File(gradle.getGradleUserHomeDir(), "caches/sh.ocx").getPath();
        return providers
                .of(
                        EnvironmentValueSource.class,
                        source ->
                                source.parameters(parameters -> {
                                    parameters.getBinary().set(binary);
                                    parameters.getCacheDir().set(cacheDir);
                                    parameters.getOffline().set(offline);
                                    parameters.getDownload().set(download);
                                    DownloadSettings.collect(
                                            parameters.getDownloadSettings(), providers);
                                    parameters.getLauncher().set(view);
                                }))
                .map(new AsEnvironment());
    }

    private record Settings(
            OcxCaptureSpec spec,
            OcxLauncherView view,
            String executable,
            @Nullable String binary,
            boolean download,
            boolean offline,
            String cacheDir) {}

    /** The one service the build needs beyond the factories: the build itself, for its offline flag and user home. */
    public static class BuildFacts {
        private final Gradle gradle;

        /**
         * Creates the holder; Gradle injects the build.
         *
         * @param gradle the build
         */
        @Inject
        public BuildFacts(Gradle gradle) {
            this.gradle = gradle;
        }

        /**
         * Returns the build.
         *
         * @return the build
         */
        public Gradle gradle() {
            return gradle;
        }
    }

    private static final class Capture implements OcxCapture {
        private final CapturedStream standardOutput;
        private final CapturedStream standardError;
        private final Provider<OcxExecResult> result;

        Capture(
                CapturedStream standardOutput,
                CapturedStream standardError,
                Provider<OcxExecResult> result) {
            this.standardOutput = standardOutput;
            this.standardError = standardError;
            this.result = result;
        }

        @Override
        public OcxCapture.Content getStandardOutput() {
            return standardOutput;
        }

        @Override
        public OcxCapture.Content getStandardError() {
            return standardError;
        }

        @Override
        public Provider<OcxExecResult> getResult() {
            return result;
        }
    }

    private static final class CapturedStream implements OcxCapture.Content {
        private final Provider<Serializable> value;

        CapturedStream(Provider<Serializable> value) {
            this.value = value;
        }

        @Override
        public Provider<String> getAsText() {
            return value.map(new AsText());
        }

        @Override
        public Provider<byte[]> getAsBytes() {
            return value.map(new AsBytes());
        }
    }

    private static final class AsText implements Transformer<String, Serializable> {
        @Override
        public String transform(Serializable value) {
            return new String(((CapturedBytes) value).copy(), StandardCharsets.UTF_8);
        }
    }

    private static final class AsBytes implements Transformer<byte[], Serializable> {
        @Override
        public byte[] transform(Serializable value) {
            return ((CapturedBytes) value).copy();
        }
    }

    private static final class AsResult implements Transformer<OcxExecResult, Serializable> {
        @Override
        public OcxExecResult transform(Serializable value) {
            return (ExecResultValue) value;
        }
    }

    private static final class AsEnvironment
            implements Transformer<OcxEnvironment, EnvironmentValue> {
        @Override
        public OcxEnvironment transform(EnvironmentValue value) {
            return value;
        }
    }
}
