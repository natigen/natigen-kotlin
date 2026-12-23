package io.github.pyrlyn.natigen

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toKString
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import platform.posix.getenv
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * One case per directory in `fixtures/`: headers, an `args` file (one argument per line; lines
 * naming a file or directory of the case are made absolute), and the expected results:
 *
 * - `expected.def`: the generated `.def`, when one is written;
 * - `expected.java`: the generated Java source of the `jvm` backend. An `output` file in the case
 *   directory names the output file (e.g. `jvm_functions.java`), which picks the golden extension and
 *   the default class name; without it the output file is `<case>.def`;
 * - `expected_cpp.def`: the second `.def`, with the C++ behind Objective-C++ headers;
 * - `expected.api`: the parsed model, when parsing succeeds;
 * - `expected.stderr`: the exit code and everything printed to stderr.
 *
 * The case directory is printed as `$CASE`. Run with `NATIGEN_UPDATE_GOLDEN=1` to rewrite them.
 */
class GoldenTest {
    @Test
    fun fixturesMatchTheirGoldenFiles() {
        val root = environment("NATIGEN_FIXTURES") ?: fail("NATIGEN_FIXTURES is not set; run the tests through Gradle")
        val update = environment("NATIGEN_UPDATE_GOLDEN") == "1"
        val cases = SystemFileSystem.list(Path(root)).map { SystemFileSystem.resolve(it) }
            .filter { SystemFileSystem.metadataOrNull(it)?.isDirectory == true }.sortedBy { it.name }
        assertTrue(cases.isNotEmpty(), "no fixtures in $root")
        val failures = cases.flatMap { runCase(it.toString(), update) }
        if (failures.isNotEmpty()) fail("golden mismatches:\n" + failures.joinToString("\n\n"))
    }

    private fun runCase(case: String, update: Boolean): List<String> {
        val outputName = readTextOrNull("$case/$OUTPUT_FILE")?.trim()?.ifEmpty { null } ?: "${case.substringAfterLast('/')}.def"
        val output = "$SystemTemporaryDirectory/natigen-golden/${case.substringAfterLast('/')}/$outputName"
        val cppOutput = output.substringBeforeLast('.') + "_cpp.def"
        for (stale in listOf(output, cppOutput)) if (SystemFileSystem.exists(Path(stale))) SystemFileSystem.delete(Path(stale))
        val arguments = readTextOrNull("$case/args").orEmpty().lines().filter { it.isNotBlank() }.map { argument ->
            if (!argument.startsWith("-") && SystemFileSystem.exists(Path("$case/$argument"))) "$case/$argument" else argument
        } + listOf("-o", output)

        val console = RecordingConsole()
        val exitCode = runNatigen(arguments, console)
        val actual = mutableMapOf("expected.stderr" to "exit: ${exitCode.code}\n${console.err}")
        readTextOrNull(output)?.let { actual[outputGolden(case)] = it }
        readTextOrNull(cppOutput)?.let { actual["expected_cpp.def"] = it }
        apiDump(arguments, case)?.let { actual["expected.api"] = it }

        val normalized = actual.mapValues { it.value.replace(case, "\$CASE") }
        return GOLDEN_FILES.mapNotNull { name ->
            val expected = readTextOrNull("$case/$name")
            val produced = normalized[name]
            when {
                expected == produced -> null
                update -> null.also { if (produced == null) SystemFileSystem.delete(Path("$case/$name")) else writeText("$case/$name", produced) }
                else -> "${case.substringAfterLast('/')}/$name\n--- expected\n$expected\n--- actual\n$produced"
            }
        }
    }

    /**
     * The golden file for the generated output: `expected.<extension>` named by the output file's
     * extension in `output` (`jvm_functions.java` gives `expected.java`), or `expected.def`.
     */
    private fun outputGolden(case: String): String {
        val extension = readTextOrNull("$case/$OUTPUT_FILE")?.trim()?.substringAfterLast('.', missingDelimiterValue = "")
        return if (extension.isNullOrEmpty()) "expected.def" else "expected.$extension"
    }

    private fun apiDump(arguments: List<String>, case: String): String? {
        val commandLine = NatigenCommand(defaultRegistry(), RecordingConsole()).parseCommandLine(arguments)
        val values = (commandLine as? CommandLine.Run)?.values ?: return null
        val invocation = runCatching { Settings(defaultRegistry()).resolve(values) }.getOrNull() ?: return null
        val model = Generator(defaultRegistry(), RecordingConsole()).parse(invocation).model ?: return null
        return ApiModelPrinter.print(model, case)
    }

    private companion object {
        const val OUTPUT_FILE = "output"
        val GOLDEN_FILES = listOf("expected.def", "expected_cpp.def", "expected.java", "expected.api", "expected.stderr")
    }
}

class RecordingConsole : Console {
    private val outBuffer = StringBuilder()
    private val errBuffer = StringBuilder()

    val out: String get() = outBuffer.toString()
    val err: String get() = errBuffer.toString()

    override fun out(text: String) {
        outBuffer.append(text)
    }

    override fun err(text: String) {
        errBuffer.append(text)
    }
}

@OptIn(ExperimentalForeignApi::class)
internal fun environment(name: String): String? = getenv(name)?.toKString()?.takeIf { it.isNotEmpty() }
