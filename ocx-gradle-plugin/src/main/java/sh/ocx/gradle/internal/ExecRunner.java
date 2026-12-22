package sh.ocx.gradle.internal;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import org.gradle.api.BuildCancelledException;
import org.jspecify.annotations.Nullable;
import sh.ocx.gradle.OcxCommandException;
import sh.ocx.gradle.OcxToolException;
import sh.ocx.sdk.CancelToken;
import sh.ocx.sdk.ColorChoice;
import sh.ocx.sdk.EnvName;
import sh.ocx.sdk.EnvPattern;
import sh.ocx.sdk.ExecArgs;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.LazyModeChoice;
import sh.ocx.sdk.LogLevelChoice;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxBinaryNotFoundException;
import sh.ocx.sdk.OcxCancelledException;
import sh.ocx.sdk.OcxContractMismatchException;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxExitedException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.OcxSpawnException;
import sh.ocx.sdk.OcxUnsupportedException;
import sh.ocx.sdk.PackageExecArgs;
import sh.ocx.sdk.PublicEnv;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.Stdio;
import sh.ocx.sdk.Streamed;
import sh.ocx.sdk.provision.OcxProvisionException;
import sh.ocx.sdk.provision.Rejection;
import sh.ocx.sdk.session.Session;
import sh.ocx.sdk.types.ErrorCategory;
import sh.ocx.sdk.types.ErrorDetail;
import sh.ocx.sdk.types.ErrorDocument;
import sh.ocx.sdk.types.ExitCode;

/**
 * Builds the argv and the environment of a tool run and classifies its failure. A streamed run starts the child in
 * the working directory of its spec. {@code --project} is passed explicitly, so that directory never changes which
 * {@code ocx.toml} is used.
 */
public final class ExecRunner {
    private static final String OCX_PROJECT = "OCX_PROJECT";
    private static final String OCX_NO_PROJECT = "OCX_NO_PROJECT";
    private static final String OCX_BINARY_PIN = "OCX_BINARY_PIN";
    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static final String CAPTURE_TASK = "ocx.capture";
    private static final String EXEC_TASK = "ocx.exec";

    private ExecRunner() {}

    /**
     * What a run needs from the build and not from the launcher.
     *
     * @param offline whether Gradle runs with {@code --offline}
     * @param taskPath the path of the task, shown in a failure message
     * @param daemonPath the {@code PATH} of the Gradle daemon, read through a Gradle provider; null when the caller
     *     has none, which a {@code passEnvironment("PATH")} refuses
     * @param binarySource where the binary came from, shown in a version refusal; null when unknown
     */
    public record Context(
            boolean offline,
            String taskPath,
            @Nullable String daemonPath,
            @Nullable String binarySource) {}

    /**
     * The calls of the entry points that carry no context: not offline, no daemon {@code PATH}, no binary source.
     *
     * @param taskPath the path shown in a failure message
     * @return the context
     */
    static Context bare(String taskPath) {
        return new Context(false, taskPath, null, null);
    }

    /**
     * Runs the tool with both streams buffered, through {@code exec} or {@code package exec}. {@code capture} uses it.
     * The tool runs in the project directory of the launcher, never in the directory of the Gradle daemon. The call
     * knows neither Gradle's offline flag nor the daemon {@code PATH}; use the overload with a
     * {@link Context} when a build needs either.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param inputs the executable, arguments and variables
     * @return the streams and the exit value
     */
    public static BufferedRun buffered(Ocx client, OcxLauncherView launcher, ExecInputs inputs) {
        return buffered(client, launcher, inputs, bare(CAPTURE_TASK));
    }

    /**
     * Runs the tool with both streams buffered.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param inputs the executable, arguments and variables
     * @param context what the build adds
     * @return the streams and the exit value
     */
    public static BufferedRun buffered(
            Ocx client, OcxLauncherView launcher, ExecInputs inputs, Context context) {
        Call call = call(launcher, inputs, context.offline(), WINDOWS, context.daemonPath());
        Ocx child = childClient(client, launcher, inputs.getEnvironment());
        File projectDir = launcher.getProjectDir();
        if (projectDir != null) {
            child = child.withWorkingDir(projectDir.toPath());
        }
        try {
            Raw done = call.run(child);
            return new BufferedRun(
                    done.getStdout(), done.getStderr(), (int) done.getExitCode().getValue());
        } catch (RuntimeException failure) {
            throw classify(
                    failure,
                    launcher.getDisplayName(),
                    context.taskPath(),
                    context.offline(),
                    context.binarySource(),
                    subjectOf(launcher, inputs.getExecutable()));
        }
    }

