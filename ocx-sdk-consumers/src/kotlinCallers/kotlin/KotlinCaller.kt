import sh.ocx.sdk.AboutArgs
import sh.ocx.sdk.ConfigUpdateArgs
import sh.ocx.sdk.Ocx
import sh.ocx.sdk.OcxFailedException
import sh.ocx.sdk.PackageInstallArgs
import sh.ocx.sdk.types.EntrySource
import sh.ocx.sdk.types.ErrorCategory

/** The Kotlin caller corpus of the additive proof. */
object KotlinCaller {
    /** A `when` over an open enum: the known constants, then `else`, because a later contract can add a value. */
    fun describe(category: ErrorCategory): String =
        when (category) {
            ErrorCategory.NOT_FOUND -> "missing"
            ErrorCategory.TEMP_FAIL -> "again later"
            else -> if (category.isKnown) "known ${category.value}" else "unknown ${category.value}"
        }

    /** A `when` over an open union: the known arms, then `else`. */
    fun describe(source: EntrySource): String =
        when (source) {
            is EntrySource.Package -> "package"
            is EntrySource.Patch -> "patch ${source.rule} from ${source.companion}"
            else -> "other ${source.type}"
        }

    /** Property syntax on getters and a safe call on a getter the contract marks `@Nullable`. */
    fun aboutText(ocx: Ocx): String {
        val about = ocx.about(AboutArgs())
        val shell = about.shell?.uppercase() ?: "none"
        return "${about.version} ${about.platforms.size} $shell ${about.build?.toString()}"
    }

    /** Required arguments in the constructor, optional ones in setters, and a typed report read by property. */
    fun installPaths(
        ocx: Ocx,
        packages: List<String>,
    ): List<String> = ocx.packageInstall(PackageInstallArgs(packages).withSelect(true)).items.mapNotNull { it.path }

    /** The failure of a command, branched on the category and the detail, never the message. */
    fun failure(ocx: Ocx): String =
        try {
            ocx
                .configUpdate(ConfigUpdateArgs())
                .report.status.value
        } catch (e: OcxFailedException) {
            e.detail?.value ?: e.category.value
        }
}
