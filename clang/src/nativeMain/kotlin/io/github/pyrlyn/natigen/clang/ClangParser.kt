package io.github.pyrlyn.natigen.clang

import io.github.pyrlyn.natigen.clang.native.CXDiagnostic_Error
import io.github.pyrlyn.natigen.clang.native.CXDiagnostic_Fatal
import io.github.pyrlyn.natigen.clang.native.CXError_Success
import io.github.pyrlyn.natigen.clang.native.CXTranslationUnit
import io.github.pyrlyn.natigen.clang.native.CXTranslationUnitVar
import io.github.pyrlyn.natigen.clang.native.NgInclusion
import io.github.pyrlyn.natigen.clang.native.ng_TargetInfo_dispose
import io.github.pyrlyn.natigen.clang.native.ng_TargetInfo_getTriple
import io.github.pyrlyn.natigen.clang.native.ng_createIndex
import io.github.pyrlyn.natigen.clang.native.ng_disposeDiagnostic
import io.github.pyrlyn.natigen.clang.native.ng_disposeIndex
import io.github.pyrlyn.natigen.clang.native.ng_disposeTranslationUnit
import io.github.pyrlyn.natigen.clang.native.ng_free
import io.github.pyrlyn.natigen.clang.native.ng_getCursorLocation
import io.github.pyrlyn.natigen.clang.native.ng_getDiagnostic
import io.github.pyrlyn.natigen.clang.native.ng_getDiagnosticLocation
import io.github.pyrlyn.natigen.clang.native.ng_getDiagnosticSeverity
import io.github.pyrlyn.natigen.clang.native.ng_getDiagnosticSpelling
import io.github.pyrlyn.natigen.clang.native.ng_getFileName
import io.github.pyrlyn.natigen.clang.native.ng_getNumDiagnostics
import io.github.pyrlyn.natigen.clang.native.ng_getTranslationUnitCursor
import io.github.pyrlyn.natigen.clang.native.ng_getTranslationUnitTargetInfo
import io.github.pyrlyn.natigen.clang.native.ng_inclusions
import io.github.pyrlyn.natigen.clang.native.ng_parse
import io.github.pyrlyn.natigen.discovery.CompilerFlags
import io.github.pyrlyn.natigen.discovery.FrameworkSearch
import io.github.pyrlyn.natigen.discovery.IncludeLayout
import io.github.pyrlyn.natigen.discovery.SysrootLayout
import io.github.pyrlyn.natigen.model.ApiModel
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.Header
import io.github.pyrlyn.natigen.model.HeaderRole
import io.github.pyrlyn.natigen.model.Language
import io.github.pyrlyn.natigen.model.Severity
import io.github.pyrlyn.natigen.model.SourceLocation
import kotlinx.cinterop.CPointerVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toCStringArray
import kotlinx.cinterop.value
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/**
 * What to parse. [headers] and [inputDirectories] are absolute; [compilerOptions] are the user's
 * clang flags and end up in the model (and so in the `.def`); [target] is a clang triple.
 * [sysroot] comes from [SysrootResolver] and is used for parsing only. [hostCompilerOptions]
 * (from pkg-config) describe this machine: clang sees them, the model does not.
 */
data class ParseRequest(
    val headers: List<String>,
    val inputDirectories: List<String>,
    val language: Language,
    val compilerOptions: List<String>,
    val target: String?,
    val sysroot: String? = null,
    val hostCompilerOptions: List<String> = emptyList(),
    val collectDocumentation: Boolean = false,
)

/** [model] is null when clang reported errors; they are in [diagnostics]. */
data class ParseResult(val model: ApiModel?, val diagnostics: List<Diagnostic>)

/** Parses all headers as one translation unit (an in-memory umbrella file that includes them). */
class ClangParser(private val resourceDirectory: String?) {
    private val canonical = mutableMapOf<String, String>()

