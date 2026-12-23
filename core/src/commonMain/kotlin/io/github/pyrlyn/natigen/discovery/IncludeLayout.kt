package io.github.pyrlyn.natigen.discovery

import io.github.pyrlyn.natigen.model.HeaderRole

/**
 * Decides how each header is spelled in `#include <...>` and whether it belongs to the project.
 * All paths are absolute and canonical.
 *
 * Search order matches the compiler: user include directories, then directories natigen adds
 * for inputs no include directory covers, then system directories.
 *
 * A header is part of the project when it is an input, lies under an input directory, or lies
 * next to an input header in a directory that is neither a system include root, nor any
 * `usr/include`, nor one of [sharedRoots]. The last rule keeps `curl/easy.h` with `curl/curl.h` but leaves `stdio.h` out
 * when the input is `zlib.h`. [sharedRoots] are package-manager prefixes such as
 * `/opt/homebrew/include`: they hold many unrelated libraries, so a header next to an input
 * there is another library and stays out of `headerFilter`. They do not change the search order.
 *
 * With [frameworks] set, a header inside `Foo.framework` is named `Foo/Bar.h`, as Objective-C
 * headers include it, and an input's framework directory is added unless [FrameworkSearch] covers it.
 */
class IncludeLayout(
    userIncludeDirectories: List<String>,
    private val systemDirectories: List<String>,
    private val inputs: List<String>,
    inputDirectories: List<String>,
    sharedRoots: List<String> = emptyList(),
    private val frameworks: FrameworkSearch? = null,
) {
    /** Include directories natigen adds so that every input has an include name. */
    val addedIncludeDirectories: List<String>

    /** Framework directories (`-F`) natigen adds so that every input framework is found. */
    val addedFrameworkDirectories: List<String> = inputs.mapNotNull(::framework).map { it.directory }.distinct()
        .filter { directory -> frameworks != null && frameworks.directories.none { directory == it || isUnder(directory, it) } }

    private val searchDirectories: List<String>
    private val projectDirectories: List<String>

    init {
        val known = userIncludeDirectories + systemDirectories
        val added = mutableListOf<String>()
        for (directory in inputDirectories + inputs.map(::parentOf)) {
            if (framework("$directory/") != null) continue
            if ((known + added).none { isUnder(directory, it) || directory == it }) added += directory
        }
        addedIncludeDirectories = added.distinct()
        searchDirectories = userIncludeDirectories + addedIncludeDirectories + systemDirectories
        val shared = systemDirectories + sharedRoots
        projectDirectories = (inputDirectories + inputs.map(::parentOf).filter { it !in shared && !isIncludeRoot(it) }).distinct()
    }

    fun role(path: String): HeaderRole = when {
        path in inputs -> HeaderRole.INPUT
        projectDirectories.any { isUnder(path, it) } -> HeaderRole.PROJECT
        else -> HeaderRole.SYSTEM
    }

    /** The path relative to the first search directory that contains it, or the path itself. */
    fun includeName(path: String): String =
        framework(path)?.includeName ?: searchDirectories.firstOrNull { isUnder(path, it) }?.let { path.removePrefix(it.trimEnd('/') + "/") } ?: path

    private fun framework(path: String): FrameworkHeader? = if (frameworks == null) null else FrameworkHeader.parse(path)

    private companion object {
        fun parentOf(path: String): String = path.substringBeforeLast('/', "/").ifEmpty { "/" }

        /**
         * `usr/include` of any SDK or sysroot, even one the compiler does not search (another
         * Xcode's SDK, a copied sysroot): it holds the whole C library, never one project.
         */
        fun isIncludeRoot(directory: String): Boolean = directory.endsWith("/usr/include") || directory.endsWith("/usr/local/include")

        fun isUnder(path: String, directory: String): Boolean = path.startsWith(directory.trimEnd('/') + "/")
    }
}
