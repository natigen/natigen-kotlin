package io.github.pyrlyn.natigen.worker

import io.github.pyrlyn.natigen.Console
import io.github.pyrlyn.natigen.ExitCode
import io.github.pyrlyn.natigen.Generator
import io.github.pyrlyn.natigen.Invocation
import io.github.pyrlyn.natigen.backend.BackendConfig
import io.github.pyrlyn.natigen.backend.GeneratedFile
import io.github.pyrlyn.natigen.clang.LibclangNotFoundException
import io.github.pyrlyn.natigen.clang.PkgConfigException
import io.github.pyrlyn.natigen.clang.SysrootException
import io.github.pyrlyn.natigen.defaultRegistry
import io.github.pyrlyn.natigen.discovery.HeaderDiscoveryException
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.Severity
import io.github.pyrlyn.natigen.model.hasErrors
import kotlinx.io.IOException

/** The worker contract version this module speaks (natigen-cli docs/contract.md). */
const val CONTRACT_VERSION = 1L

/** The only argument natigen-kotlin accepts. */
const val WORKER_FLAG = "--worker"

/** Exit code for a bug in the worker (contract table). */
const val EXIT_INTERNAL = 70

/** What one platform's generation produced. */
class Generated(val exitCode: Int, val files: List<GeneratedFile>, val diagnostics: List<Diagnostic>)

/** The worker's answer: the process exit code and the response document. */
class WorkerResult(val exitCode: Int, val response: String)

/**
 * Runs one worker request. [generate] does the work for one platform; tests replace it.
 * Never throws: every failure becomes an exit code from the contract table and an error diagnostic.
 */
class Worker(private val generate: (Invocation) -> Generated = ::generateWithLibclang) {
    fun run(args: List<String>, input: String): WorkerResult {
        if (args != listOf(WORKER_FLAG)) return fail(ExitCode.USAGE.code, "natigen-kotlin has no command line; natigen-cli starts it with $WORKER_FLAG")
        val request = try {
            WorkerRequest.parse(input)
        } catch (e: RequestException) {
            return fail(e.exitCode, e.message ?: "invalid request")
        }
        val files = mutableListOf<GeneratedFile>()
        val diagnostics = mutableListOf<Diagnostic>()
        for (job in request.jobs) {
            val result = try {
                generate(job.invocation)
            } catch (e: Throwable) {
                return fail(EXIT_INTERNAL, "internal error: ${e::class.simpleName}: ${e.message}")
            }
            diagnostics += result.diagnostics.map { relativize(it, request.baseDir) }
            if (result.exitCode != ExitCode.OK.code) {
                if (!diagnostics.hasErrors()) diagnostics += Diagnostic(Severity.ERROR, "${job.platform}: generation failed")
                return respond(result.exitCode, emptyList(), diagnostics)
            }
            files += result.files
        }
        return respond(ExitCode.OK.code, files, diagnostics)
    }

    private fun fail(code: Int, message: String) = respond(code, emptyList(), listOf(Diagnostic(Severity.ERROR, message)))

    private fun respond(code: Int, files: List<GeneratedFile>, diagnostics: List<Diagnostic>): WorkerResult {
        val doc = linkedMapOf(
            "contract_version" to CONTRACT_VERSION,
            "files" to files.map { linkedMapOf("path" to it.path, "content" to it.content.replace("\r\n", "\n")) },
            "diagnostics" to diagnostics.map { d ->
                linkedMapOf<String, Any?>("severity" to d.severity.label, "message" to d.message).apply {
                    d.location?.let {
                        put("file", it.file.replace('\\', '/'))
                        if (it.line > 0) put("line", it.line.toLong())
                        if (it.column > 0) put("column", it.column.toLong())
                    }
                }
            },
        )
        return WorkerResult(code, Json.write(doc) + "\n")
    }

    /** Header locations under base_dir are reported relative to it, like every contract path. */
    private fun relativize(d: Diagnostic, baseDir: String): Diagnostic {
        val loc = d.location ?: return d
        val file = loc.file.replace('\\', '/')
        val rel = if (file.startsWith("$baseDir/")) file.removePrefix("$baseDir/") else file
        return d.copy(location = loc.copy(file = rel))
    }
}

/** The real pipeline: discover and parse with libclang, then run the selected backend. Writes nothing. */
fun generateWithLibclang(invocation: Invocation): Generated {
    val registry = defaultRegistry()
    val code = { c: ExitCode, m: String? -> Generated(c.code, emptyList(), listOf(Diagnostic(Severity.ERROR, m ?: c.meaning))) }
    val parsed = try {
        Generator(registry, Console.System).parse(invocation)
    } catch (e: HeaderDiscoveryException) {
        return code(ExitCode.IO_ERROR, e.message)
    } catch (e: LibclangNotFoundException) {
        return code(ExitCode.LIBCLANG_NOT_FOUND, e.message)
    } catch (e: SysrootException) {
        return code(ExitCode.ENVIRONMENT, e.message)
    } catch (e: PkgConfigException) {
        return code(ExitCode.ENVIRONMENT, e.message)
    } catch (e: IOException) {
        return code(ExitCode.IO_ERROR, e.message)
    }
    val model = parsed.model
    if (model == null || parsed.diagnostics.hasErrors()) return Generated(ExitCode.PARSE_ERROR.code, emptyList(), parsed.diagnostics)
    val backend = checkNotNull(registry[invocation.backend]) { "unknown backend ${invocation.backend}" }
    val config = BackendConfig(invocation.output, invocation.backendOptions)
    val problems = backend.validate(model, config)
    if (problems.hasErrors()) return Generated(ExitCode.UNSUPPORTED.code, emptyList(), parsed.diagnostics + problems)
    return Generated(ExitCode.OK.code, backend.generate(model, config), parsed.diagnostics + problems)
}
