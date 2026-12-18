import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.List;
import sh.ocx.sdk.AboutArgs;
import sh.ocx.sdk.CleanArgs;
import sh.ocx.sdk.ConfigUpdateArgs;
import sh.ocx.sdk.DirenvInitArgs;
import sh.ocx.sdk.ExecArgs;
import sh.ocx.sdk.GlobalOptions;
import sh.ocx.sdk.ImportArgs;
import sh.ocx.sdk.Limits;
import sh.ocx.sdk.Ocx;
import sh.ocx.sdk.OcxException;
import sh.ocx.sdk.OcxFailedException;
import sh.ocx.sdk.Outcome;
import sh.ocx.sdk.PackageInstallArgs;
import sh.ocx.sdk.Raw;
import sh.ocx.sdk.Secret;
import sh.ocx.sdk.Stdio;
import sh.ocx.sdk.Streamed;
import sh.ocx.sdk.VersionArgs;
import sh.ocx.sdk.types.About;
import sh.ocx.sdk.types.Clean;
import sh.ocx.sdk.types.ConfigUpdateData;
import sh.ocx.sdk.types.ErrorBody;
import sh.ocx.sdk.types.ErrorCategory;
import sh.ocx.sdk.types.ErrorDetail;
import sh.ocx.sdk.types.ExitCode;
import sh.ocx.sdk.types.ImportReport;
import sh.ocx.sdk.types.InstallEntry;
import sh.ocx.sdk.types.Installs;
import sh.ocx.sdk.types.Platform;

/**
 * The Java 17 caller corpus of the additive proof: it builds arguments, calls every kind of command shape, reads
 * report getters and catches the failure. Nothing here runs a binary; the compile is the check.
 */
public final class Java17Caller {
    private Java17Caller() {}

    /** Builds a client with every kind of client setting. */
    public static Ocx client(Path binary) {
        return Ocx.of(binary)
                .withGlobals(new GlobalOptions().withOffline(true).withJobs(2))
                .withLimits(Limits.defaults().withMaxStdout(8L * 1024 * 1024))
                .withEnv("OCX_NO_VERIFY", "1")
                .withSecretEnv("TOKEN", "value");
    }

    /** A typed report from a no-argument overload, read through getters. */
    public static String aboutVersion(Ocx ocx) {
        About about = ocx.about();
        StringBuilder out = new StringBuilder(about.getVersion());
        for (Platform platform : about.getPlatforms()) {
            out.append(' ').append(platform.getOs()).append('/').append(platform.getArchitecture());
        }
        String shell = about.getShell();
        return shell == null ? out.toString() : out + " " + shell;
    }

    /** A typed report from a command with arguments: required ones in the constructor, optional ones in setters. */
    public static int installCount(Ocx ocx, List<String> packages) {
        Installs installs =
                ocx.packageInstall(
                        new PackageInstallArgs(packages).withSelect(true).withPlatform("any"));
        int withPath = 0;
        for (InstallEntry entry : installs.getItems()) {
            if (entry.getPath() != null) {
                withPath++;
            }
        }
        return withPath;
    }

    /** A dry-run clean: a command with only optional arguments, and the report it returns. */
    public static int cleanCount(Ocx ocx) {
        Clean clean = ocx.clean(new CleanArgs().withDryRun(true));
        return clean.getItems().size();
    }

    /** An import: its one required argument, the input file, goes in the constructor. */
    public static int importCount(Ocx ocx, Path input) {
        ImportReport report = ocx.importCommand(new ImportArgs(input));
        return report.getItems().size();
    }

    /** A command whose report arrives with a success or a failure exit. */
    public static boolean updateSucceeded(Ocx ocx) {
        Outcome<ConfigUpdateData> outcome =
                ocx.configUpdate(new ConfigUpdateArgs().withCheck(true));
        ConfigUpdateData report = outcome.getReport();
        return outcome.isSuccess() && report.getStatus().isKnown() && !report.getDrift();
    }

    /** A command that prints no report, and a raw one. */
    public static String rawVersion(Ocx ocx) {
        ocx.direnvInit(new DirenvInitArgs().withForce(true));
        Raw raw = ocx.version(new VersionArgs().withVerbose(true));
        return raw.getExitCode().getValue() + ":" + raw.getStdoutText() + raw.getCommand();
    }

    /** A child run that streams into the caller's streams. */
    public static long streamed(Ocx ocx) {
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        ByteArrayOutputStream stderr = new ByteArrayOutputStream();
        Streamed run =
                ocx.exec(
                        new ExecArgs(List.of("echo", "hi")).withClean(true),
                        new Stdio(stdout, stderr));
        ExitCode exit = run.getExitCode();
        return exit.getValue() + stdout.size() + stderr.size();
    }

    /** A secret on stdin and the failure of a command, branched on the exit code and the detail, never the text. */
    public static String failure(Ocx ocx) {
        Secret token = Secret.of("token");
        if (token.toString().isEmpty()) {
            return "";
        }
        try {
            ocx.about(new AboutArgs());
            return "ok";
        } catch (OcxFailedException e) {
            ErrorBody body = e.getDocument().getError();
            ErrorCategory category = e.getCategory();
            ErrorDetail detail = e.getDetail();
            boolean retry = e.isRetryable() || body.getRetryable();
            if (ErrorCategory.NOT_FOUND.equals(category)) {
                return "missing";
            }
            return detail == null ? category.getValue() : detail.getValue() + retry;
        } catch (OcxException e) {
            return e.getCommand() == null ? "other" : e.getCommand();
        }
    }
}
