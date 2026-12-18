import org.jetbrains.kotlin.cli.common.ExitCode
import org.jetbrains.kotlin.cli.jvm.K2JVMCompiler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.PrintStream
import java.nio.file.Files

/**
 * C-125, S-132: Kotlin reads the nullness of the generated layer from the class path, with the JSpecify jar present
 * and absent. The snippets are compiled in-process with warnings as errors, against the SDK jar the test runs on and
 * never on the module path.
 */
class KotlinNullnessFixture {
    private class Outcome(
        val exit: ExitCode,
        val messages: String,
    )

    private fun classpath(withJspecify: Boolean): String =
        System
            .getProperty("java.class.path")
            .split(File.pathSeparator)
            .filter { withJspecify || !File(it).name.startsWith("jspecify") }
            .joinToString(File.pathSeparator)

    private fun compile(
        snippet: String,
        withJspecify: Boolean,
    ): Outcome {
        val dir = Files.createTempDirectory("kotlin-nullness").toFile()
        try {
            val source = File(dir, "Snippet.kt").apply { writeText(snippet) }
            val log = ByteArrayOutputStream()
            val exit =
                K2JVMCompiler().exec(
                    PrintStream(log, true, Charsets.UTF_8),
                    "-Werror",
                    "-no-stdlib",
                    "-no-reflect",
                    "-jvm-target",
                    "17",
                    "-classpath",
                    classpath(withJspecify),
                    "-d",
                    File(dir, "out").path,
                    source.path,
                )
            return Outcome(exit, log.toString(Charsets.UTF_8))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun assertCompiles(
        snippet: String,
        withJspecify: Boolean,
    ) {
        val outcome = compile(snippet, withJspecify)
        assertEquals(ExitCode.OK, outcome.exit, "jspecify=$withJspecify must compile:\n${outcome.messages}")
    }

    private fun assertRefused(
        snippet: String,
        withJspecify: Boolean,
        expected: String,
    ) {
        val outcome = compile(snippet, withJspecify)
        assertTrue(outcome.exit != ExitCode.OK, "jspecify=$withJspecify must not compile:\n$snippet")
        assertTrue(
            outcome.messages.contains(expected),
            "jspecify=$withJspecify must fail with '$expected', got:\n${outcome.messages}",
        )
    }

    private fun check(withJspecify: Boolean) {
        assertCompiles(VALID, withJspecify)
        assertRefused(NULLABLE_TO_NON_NULL, withJspecify, "type mismatch")
        assertRefused(NULL_SECRET, withJspecify, "null cannot be a value of a non-null type")
        assertRefused(NULL_ARGS, withJspecify, "null cannot be a value of a non-null type")
        assertRefused(UNNECESSARY_SAFE_CALL, withJspecify, "unnecessary safe call on a receiver of non-null type")
    }

    @Test
    fun nullnessHoldsOnTheClasspath() {
        check(withJspecify = true)
    }

    @Test
    fun nullnessHoldsOnTheClasspathWithoutJspecify() {
        check(withJspecify = false)
    }

    private companion object {
        const val HEAD =
            "import sh.ocx.sdk.PackageInstallArgs\nimport sh.ocx.sdk.Secret\n" +
                "import sh.ocx.sdk.types.ErrorBody\nimport sh.ocx.sdk.types.ErrorDetail\n\n"

        /** The valid call: a safe call on the `@Nullable` getter, plain reads of the non-null ones. */
        val VALID =
            HEAD +
                """
                fun valid(body: ErrorBody): String {
                    val detail: ErrorDetail? = body.detail
                    val args = PackageInstallArgs(listOf("pkg"))
                    return "${'$'}{detail?.value} ${'$'}{body.message} ${'$'}{Secret.of("t")} ${'$'}args"
                }
                """.trimIndent()

        val NULLABLE_TO_NON_NULL =
            HEAD +
                """
                fun bad(body: ErrorBody): ErrorDetail {
                    val d: ErrorDetail = body.detail
                    return d
                }
                """.trimIndent()

        val NULL_SECRET = HEAD + "fun bad(): Secret = Secret.of(null)\n"

        val NULL_ARGS = HEAD + "fun bad(): PackageInstallArgs = PackageInstallArgs(null)\n"

        val UNNECESSARY_SAFE_CALL =
            HEAD +
                """
                fun bad(body: ErrorBody): Int? = body.message?.length
                """.trimIndent()
    }
}
