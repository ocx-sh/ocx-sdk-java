package sh.ocx.gradle.internal;

import java.io.File;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Transformer;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxExtension;
import sh.ocx.gradle.OcxLauncher;

/**
 * Builds launchers for an extension and remembers the ambient-free view of each provider it returns. Every provider is
 * built from named classes, so the configuration cache can store it, and the ambient {@code OCX_*} variables are read
 * through Gradle's tracked provider.
 */
public final class LauncherFactory {
    private static final Pattern PINNED = Pattern.compile(".+@sha256:[0-9a-f]{64}");
    private static final String PROJECT = "project";
    private static final String PACKAGE = "package";
    private static final String LOCK_NAME = "ocx.lock";

    private static final Map<OcxExtension, LauncherFactory> FACTORIES = new WeakHashMap<>();

    private final ProviderFactory providers;
    private final Provider<Map<String, String>> ambient;
    private final IdentityHashMap<Provider<OcxLauncher>, Provider<OcxLauncher>> views =
            new IdentityHashMap<>();

    LauncherFactory(ProviderFactory providers, Provider<Map<String, String>> ambient) {
        this.providers = providers;
        this.ambient = ambient;
    }

    /**
     * Returns the factory of an extension, creating it on first use. The factory lives with the extension and is shared
     * by nothing else.
     *
     * @param extension the extension
     * @param providers the provider factory of the build, which reads the ambient {@code OCX_*} variables and the host
     * @return its factory
     */
    public static LauncherFactory of(OcxExtension extension, ProviderFactory providers) {
        synchronized (FACTORIES) {
            return FACTORIES.computeIfAbsent(
                    extension,
                    e ->
                            new LauncherFactory(
                                    providers, providers.environmentVariablesPrefixedBy("OCX_")));
        }
    }

    /**
     * Returns the factory of an extension that already has one.
     *
     * @param extension the extension
     * @return its factory
     * @throws IllegalStateException when the extension has created no launcher
     */
    public static LauncherFactory of(OcxExtension extension) {
        synchronized (FACTORIES) {
            LauncherFactory factory = FACTORIES.get(extension);
            if (factory == null) {
                throw new IllegalStateException(
                        "the extension has created no launcher: use ocx.launcherFor(...)");
            }
            return factory;
        }
    }

    /**
     * Project mode: the bindings of {@code ocx.toml}, composed together.
     *
     * @param projectFile the {@code ocx.toml}
     * @param groups the groups; empty means the default group
     * @param bindings the bindings
     * @param hostIndependent whether the host stays out of the key
     * @param session the session values by variable name
     * @return the provider of the launcher
     */
    public Provider<OcxLauncher> project(
            Provider<File> projectFile,
            Provider<List<String>> groups,
            List<String> bindings,
            Provider<Boolean> hostIndependent,
            Provider<Map<String, String>> session) {
        Provider<Place> place = projectFile.zip(groups, new ToPlace());
        return build(place, new Plan(PROJECT, bindings, null), hostIndependent, session);
    }

    /**
     * Ad-hoc mode: one identifier pinned by digest. The shape is checked here, and no process starts.
     *
     * @param identifier the identifier with its {@code @sha256:} digest
     * @param hostIndependent whether the host stays out of the key
     * @param session the session values by variable name
     * @return the provider of the launcher
     * @throws InvalidUserDataException when the identifier does not end in {@code @sha256:} and 64 lowercase hex digits
     */
    public Provider<OcxLauncher> pinned(
            String identifier,
            Provider<Boolean> hostIndependent,
            Provider<Map<String, String>> session) {
        if (!PINNED.matcher(identifier).matches()) {
            throw new InvalidUserDataException(
                    "'"
                            + identifier
                            + "' is not pinned by digest: it must end in @sha256: and 64 lowercase hex"
                            + " characters. Run 'ocx package inspect --resolve "
                            + identifier
                            + "' to read the digest to pin.");
        }
        Provider<Place> place = hostKey(hostIndependent).map(new NoPlace());
        return build(place, new Plan(PACKAGE, List.of(), identifier), hostIndependent, session);
    }

    private Provider<OcxLauncher> build(
            Provider<Place> place,
            Plan plan,
            Provider<Boolean> hostIndependent,
            Provider<Map<String, String>> session) {
        Provider<Placed> placed = place.zip(hostKey(hostIndependent), new ToPlaced());
        Provider<OcxLauncher> launcher =
                placed.zip(ambient.zip(session, new ToEnv()), new Build(plan));
        Provider<OcxLauncher> view = placed.zip(session.map(new SessionOnly()), new Build(plan));
        synchronized (views) {
            views.put(launcher, view);
        }
        return launcher;
    }

