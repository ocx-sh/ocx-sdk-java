package sh.ocx.gradle.internal;

import java.io.File;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.invocation.Gradle;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.services.BuildServiceRegistration;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxService;

/** Registers the shared service and fails when two classloaders hold the plugin. */
public final class ServiceRegistration {
    private ServiceRegistration() {}

    /**
     * Registers the service once per build from build-wide parameters. The parameters are set inline and never
     * changed afterwards.
     *
     * @param project the project the plugin is applied to
     */
    public static void register(Project project) {
        Gradle gradle = project.getGradle();
        guard(gradle.getSharedServices().getRegistrations().findByName(OcxService.NAME));
        ProviderFactory providers = project.getProviders();
        boolean offline = gradle.getStartParameter().isOffline();
        File cacheDir = new File(gradle.getGradleUserHomeDir(), "caches/sh.ocx");
        gradle.getSharedServices()
                .registerIfAbsent(
                        OcxService.NAME,
                        OcxService.class,
                        spec -> {
                            OcxService.Parameters parameters = spec.getParameters();
                            parameters.getBinary().set(providers.gradleProperty("sh.ocx.binary"));
                            parameters
                                    .getDownload()
                                    .set(
                                            providers
                                                    .gradleProperty("sh.ocx.download")
                                                    .map(Boolean::parseBoolean));
                            DownloadSettings.collect(parameters.getDownloadSettings(), providers);
                            parameters.getOffline().set(offline);
                            parameters.getCacheDir().set(cacheDir);
                        });
    }

    /**
     * Fails when an existing registration was made by another classloader's copy of the plugin.
     *
     * @param existing the registration found under the service name, or {@code null}
     * @throws GradleException when its parameters are not of this classloader's type
     */
    public static void guard(@Nullable BuildServiceRegistration<?, ?> existing) {
        if (existing != null && !(existing.getParameters() instanceof OcxService.Parameters)) {
            throw new GradleException(
                    "sh.ocx is loaded by more than one classloader. "
                            + "Declare it once in the root project: plugins { id(\"sh.ocx\") version \"…\" }");
        }
    }
}
