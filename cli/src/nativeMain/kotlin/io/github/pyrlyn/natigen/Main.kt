package io.github.pyrlyn.natigen

import io.github.pyrlyn.natigen.worker.Worker
import kotlin.system.exitProcess

/**
 * natigen-kotlin has no command line: natigen-cli starts it as `natigen-kotlin --worker`,
 * writes one JSON request to stdin and reads one JSON response from stdout
 * (natigen-cli docs/contract.md). Logs go to stderr.
 *
 * The one extra argument is `--version`, which prints `natigen <version>`. It is not part of the
 * contract; the installer and the Homebrew formula use it to check that a downloaded binary runs.
 */
fun main(args: Array<String>) {
    if (args.toList() == listOf("--version")) {
        Console.System.out("natigen $NATIGEN_VERSION\n")
        exitProcess(ExitCode.OK.code)
    }
    val input = generateSequence(::readlnOrNull).joinToString("\n")
    val result = Worker().run(args.toList(), input)
    Console.System.out(result.response)
    exitProcess(result.exitCode)
}
