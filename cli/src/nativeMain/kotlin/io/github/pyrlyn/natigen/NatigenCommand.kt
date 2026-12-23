package io.github.pyrlyn.natigen

import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.CliktError
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.context
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.options.OptionWithValues
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.versionOption
import com.github.ajalt.clikt.parameters.types.choice
import io.github.pyrlyn.natigen.backend.BackendRegistry
import io.github.pyrlyn.natigen.config.ConfigKeys
import io.github.pyrlyn.natigen.model.Language

/** Everything the command line and natigen.toml asked for, merged: command line first, then the config, then defaults. */
data class Invocation(
    val inputs: List<String>,
    val output: String,
    val backend: String,
    val compilerOptions: List<String>,
    val target: String?,
    val libclang: String?,
    val language: Language?,
    val include: List<String>,
    val exclude: List<String>,
    val check: Boolean,
    val backendOptions: Map<String, List<String>>,
    val sysroot: String? = null,
    val pkgConfig: List<String> = emptyList(),
    /** The natigen.toml that was read, or null. */
    val configFile: String? = null,
    val doctor: Boolean = false,
    /** Bind C++ through a generated C shim; when false, C++ is refused. */
    val bridge: Boolean = true,
)

/** The values given on the command line itself, before natigen.toml fills the gaps. Empty lists mean "not given". */
data class CommandLineValues(
    val inputs: List<String>,
    val output: String?,
    val backend: String?,
    val includeDirectories: List<String>,
    val defines: List<String>,
    val compilerOptions: List<String>,
    val target: String?,
    val sysroot: String?,
    val libclang: String?,
    val language: Language?,
    val include: List<String>,
    val exclude: List<String>,
    val pkgConfig: List<String>,
    val check: Boolean,
    val doctor: Boolean,
    val config: String?,
    val noConfig: Boolean,
    val backendOptions: Map<String, List<String>>,
)

/**
 * The Clikt command. It only parses; [CommandLineValues] carries the result to [Settings],
 * which merges natigen.toml in. Options of every registered backend are added at runtime, so
 * a new backend needs no CLI change.
 */
class NatigenCommand(private val registry: BackendRegistry, private val console: Console) : CoreCliktCommand(name = "natigen") {
    var values: CommandLineValues? = null
        private set

    private val inputs by argument("HEADERS", help = "Header files or directories to scan (or inputs in natigen.toml)").multiple()
    private val output by option("-o", "--output", help = "File to write (with --check: file to compare)", metavar = "FILE")
    private val backend by option("--backend", help = "Output backend (default: ${BackendRegistry.DEFAULT_BACKEND})", metavar = "ID")
        .choice(*registry.ids.toTypedArray())
    private val compilerOptions by option("--compiler-opt", help = "clang flag, also written to compilerOpts; repeatable", metavar = "FLAG").multiple()
    private val includeDirectories by option("-I", "--include-dir", help = "Include directory (same as --compiler-opt=-IDIR)", metavar = "DIR").multiple()
    private val defines by option("-D", "--define", help = "Macro definition (same as --compiler-opt=-DNAME[=VALUE])", metavar = "MACRO").multiple()
    private val target by option("--target", help = "clang target triple to parse for (default: the host)", metavar = "TRIPLE")
    private val sysroot by option("--sysroot", help = "System headers to parse against (default: chosen for the target, see --doctor)", metavar = "DIR")
    private val libclang by option("--libclang", help = "Path to libclang or its directory", metavar = "PATH")
    private val language by option("--language", help = "Parse as C, C++, Objective-C or Objective-C++ (default: C++ only for .hpp/.hh/.hxx inputs)")
        .choice(Language.entries.associateBy { it.id })
    private val include by option("--include", help = "Glob of headers to take from input directories (default: *.h *.hh *.hpp *.hxx)", metavar = "GLOB").multiple()
    private val exclude by option("--exclude", help = "Glob of headers to skip in input directories", metavar = "GLOB").multiple()
    private val pkgConfig by option(
        "--pkg-config",
        help = "Library whose pkg-config flags are used for parsing and written for this host's platform; repeatable",
        metavar = "NAME",
    ).multiple()
    private val check by option("--check", help = "Do not write; exit 1 when the output file is missing or differs").flag()
    private val doctor by option("--doctor", help = "Print how natigen sees this machine (libclang, SDK, config, pkg-config) and exit").flag()
    private val config by option("--config", help = "Read settings from this TOML file (default: ./${ConfigKeys.FILE_NAME} when it exists)", metavar = "FILE")
    private val noConfig by option("--no-config", help = "Do not read ${ConfigKeys.FILE_NAME}").flag()

    private val backendOptions: Map<String, OptionWithValues<List<String>, String, String>> =
        registry.all.flatMap { it.options() }.distinctBy { it.name }.associate { spec ->
            val help = if (spec.repeatable) "${spec.help}; repeatable" else spec.help
            spec.name to option("--${spec.name}", help = help, metavar = spec.metavar).multiple().also(::registerOption)
        }

    init {
        // The release tag is the version users compare. Gradle bakes it in; the text stays stable for the installer.
        versionOption(NATIGEN_VERSION, message = { "natigen $it" })
        context { echoMessage = { _, message, trailingNewline, err -> print(message, trailingNewline, err) } }
    }

    override fun help(context: Context): String = "Generate Kotlin/Native cinterop .def files from C headers using libclang."

    override fun helpEpilog(context: Context): String =
        // clikt-core's plain formatter prints the epilog as is, so lines are broken by hand.
        "Exit codes:\n" + ExitCode.entries.joinToString("\n") { "  ${it.code}  ${it.meaning}" } +
            "\n\nSettings: command line, then ${ConfigKeys.FILE_NAME}, then defaults.\n" +
            "libclang: --libclang, LIBCLANG_PATH, llvm-config --libdir, then Homebrew/apt/Xcode defaults.\n" +
            "--doctor shows what was found."

    override fun run() {
        values = CommandLineValues(
            inputs = inputs,
            output = output,
            backend = backend,
            includeDirectories = includeDirectories,
            defines = defines,
            compilerOptions = compilerOptions,
            target = target,
            sysroot = sysroot,
            libclang = libclang,
            language = language,
            include = include,
            exclude = exclude,
            pkgConfig = pkgConfig,
            check = check,
            doctor = doctor,
            config = config,
            noConfig = noConfig,
            backendOptions = backendOptions.mapValues { it.value.value }.filterValues { it.isNotEmpty() },
        )
    }

    private fun print(message: Any?, trailingNewline: Boolean, err: Boolean) {
        val text = message.toString() + if (trailingNewline) "\n" else ""
        if (err) console.err(text) else console.out(text)
    }

    /** Parses [argv]; help, version and usage errors are printed here and end the run. */
    fun parseCommandLine(argv: List<String>): CommandLine = try {
        parse(argv)
        CommandLine.Run(checkNotNull(values))
    } catch (e: CliktError) {
        echoFormattedHelp(e)
        CommandLine.Stop(if (e.statusCode == 0) ExitCode.OK else ExitCode.USAGE)
    }

    companion object {
        const val VERSION = NATIGEN_VERSION
    }
}

/** What parsing the command line led to: run with its values, or stop with an exit code. */
sealed interface CommandLine {
    data class Run(val values: CommandLineValues) : CommandLine

    data class Stop(val exitCode: ExitCode) : CommandLine
}