    private Provider<String> hostKey(Provider<Boolean> hostIndependent) {
        Provider<String> name = providers.systemProperty("os.name").orElse("");
        Provider<String> arch = providers.systemProperty("os.arch").orElse("");
        return hostIndependent.zip(name.zip(arch, new JoinHost()), new PickHost());
    }

    /**
     * Returns the ambient-free view of a launcher provider this factory created.
     *
     * @param launcher a provider returned by the extension's {@code launcherFor} methods
     * @return the view
     * @throws IllegalArgumentException when the provider is not one the extension created
     */
    public OcxLauncherView viewOf(Provider<OcxLauncher> launcher) {
        Provider<OcxLauncher> view;
        synchronized (views) {
            view = views.get(launcher);
        }
        if (view == null) {
            throw new IllegalArgumentException(
                    "pass ocx.launcherFor(...) itself, not a mapped provider");
        }
        return (OcxLauncherView) view.get();
    }

    private record Plan(String mode, List<String> bindings, @Nullable String identifier) {}

    private record Place(@Nullable File projectFile, List<String> groups) {}

    private record Placed(Place place, String host) {}

    private record Env(Map<String, String> ambient, Map<String, String> session) {}

    private static final class ToPlace implements BiFunction<File, List<String>, Place> {
        @Override
        public Place apply(File projectFile, List<String> groups) {
            return new Place(projectFile.getAbsoluteFile(), groups);
        }
    }

    private static final class NoPlace implements Transformer<Place, String> {
        @Override
        public Place transform(String host) {
            return new Place(null, List.of());
        }
    }

    private static final class JoinHost implements BiFunction<String, String, String> {
        @Override
        public String apply(String name, String arch) {
            return name + "/" + arch;
        }
    }

    private static final class PickHost implements BiFunction<Boolean, String, String> {
        @Override
        public String apply(Boolean hostIndependent, String host) {
            return hostIndependent ? "" : host;
        }
    }

    private static final class ToPlaced implements BiFunction<Place, String, Placed> {
        @Override
        public Placed apply(Place place, String host) {
            return new Placed(place, host);
        }
    }

    private static final class ToEnv
            implements BiFunction<Map<String, String>, Map<String, String>, Env> {
        @Override
        public Env apply(Map<String, String> ambient, Map<String, String> session) {
            return new Env(ambient, session);
        }
    }

    private static final class SessionOnly implements Transformer<Env, Map<String, String>> {
        @Override
        public Env transform(Map<String, String> session) {
            return new Env(Map.of(), session);
        }
    }

    private static final class Build implements BiFunction<Placed, Env, OcxLauncher> {
        private final Plan plan;

        Build(Plan plan) {
            this.plan = plan;
        }

        @Override
        public OcxLauncher apply(Placed placed, Env env) {
            Map<String, String> merged = new LinkedHashMap<>(env.ambient());
            merged.putAll(env.session());
            Map<String, String> settings = new LinkedHashMap<>();
            Map<String, String> transport = new LinkedHashMap<>();
            List<File> snapshot = new ArrayList<>();
            merged.forEach((name, value) -> {
                switch (SettingClasses.classify(name)) {
                    case RESULT -> settings.put(name, value);
                    case TRANSPORT -> transport.put(name, value);
                    case RESULT_FILE -> {
                        if (!value.isEmpty()) {
                            snapshot.add(new File(value));
                        }
                    }
                    case SECRET, OWNED -> {}
                }
            });
            Map<String, String> sessionValues = new LinkedHashMap<>();
            env.session()
                    .forEach((name, value) -> {
                        SettingClasses.Kind kind = SettingClasses.classify(name);
                        if (kind != SettingClasses.Kind.SECRET
                                && kind != SettingClasses.Kind.OWNED) {
                            sessionValues.put(name, value);
                        }
                    });
            File projectFile = placed.place().projectFile();
            List<File> declarations =
                    projectFile == null
                            ? List.of()
                            : List.of(
                                    projectFile, new File(projectFile.getParentFile(), LOCK_NAME));
            return new LauncherImpl(
                    plan.mode(),
                    plan.bindings(),
                    placed.place().groups(),
                    plan.identifier(),
                    declarations,
                    snapshot,
                    placed.host(),
                    settings,
                    transport,
                    projectFile,
                    displayName(plan, projectFile, placed.place().groups()),
                    sessionValues);
        }

        private static String displayName(
                Plan plan, @Nullable File projectFile, List<String> groups) {
            if (projectFile == null) {
                return String.valueOf(plan.identifier());
            }
            String group =
                    groups.isEmpty()
                            ? "group default"
                            : (groups.size() == 1 ? "group " : "groups ")
                                    + String.join(", ", groups);
            return String.join(", ", plan.bindings())
                    + " ("
                    + projectFile.getName()
                    + ", "
                    + group
                    + ")";
        }
    }
}