    fun parse(request: ParseRequest): ParseResult {
        request.headers.firstOrNull { path -> path.any { it == '"' || it == '\n' } }?.let {
            return failure("cannot include a header whose path contains a double quote or a line break: $it")
        }
        val flags = CompilerFlags(request.compilerOptions + request.hostCompilerOptions)
        val sysroot = flags.sysroot ?: request.sysroot
        val systemDirectories = (flags.systemIncludeDirectories + systemIncludeDirectories(sysroot ?: "")).map(::canonicalPath)
        val layout = IncludeLayout(
            userIncludeDirectories = flags.includeDirectories.map(::canonicalPath),
            systemDirectories = systemDirectories,
            inputs = request.headers,
            inputDirectories = request.inputDirectories,
            sharedRoots = SHARED_PREFIXES.map(::canonicalPath),
            frameworks = FrameworkSearch((flags.frameworkDirectories + FrameworkSearch.sdkDirectories(sysroot.orEmpty())).map(::canonicalPath))
                .takeIf { request.language == Language.OBJC },
        )
        val modelOptions = CompilerFlags.merge(request.compilerOptions, layout.addedIncludeDirectories.map { "-I$it" } + layout.addedFrameworkDirectories.map { "-F$it" })
        val arguments = buildList {
            add("-x")
            add(request.language.id)
            request.target?.let { addAll(listOf("-target", it)) }
            if (flags.sysroot == null && sysroot != null) addAll(sysrootFlags(request.target, sysroot))
            if (resourceDirectory != null && request.compilerOptions.none { it.startsWith(RESOURCE_DIR) }) {
                addAll(listOf(RESOURCE_DIR, resourceDirectory))
            }
            addAll(modelOptions)
            addAll(request.hostCompilerOptions)
        }
        // Objective-C headers often have no include guards and rely on `#import`.
        val directive = if (request.language == Language.OBJC) "#import" else "#include"
        val umbrella = request.headers.joinToString("\n", postfix = "\n") { "$directive \"$it\"" }
        val index = ng_createIndex(0, 0) ?: return failure("libclang could not create an index")
        try {
            return memScoped {
                val unitVar = alloc<CXTranslationUnitVar>()
                val code = ng_parse(index, UMBRELLA_PATH, umbrella, arguments.toCStringArray(this), arguments.size, unitVar.ptr)
                val unit = unitVar.value
                if (code != CXError_Success || unit == null) return@memScoped failure("libclang failed to parse the headers (error $code)")
                try {
                    val diagnostics = diagnostics(unit)
                    if (diagnostics.isNotEmpty()) ParseResult(null, diagnostics) else ParseResult(model(unit, request, layout, modelOptions), emptyList())
                } finally {
                    ng_disposeTranslationUnit(unit)
                }
            }
        } finally {
            ng_disposeIndex(index)
        }
    }

    private fun failure(message: String) = ParseResult(null, listOf(Diagnostic(Severity.ERROR, message)))

    /**
     * Errors only: warnings in third-party headers are noise for a binding generator. A missing
     * header gets a note on how to make clang find it.
     */
    private fun diagnostics(unit: CXTranslationUnit): List<Diagnostic> {
        val errors = errors(unit)
        if (errors.none { FILE_NOT_FOUND in it.message }) return errors
        return errors + Diagnostic(
            Severity.NOTE,
            "add the directory that holds the missing header with -I DIR (include-dir in natigen.toml), " +
                "--pkg-config NAME for an installed library, or --sysroot for another target's system headers",
        )
    }

    private fun errors(unit: CXTranslationUnit): List<Diagnostic> = (0u until ng_getNumDiagnostics(unit)).mapNotNull { i ->
        val diagnostic = ng_getDiagnostic(unit, i)
        try {
            val severity = ng_getDiagnosticSeverity(diagnostic)
            if (severity != CXDiagnostic_Error && severity != CXDiagnostic_Fatal) return@mapNotNull null
            val location = fileLocation(ng_getDiagnosticLocation(diagnostic))?.let { (file, line, column) ->
                SourceLocation(canonicalPath(file), line, column)
            }
            Diagnostic(Severity.ERROR, ng_getDiagnosticSpelling(diagnostic).consume(), location)
        } finally {
            ng_disposeDiagnostic(diagnostic)
        }
    }