    private static HintTable.Subject subjectOf(OcxLauncherView launcher, String executable) {
        return new HintTable.Subject(
                executable,
                launcher.getBindings(),
                launcher.getGroups(),
                "package".equals(launcher.getMode()));
    }

    /**
     * Runs the tool and streams its output to the streams of the spec. The service uses it. The call knows neither
     * Gradle's offline flag nor the daemon {@code PATH}; use the overload with a {@link Context} when a build needs
     * either.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param spec the settings of the run
     * @param token the token that cancels the child
     * @return the result
     */
    public static ExecResultValue streamed(
            Ocx client, OcxLauncherView launcher, DefaultExecSpec spec, CancelToken token) {
        return streamed(client, launcher, spec, token, bare(EXEC_TASK));
    }

    /**
     * Runs the tool and streams its output to the streams of the spec.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param spec the settings of the run
     * @param token the token that cancels the child
     * @param context what the build adds
     * @return the result
     * @throws OcxToolException when the tool exits non-zero and the spec does not ignore the exit value
     * @throws OcxCommandException when {@code ocx} itself fails
     * @throws BuildCancelledException when the token ended the call
     */
    public static ExecResultValue streamed(
            Ocx client,
            OcxLauncherView launcher,
            DefaultExecSpec spec,
            CancelToken token,
            Context context) {
        return streamed(client, launcher, spec, token, context, line -> {});
    }

    /**
     * Runs the tool and streams its output to the streams of the spec, and tells {@code log} the argv of the call
     * before it starts.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param spec the settings of the run
     * @param token the token that cancels the child
     * @param context what the build adds
     * @param log takes the global options and the arguments of the call, joined by one space
     * @return the result
     * @throws OcxToolException when the tool exits non-zero and the spec does not ignore the exit value
     * @throws OcxCommandException when {@code ocx} itself fails
     * @throws BuildCancelledException when the token ended the call
     */
    public static ExecResultValue streamed(
            Ocx client,
            OcxLauncherView launcher,
            DefaultExecSpec spec,
            CancelToken token,
            Context context,
            Consumer<String> log) {
        ExecInputs inputs =
                new ExecInputs(
                        spec.getExecutable(),
                        spec.getArgs(),
                        spec.getEnvironment(),
                        spec.getPassEnvironment());
        Call call = call(launcher, inputs, context.offline(), WINDOWS, context.daemonPath());
        Ocx child =
                childClient(client, launcher, inputs.getEnvironment())
                        .withCancel(token)
                        .withWorkingDir(spec.getWorkingDir().toPath());
        log.accept(call.render());
        Stdio stdio = new Stdio(spec.getStandardOutput(), spec.getErrorOutput());
        int exit;
        try {
            Streamed done = call.run(child, stdio.withStdin(spec.getStandardInput()));
            exit = (int) done.getExitCode().getValue();
        } catch (RuntimeException failure) {
            if (failure instanceof OcxSpawnException && !spec.getWorkingDir().isDirectory()) {
                throw setup(
                        failure,
                        launcher.getDisplayName(),
                        context.taskPath(),
                        "the working directory does not exist",
                        "The working directory '"
                                + spec.getWorkingDir()
                                + "' is not a directory. Create it or set the workingDir property.");
            }
            throw classify(
                    failure,
                    launcher.getDisplayName(),
                    context.taskPath(),
                    context.offline(),
                    context.binarySource(),
                    subjectOf(launcher, inputs.getExecutable()));
        }
        if (exit != 0 && !spec.isIgnoreExitValue()) {
            throw new OcxToolException(
                    "Tool '"
                            + launcher.getDisplayName()
                            + "' (via "
                            + call.commandText()
                            + ") finished with non-zero exit value "
                            + exit
                            + ".",
                    exit,
                    inputs.getExecutable(),
                    launcher.getDisplayName());
        }
        return new ExecResultValue(exit);
    }

