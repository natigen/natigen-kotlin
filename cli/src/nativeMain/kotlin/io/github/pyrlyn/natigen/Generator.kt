package io.github.pyrlyn.natigen

import io.github.pyrlyn.natigen.backend.BackendConfig
import io.github.pyrlyn.natigen.backend.BackendRegistry
import io.github.pyrlyn.natigen.backend.HostFlags
import io.github.pyrlyn.natigen.backend.def.DefBackend
import io.github.pyrlyn.natigen.backend.jvm.JvmBackend
import io.github.pyrlyn.natigen.clang.ClangParser
import io.github.pyrlyn.natigen.clang.HostPlatform
import io.github.pyrlyn.natigen.clang.Libclang
import io.github.pyrlyn.natigen.clang.LibclangLocator
import io.github.pyrlyn.natigen.clang.LibclangNotFoundException
import io.github.pyrlyn.natigen.clang.ParseRequest
import io.github.pyrlyn.natigen.clang.ParseResult
import io.github.pyrlyn.natigen.clang.PkgConfig
import io.github.pyrlyn.natigen.clang.PkgConfigException
import io.github.pyrlyn.natigen.clang.PkgConfigFlags
import io.github.pyrlyn.natigen.clang.SysrootException
import io.github.pyrlyn.natigen.clang.SysrootResolver
import io.github.pyrlyn.natigen.clang.TargetTriple
import io.github.pyrlyn.natigen.config.ConfigException
import io.github.pyrlyn.natigen.discovery.CompilerFlags
import io.github.pyrlyn.natigen.discovery.HeaderDiscovery
import io.github.pyrlyn.natigen.discovery.HeaderDiscoveryException
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.hasErrors
import kotlinx.io.IOException

fun defaultRegistry(): BackendRegistry = BackendRegistry(listOf(DefBackend(), JvmBackend()))

/** Parses [argv], merges natigen.toml, and runs natigen; everything is printed to [console]. */
fun runNatigen(argv: List<String>, console: Console, registry: BackendRegistry = defaultRegistry()): ExitCode {
    val values = when (val commandLine = NatigenCommand(registry, console).parseCommandLine(argv)) {
        is CommandLine.Stop -> return commandLine.exitCode
        is CommandLine.Run -> commandLine.values
    }
    val invocation = try {
        Settings(registry).resolve(values)
    } catch (e: ConfigException) {
        e.problems.forEach { console.err("$it\n") }
        return ExitCode.USAGE
    } catch (e: UsageException) {
        console.err("natigen: ${e.message}\n")
        return ExitCode.USAGE
    } catch (e: IOException) {
        console.err("natigen: ${e.message}\n")
        return ExitCode.IO_ERROR
    }
    return if (invocation.doctor) Doctor(registry, console).run(invocation) else Generator(registry, console).run(invocation)
}

/** Discover headers, parse them, validate and generate with the chosen backend, then write or check. */
class Generator(private val registry: BackendRegistry, private val console: Console) {
    private val host = HostPlatform.current()

    private companion object {
        /** The only backend whose output can carry the C++ shim. */
        const val DEF_BACKEND = "def"
    }

    fun run(invocation: Invocation): ExitCode = try {
        generate(invocation)
    } catch (e: HeaderDiscoveryException) {
        fail(ExitCode.IO_ERROR, e.message)
    } catch (e: LibclangNotFoundException) {
        fail(ExitCode.LIBCLANG_NOT_FOUND, e.message)
    } catch (e: SysrootException) {
        fail(ExitCode.ENVIRONMENT, e.message)
    } catch (e: PkgConfigException) {
        fail(ExitCode.ENVIRONMENT, e.message)
    } catch (e: IOException) {
        fail(ExitCode.IO_ERROR, e.message)
    }

    /** Discovers and parses the headers of [invocation]; throws on discovery and environment errors. */
    fun parse(invocation: Invocation): ParseResult = parseWithEnvironment(invocation).result

    /** A parse plus what the environment contributed to it, for writing and for explaining failures. */
    private class Parsed(val result: ParseResult, val pkgConfig: PkgConfigFlags, val sysrootWarning: String?)