    private fun model(unit: CXTranslationUnit, request: ParseRequest, layout: IncludeLayout, options: List<String>): ApiModel {
        val included = includedFiles(unit).filter { it != UMBRELLA_PATH }.map(::canonicalPath).toSet()
        val headers = (request.headers + (included - request.headers.toSet()).sorted())
            .map { Header(it, layout.includeName(it), layout.role(it)) }
        val roles = headers.associate { it.path to it.role }
        val target = targetTriple(unit)
        val collected = DeclarationCollector(unit, request.language, request.collectDocumentation, TargetTriple.parse(target)) { cursor ->
            fileLocation(ng_getCursorLocation(cursor))?.let { (file, line, column) ->
                val path = canonicalPath(file)
                SourceLocation(path, line, column).takeIf { roles[path] == HeaderRole.INPUT || roles[path] == HeaderRole.PROJECT }
            }
        }.collect(ng_getTranslationUnitCursor(unit))
        return ApiModel(
            target = target,
            language = request.language,
            headers = headers,
            compilerOptions = options,
            functions = collected.functions,
            records = collected.records,
            enums = collected.enums,
            typedefs = collected.typedefs,
            macros = collected.macros,
            cppDeclarations = collected.cppDeclarations,
            objcDeclarations = collected.objcDeclarations,
        )
    }

    private fun includedFiles(unit: CXTranslationUnit): List<String> = memScoped {
        val out = alloc<CPointerVar<NgInclusion>>()
        val count = ng_inclusions(unit, out.ptr).toInt()
        val items = out.value ?: return emptyList()
        try {
            List(count) { ng_getFileName(items[it].file).consume() }
        } finally {
            ng_free(items)
        }
    }

    private fun targetTriple(unit: CXTranslationUnit): String {
        val info = ng_getTranslationUnitTargetInfo(unit) ?: return ""
        try {
            return ng_TargetInfo_getTriple(info).consume()
        } finally {
            ng_TargetInfo_dispose(info)
        }
    }

    /**
     * The compiler's default include directories, in search order. Debian-style multiarch
     * directories (`/usr/include/x86_64-linux-gnu`) come before `/usr/include`, so that
     * `/usr/include/x86_64-linux-gnu/curl/curl.h` is named `curl/curl.h`.
     */
    private fun systemIncludeDirectories(sysroot: String): List<String> {
        val usrInclude = "$sysroot/usr/include"
        val multiarch = runCatching { SystemFileSystem.list(Path(usrInclude)) }.getOrDefault(emptyList())
            .map { it.name }.filter { MULTIARCH.matches(it) }.sorted().map { "$usrInclude/$it" }
        val children = runCatching { SystemFileSystem.list(Path(sysroot.ifEmpty { "/" })) }.getOrDefault(emptyList()).map { it.name }
        return SysrootLayout.mingwIncludeDirectories(sysroot, children) + listOf("$sysroot/usr/local/include") + multiarch + usrInclude
    }

    /** Resolves symlinks and `..` so that paths from clang compare equal to the inputs. */
    private fun canonicalPath(path: String): String = canonical.getOrPut(path) {
        runCatching { SystemFileSystem.resolve(Path(path)).toString() }.getOrDefault(path)
    }

    private companion object {
        /**
         * clang's MinGW toolchain takes its header and library search paths from `--sysroot` only;
         * `-isysroot` (what Apple and Linux sysroots use) leaves `<sysroot>/<triple>/include` off the
         * search path, so `#include <windows.h>` from a forced include or a second header fails.
         */
        fun sysrootFlags(target: String?, sysroot: String): List<String> =
            if (target?.let(TargetTriple::parse)?.os == TargetTriple.TargetOs.WINDOWS) listOf("--sysroot=$sysroot") else listOf("-isysroot", sysroot)

        const val UMBRELLA_PATH = "/natigen/umbrella.h"
        const val RESOURCE_DIR = "-resource-dir"
        val MULTIARCH = Regex("""[a-z0-9_]+-linux-gnu[a-z0-9_]*""")
        const val FILE_NOT_FOUND = "file not found"

        /**
         * Package-manager prefixes that hold the headers of many unrelated libraries. A header
         * next to an input in one of them is not part of the input's library.
         */
        val SHARED_PREFIXES = listOf("/usr/local/include", "/opt/homebrew/include", "/opt/local/include")
    }
}