    /** The planned call: the global options and exactly one of the two argument objects. */
    record Call(
            GlobalOptions globals,
            @Nullable ExecArgs projectArgs,
            @Nullable PackageExecArgs packageArgs) {
        /**
         * The rendering of the call as the log shows it, as ADR 0001 C-132 defines it.
         *
         * @return the globals and the arguments joined by one space
         */
        String render() {
            return globals + " " + (projectArgs != null ? projectArgs : packageArgs);
        }

        String commandText() {
            return projectArgs != null ? "ocx exec" : "ocx package exec";
        }

        Raw run(Ocx client) {
            Ocx configured = client.withGlobals(globals);
            return projectArgs != null
                    ? configured.exec(projectArgs)
                    : configured.packageExec(requirePackage());
        }

        Streamed run(Ocx client, Stdio stdio) {
            Ocx configured = client.withGlobals(globals);
            return projectArgs != null
                    ? configured.exec(projectArgs, stdio)
                    : configured.packageExec(requirePackage(), stdio);
        }

        private PackageExecArgs requirePackage() {
            if (packageArgs == null) {
                throw new IllegalStateException("a call holds one argument object");
            }
            return packageArgs;
        }
    }

    /**
     * Plans a call: the global options and the {@code exec} or {@code package exec} arguments of C-310. The
     * {@code --env} tokens come in a fixed order: the keys of {@code environment}, then the passed names other than
     * {@code PATH}, then the Windows base names not already present, then {@code PATH:list:<path separator>=<daemon PATH>}
     * when {@code PATH} is passed.
     *
     * @param launcher the ambient-free view of the launcher
     * @param inputs the executable, arguments and variables
     * @param offline whether Gradle runs with {@code --offline}
     * @param windows whether the daemon runs on Windows
     * @param daemonPath the {@code PATH} of the daemon, or null
     * @return the call
     * @throws IllegalArgumentException when a variable name breaks {@link EnvRules}
     * @throws IllegalStateException when {@code PATH} is passed and no daemon {@code PATH} is known
     */
    static Call call(
            OcxLauncherView launcher,
            ExecInputs inputs,
            boolean offline,
            boolean windows,
            @Nullable String daemonPath) {
        List<String> env = envTokens(inputs, windows, daemonPath);
        List<String> command = new ArrayList<>();
        command.add(inputs.getExecutable());
        command.addAll(inputs.getArgs());
        GlobalOptions globals =
                new GlobalOptions().withLogLevel(LogLevelChoice.WARN).withColor(ColorChoice.NEVER);
        if (offline) {
            globals = globals.withOffline(true);
        }
        if ("package".equals(launcher.getMode())) {
            String identifier = launcher.getIdentifier();
            if (identifier == null) {
                throw new IllegalStateException("a package launcher has no identifier");
            }
            PackageExecArgs args =
                    new PackageExecArgs(List.of(identifier), command)
                            .withClean(true)
                            .withEnv(env)
                            .withLazyMode(LazyModeChoice.NEVER);
            return new Call(globals, null, args);
        }
        java.io.File projectFile = launcher.getProjectFile();
        if (projectFile == null) {
            throw new IllegalStateException("a project launcher has no project file");
        }
        globals = globals.withProject(projectFile.toPath());
        ExecArgs args =
                new ExecArgs(command)
                        .withGroups(launcher.getGroups())
                        .withClean(true)
                        .withEnv(env)
                        .withLazyMode(LazyModeChoice.NEVER)
                        .withPinned(true)
                        .withConsent(false)
                        .withNames(launcher.getBindings());
        return new Call(globals, args, null);
    }

    private static List<String> envTokens(
            ExecInputs inputs, boolean windows, @Nullable String daemonPath) {
        Set<String> present = new TreeSet<>();
        List<String> tokens = new ArrayList<>();
        for (String name : inputs.getEnvironment().keySet()) {
            EnvRules.checkEnvironmentName(name, windows);
            present.add(SettingClasses.foldCase(name, windows));
            tokens.add(name);
        }
        boolean passPath = false;
        for (String name : inputs.getPassEnvironment()) {
            EnvRules.checkPassName(name, windows);
            if (EnvRules.isPath(name, windows)) {
                passPath = true;
            } else if (present.add(SettingClasses.foldCase(name, windows))) {
                tokens.add(name);
            }
        }
        if (windows) {
            for (String name : new TreeSet<>(EnvRules.windowsBase())) {
                if (present.add(SettingClasses.foldCase(name, windows))) {
                    tokens.add(name);
                }
            }
        }
        if (passPath) {
            if (daemonPath == null) {
                throw new IllegalStateException(
                        "passEnvironment(\"PATH\") needs the PATH of the Gradle daemon, and this call has none");
            }
            // The default separator of a list is a space, so the path separator is named.
            tokens.add("PATH:list:" + (windows ? ";" : ":") + "=" + daemonPath);
        }
        return tokens;
    }