    private fun parseWithEnvironment(invocation: Invocation): Parsed {
        val discovered = HeaderDiscovery().discover(invocation.inputs, invocation.include, invocation.exclude)
        val locator = LibclangLocator()
        val libclang = locator.load(invocation.libclang, Libclang::tryLoad)
        val sysroot = SysrootResolver().resolve(invocation.sysroot, CompilerFlags(invocation.compilerOptions), invocation.target)
        val pkgConfig = PkgConfig().query(invocation.pkgConfig)
        warnAboutHostFlagsForOtherTarget(invocation, pkgConfig)
        val result = ClangParser(locator.resourceDirectory(libclang.path)).parse(
            ParseRequest(
                headers = discovered.headers,
                inputDirectories = discovered.inputDirectories,
                language = invocation.language ?: HeaderDiscovery.detectLanguage(discovered.headers),
                compilerOptions = invocation.compilerOptions,
                target = invocation.target,
                sysroot = sysroot.path,
                hostCompilerOptions = pkgConfig.compilerOptions,
                collectDocumentation = invocation.backendOptions["documentation"]?.lastOrNull() in setOf("kotlin", "markdown", "javadoc"),
                bridge = invocation.bridge && invocation.backend == DEF_BACKEND,
            ),
        )
        return Parsed(result, pkgConfig, sysroot.warning)
    }

    /** pkg-config describes this machine; its flags rarely fit headers parsed for another OS. */
    private fun warnAboutHostFlagsForOtherTarget(invocation: Invocation, pkgConfig: PkgConfigFlags) {
        val target = invocation.target?.let(TargetTriple::parse) ?: return
        if (pkgConfig.packages.isEmpty() || host.sameOs(target)) return
        console.err(
            "natigen: warning: --pkg-config describes this ${host.os.name.lowercase()} host, but --target is ${invocation.target}; " +
                "its flags are written to ${host.os.defPlatform} keys only\n",
        )
    }

    private fun generate(invocation: Invocation): ExitCode {
        val backend = checkNotNull(registry[invocation.backend]) { "unknown backend ${invocation.backend}" }
        val environment = parseWithEnvironment(invocation)
        val parsed = environment.result
        val pkgConfig = environment.pkgConfig
        report(parsed.diagnostics)
        // A missing sysroot is only worth mentioning when the headers did not parse: the host's
        // headers usually do, and a warning on every good run would depend on the machine.
        if (parsed.model == null || parsed.diagnostics.hasErrors()) {
            environment.sysrootWarning?.let { console.err("note: $it\n") }
        }
        val model = parsed.model ?: return ExitCode.PARSE_ERROR
        val hostFlags = if (pkgConfig.packages.isEmpty()) {
            HostFlags.NONE
        } else {
            HostFlags(host.os.defPlatform, pkgConfig.compilerOptions, pkgConfig.linkerOptions)
        }
        val config = BackendConfig(invocation.output, invocation.backendOptions, hostFlags)
        val diagnostics = backend.validate(model, config)
        report(diagnostics)
        if (diagnostics.hasErrors()) return ExitCode.UNSUPPORTED
        val files = backend.generate(model, config)
        if (invocation.check) return check(files.map { it.path to it.content })
        files.forEach { writeText(it.path, it.content) }
        return ExitCode.OK
    }

    private fun check(files: List<Pair<String, String>>): ExitCode {
        var stale = 0
        for ((path, content) in files) {
            val existing = readTextOrNull(path)
            if (existing == content) continue
            stale++
            console.err("out of date: $path (${difference(existing, content)})\n")
        }
        return if (stale == 0) ExitCode.OK else ExitCode.OUT_OF_DATE
    }

    /** Where [existing] first differs from what natigen would write now, for `--check`. */
    private fun difference(existing: String?, expected: String): String {
        if (existing == null) return "missing"
        val old = existing.lines()
        val new = expected.lines()
        val line = (0 until maxOf(old.size, new.size)).first { old.getOrNull(it) != new.getOrNull(it) }
        val was = old.getOrNull(line)?.let { "'$it'" } ?: "end of file"
        val now = new.getOrNull(line)?.let { "'$it'" } ?: "end of file"
        return "line ${line + 1}: has $was, natigen writes $now"
    }

    private fun report(diagnostics: List<Diagnostic>) = diagnostics.forEach { console.err(it.render() + "\n") }

    private fun fail(code: ExitCode, message: String?): ExitCode {
        console.err("natigen: ${message ?: code.meaning}\n")
        return code
    }
}
