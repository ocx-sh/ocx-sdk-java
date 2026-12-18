import groovy.transform.CompileStatic
import sh.ocx.sdk.AboutArgs
import sh.ocx.sdk.ConfigUpdateArgs
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.types.About
import sh.ocx.sdk.types.EntrySource
import sh.ocx.sdk.types.ErrorCategory

/**
 * The Groovy caller corpus of the additive proof. It is statically compiled: dynamic Groovy resolves members at run
 * time, so it would compile against a getter a later contract removed.
 */
@CompileStatic
class GroovyCaller {
    /** A switch over an open enum, with the default arm. */
    static String describe(ErrorCategory category) {
        switch (category.value) {
            case 'not_found': return 'missing'
            case 'temp_fail': return 'again later'
            default: return category.known ? "known ${category.value}" : "unknown ${category.value}"
        }
    }

    /** A switch over an open union by class, with the default arm. */
    static String describe(EntrySource source) {
        switch (source) {
            case EntrySource.Package: return 'package'
            case EntrySource.Patch: return "patch ${(source as EntrySource.Patch).rule}"
            default: return "other ${source.type}"
        }
    }

    /** Property syntax on getters, a typed report and an `Args` with setters. */
    static String aboutText(Ocx ocx) {
        About about = ocx.about(new AboutArgs())
        return "${about.version} ${about.platforms.size()} ${about.shell}"
    }

    static int installCount(Ocx ocx, List<String> packages) {
        return ocx.packageInstall(new PackageInstallArgs(packages).withSelect(true)).items.size()
    }

    /** The failure of a command, branched on the category and the detail. */
    static String failure(Ocx ocx) {
        try {
            return ocx.configUpdate(new ConfigUpdateArgs()).report.status.value
        } catch (OcxFailedException e) {
            return e.detail == null ? e.category.value : e.detail.value
        }
    }
}