    /**
     * Derives the client of one child: the session values through {@link Session}, then the task's own variables, then
     * the removal of {@code OCX_PROJECT} and {@code OCX_NO_PROJECT}. A secret and an owned name in the session are
     * dropped, because {@code ocx} or the library owns them.
     *
     * @param client the client of the binary
     * @param launcher the ambient-free view of the launcher
     * @param environment the variables the task sets
     * @return the client for the child
     * @throws IllegalArgumentException when a session name is unknown to the library
     */
    static Ocx childClient(Ocx client, OcxLauncherView launcher, Map<String, String> environment) {
        Ocx child = withSession(client, launcher.getSessionValues());
        for (Map.Entry<String, String> variable : environment.entrySet()) {
            EnvRules.checkEnvironmentName(variable.getKey());
            child = child.withEnv(variable.getKey(), variable.getValue());
        }
        return child.withoutEnv(OCX_PROJECT).withoutEnv(OCX_NO_PROJECT);
    }

    /**
     * Applies session values to a client, in the order they were set. A secret and an owned name are dropped, because
     * {@code ocx} or the library owns them. The lifecycle commands and the tool runs use it alike.
     *
     * @param client the client of the binary
     * @param values the session values by variable name
     * @return the client with the values set
     * @throws IllegalArgumentException when a name is unknown to the library
     */
    static Ocx withSession(Ocx client, Map<String, String> values) {
        Session session = Session.empty();
        for (Map.Entry<String, String> value : values.entrySet()) {
            String name = value.getKey();
            if (PublicEnv.isSecret(name) || isOwned(name)) {
                continue;
            }
            session = session.withVar(SessionNames.lookup(name), value.getValue());
        }
        return session.applyTo(client);
    }

    /**
     * Whether the generated public environment manifest lists a name, a filled pattern name included.
     *
     * @param name the variable name
     * @return true when this SDK knows the name
     */
    static boolean isListed(String name) {
        return SessionNames.find(name) != null;
    }

    private static boolean isOwned(String name) {
        return name.equals(OCX_PROJECT)
                || name.equals(OCX_NO_PROJECT)
                || name.equals(OCX_BINARY_PIN);
    }

    /** The generated names by their text, read once from the public environment manifest. */
    private static final class SessionNames {
        private static final Map<String, EnvName> BY_NAME = new HashMap<>();
        private static final List<EnvPattern> PATTERNS = new ArrayList<>();

        static {
            for (Field field : PublicEnv.class.getFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    Object value = field.get(null);
                    if (value instanceof EnvName name) {
                        BY_NAME.put(name.getName(), name);
                    } else if (value instanceof EnvPattern pattern) {
                        PATTERNS.add(pattern);
                    }
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("cannot read " + field.getName(), e);
                }
            }
        }

        static EnvName lookup(String name) {
            EnvName known = find(name);
            if (known != null) {
                return known;
            }
            throw new IllegalArgumentException(
                    "session variable '"
                            + name
                            + "' is not a name of the ocx environment manifest");
        }

