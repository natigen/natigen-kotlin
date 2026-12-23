package io.github.pyrlyn.natigen.model

import io.github.pyrlyn.natigen.bridge.Bridge

enum class HeaderRole {
    /** Named on the command line or found in an input directory. */
    INPUT,

    /** Included by an input header and part of the same library. */
    PROJECT,

    /** Anything else: libc, the SDK, other libraries. Never bound. */
    SYSTEM,
}

/**
 * A header seen while parsing. [includeName] is how it is spelled in `#include <...>` relative
 * to an include directory (what cinterop's `headers` and `headerFilter` match against).
 */
data class Header(val path: String, val includeName: String, val role: HeaderRole)

enum class Language(val id: String) {
    C("c"),
    CPP("c++"),
    OBJC("objective-c"),
    OBJCPP("objective-c++"),
    ;

    val isCpp: Boolean get() = this == CPP || this == OBJCPP
    val isObjC: Boolean get() = this == OBJC || this == OBJCPP
}

/**
 * Everything natigen learned from the headers, independent of any output format.
 *
 * [headers] lists the inputs first, in command-line order (C include order can matter), then
 * every other header sorted by path.
 * [compilerOptions] are the flags the headers were parsed with, including include directories
 * natigen had to add so that every input header has an [Header.includeName].
 */
data class ApiModel(
    val target: String,
    val language: Language,
    val headers: List<Header>,
    val compilerOptions: List<String>,
    val functions: List<FunctionDecl>,
    val records: List<Record>,
    val enums: List<EnumDecl>,
    val typedefs: List<Typedef>,
    val macros: List<Macro>,
    val cppDeclarations: List<CppDeclaration>,
    val objcDeclarations: List<ObjCDeclaration> = emptyList(),
    /** Set for C++ headers only. */
    val cppApi: CppApi? = null,
    /** The checked C or Objective-C view of the C++ parts; null when it was not asked for or not needed. */
    val bridge: Bridge? = null,
    /** The C++ headers behind Objective-C++ ones, which take a `.def` of their own: cinterop reads one language per file. */
    val cppModel: ApiModel? = null,
) {
    fun typedef(name: String): Typedef? = typedefs.firstOrNull { it.name == name }
}