        static @Nullable EnvName find(String name) {
            EnvName known = BY_NAME.get(name);
            if (known != null) {
                return known;
            }
            for (EnvPattern pattern : PATTERNS) {
                String text = pattern.getPattern();
                int open = text.indexOf('{');
                int close = open < 0 ? -1 : text.indexOf('}', open);
                if (open < 0 || close < 0) {
                    continue;
                }
                String head = text.substring(0, open);
                String tail = text.substring(close + 1);
                if (name.length() > head.length() + tail.length()
                        && name.startsWith(head)
                        && name.endsWith(tail)) {
                    return pattern.fill(
                            name.substring(head.length(), name.length() - tail.length()));
                }
            }
            return null;
        }
    }

    /**
     * Maps a failure of a run to the exception a build shows. It branches on the exception type, the exit code, the
     * category and the detail slug, never on a message (SDK-ERR-01). A failure it does not know is returned as it is.
     *
     * @param failure what the library threw
     * @param display the display name of the launcher
     * @param taskPath the path of the task
     * @param offline whether Gradle runs with {@code --offline}
     * @param source where the binary came from, or null
     * @return the exception to throw
     */
    public static RuntimeException classify(
            RuntimeException failure,
            String display,
            String taskPath,
            boolean offline,
            @Nullable String source) {
        return classify(failure, display, taskPath, offline, source, HintTable.Subject.NONE);
    }

    /**
     * Maps a failure of the download of {@code ocx}. A downloaded binary that fails acceptance is blamed on
     * {@code sh.ocx.download}, the knob that chose it, never on a pin nobody set.
     *
     * @param failure what the library threw
     * @param display the display name of the launcher
     * @param taskPath the path of the task
     * @param offline whether Gradle runs with {@code --offline}
     * @return the exception to throw
     */
    public static RuntimeException classifyDownload(
            RuntimeException failure, String display, String taskPath, boolean offline) {
        return classify(failure, display, taskPath, offline, "sh.ocx.download");
    }

    /**
     * Maps a failure of a run as {@link #classify(RuntimeException, String, String, boolean, String)} does, and lets
     * the hint name the executable, the bindings and the groups of the run.
     *
     * @param failure what the library threw
     * @param display the display name of the launcher
     * @param taskPath the path of the task
     * @param offline whether Gradle runs with {@code --offline}
     * @param source where the binary came from, or null
     * @param subject what the hint may name
     * @return the exception to throw
     */
    public static RuntimeException classify(
            RuntimeException failure,
            String display,
            String taskPath,
            boolean offline,
            @Nullable String source,
            HintTable.Subject subject) {
        if (failure instanceof OcxCancelledException) {
            return new BuildCancelledException(
                    "The ocx tool '" + display + "' was cancelled.", failure);
        }
        if (failure instanceof OcxFailedException failed) {
            return failed(failed, display, taskPath, offline, subject);
        }
        if (failure instanceof OcxExitedException exited) {
            return exited(exited, display, taskPath, offline, subject);
        }
        if (failure instanceof OcxContractMismatchException mismatch) {
            return setup(
                    failure,
                    display,
                    taskPath,
                    "the ocx contract does not match",
                    "The ocx from "
                            + named(source)
                            + " speaks "
                            + mismatch.getSubject()
                            + " v"
                            + mismatch.getFound()
                            + "; this plugin needs v"
                            + mismatch.getExpected()
                            + ". Install the ocx release the plugin's compatibility table names, or set"
                            + " sh.ocx.binary.");
        }
        if (failure instanceof OcxUnsupportedException old) {
            return setup(
                    failure,
                    display,
                    taskPath,
                    "the ocx is too old",
                    "The ocx from "
                            + named(source)
                            + " is "
                            + old.getFound()
                            + ", older than "
                            + old.getMinimum()
                            + ". Install a newer ocx, or set sh.ocx.binary.");
        }
        if (failure instanceof OcxBinaryNotFoundException) {
            return noBinary(failure, display, taskPath, offline);
        }
        if (failure instanceof OcxProvisionException provision) {
            RuntimeException refused =
                    refusal(
                            provision,
                            display,
                            taskPath,
                            offline,
                            source == null ? "sh.ocx.binary or OCX_BINARY_PIN" : source,
                            null);
            if (refused != null) {
                return refused;
            }
            if (provision.getKind() == OcxProvisionException.Kind.NOT_FOUND) {
                return noBinary(provision, display, taskPath, offline);
            }
            return provisionFailure(provision, display, taskPath);
        }
        if (failure instanceof OcxException other) {
            return new OcxCommandException(
                    "Could not run ocx tool '"
                            + display
                            + "' for task '"
                            + taskPath
                            + "': "
                            + other.getClass().getSimpleName()
                            + ".\n"
                            + HintTable.hint(null, -1, "", offline),
                    other,
                    other.getCommand(),
                    -1,
                    null,
                    null,
                    other.isRetryable());
        }
        return failure;
    }

    private static OcxCommandException noBinary(
            RuntimeException failure, String display, String taskPath, boolean offline) {
        return setup(
                failure,
                display,
                taskPath,
                "no ocx binary was found",
                offline
                        ? "Gradle is offline and no ocx is installed. Run ./gradlew ocxProvision online once."
                        : "No ocx found. Install ocx 0.7, set sh.ocx.binary, or set sh.ocx.download=true.");
    }

    /**
     * Maps a discovery failure that a binary caused: a version or contract refusal the library carries, or a binary
     * that was pinned or found and cannot be used. It decides on the type and the reason of the failure, never on a
     * message. Both the service and {@link #classify} use it.
     *
     * @param failure the failure of discovery
     * @param display the display name of the launcher
     * @param taskPath the path of the task
     * @param offline whether Gradle runs with {@code --offline}
     * @param label the knob that chose the binary, named in a message
     * @param cache the cache directory of discovery, or null; a refused binary under it is named as the cache
     * @return the exception to throw, or null when the failure is no refusal of a binary
     */
    public static @Nullable RuntimeException refusal(
            OcxProvisionException failure,
            String display,
            String taskPath,
            boolean offline,
            String label,
            @Nullable Path cache) {
        OcxException typed = failure.getCause() instanceof OcxException own ? own : null;
        String from = label;
        if (!isRefusal(typed)) {
            typed = null;
            for (Rejection rejection : failure.getRejected()) {
                OcxException cause = rejection.getCause();
                if (isRefusal(cause)) {
                    typed = cause;
                    from =
                            cache != null && rejection.getPath().startsWith(cache)
                                    ? "the ocx cache"
                                    : "PATH";
                    break;
                }
            }
        }
        if (typed != null) {
            return classify(typed, display, taskPath, offline, from);
        }
        return switch (failure.getKind()) {
            case PIN_REJECTED, INCOMPATIBLE ->
                    setup(
                            failure,
                            display,
                            taskPath,
                            "the ocx binary from " + label + " cannot be used",
                            "Check the path "
                                    + failure.getPath()
                                    + ", or unset "
                                    + label
                                    + " to let ocx be found elsewhere.");
            default -> null;
        };
    }

    private static boolean isRefusal(@Nullable OcxException cause) {
        return cause instanceof OcxContractMismatchException
                || cause instanceof OcxUnsupportedException;
    }

    private static String named(@Nullable String source) {
        return source == null ? "the ocx binary" : source;
    }

    private static OcxCommandException failed(
            OcxFailedException failure,
            String display,
            String taskPath,
            boolean offline,
            HintTable.Subject subject) {
        int exit = (int) failure.getExitCode().getValue();
        ErrorDetail detail = failure.getDetail();
        String slug = detail == null ? null : detail.getValue();
        String category = failure.getCategory().getValue();
        String hint = HintTable.hint(slug, exit, category, offline, subject);
        return new OcxCommandException(
                HintTable.message(
                        display,
                        taskPath,
                        slug,
                        exit,
                        category,
                        hint,
                        shown(failure.getDocument())),
                failure,
                failure.getCommand(),
                exit,
                slug,
                category,
                failure.isRetryable());
    }

    private static OcxCommandException exited(
            OcxExitedException failure,
            String display,
            String taskPath,
            boolean offline,
            HintTable.Subject subject) {
        Integer status = failure.getStatus();
        int exit = status == null ? -1 : status;
        ErrorCategory known = status == null ? null : ExitCode.of(status).getCategory();
        String category = known == null ? "unknown" : known.getValue();
        String hint = HintTable.hint(null, exit, category, offline, subject);
        String stderr = new String(failure.getStderr(), StandardCharsets.UTF_8).strip();
        return new OcxCommandException(
                HintTable.message(display, taskPath, null, exit, category, hint, stderr),
                failure,
                failure.getCommand(),
                exit,
                null,
                category,
                failure.isRetryable());
    }

    // The message of the error document is shown to the reader and never read for a decision.
    private static String shown(ErrorDocument document) {
        return document.getError().getMessage();
    }

    private static OcxCommandException provisionFailure(
            OcxProvisionException failure, String display, String taskPath) {
        String hint =
                switch (failure.getKind()) {
                    case CHECKSUM_MISMATCH ->
                            "The downloaded ocx does not match its manifest sha256; nothing was installed.";
                    case PROXY_AUTH ->
                            "The proxy refused the ocx download. Set systemProp.https.proxyUser and proxyPassword,"
                                    + " use OCX_INSTALL_MIRROR_URL, or install ocx and set sh.ocx.binary.";
                    default ->
                            "The ocx download failed. Install ocx and set sh.ocx.binary, or fix the network and run"
                                    + " ./gradlew ocxProvision again.";
                };
        return setup(
                failure,
                display,
                taskPath,
                "the ocx download failed ("
                        + failure.getKind().name().toLowerCase(Locale.ROOT)
                        + ")",
                hint);
    }

    private static OcxCommandException setup(
            RuntimeException cause, String display, String taskPath, String what, String hint) {
        return new OcxCommandException(
                "Could not run ocx tool '"
                        + display
                        + "' for task '"
                        + taskPath
                        + "': "
                        + what
                        + ".\n"
                        + hint,
                cause,
                null,
                -1,
                null,
                null,
                false);
    }
}
