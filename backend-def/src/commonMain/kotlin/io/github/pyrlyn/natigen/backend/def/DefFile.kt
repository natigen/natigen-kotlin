package io.github.pyrlyn.natigen.backend.def

/**
 * The contents of a cinterop `.def` file. List order is kept as given: callers sort the
 * set-like lists and keep order-sensitive ones (headers, flags, library paths) as they are.
 * [platformCompilerOptions] and [platformLinkerOptions] map a cinterop platform suffix such as
 * `osx` or `linux` to its flags.
 */
data class DefFile(
    /** cinterop's `language`; null for its default, C. */
    val language: String? = null,
    val headers: List<String>,
    val headerFilter: List<String>,
    val packageName: String,
    val compilerOptions: List<String>,
    val platformCompilerOptions: Map<String, List<String>>,
    val linkerOptions: List<String>,
    val platformLinkerOptions: Map<String, List<String>>,
    val staticLibraries: List<String>,
    val libraryPaths: List<String>,
    val excludedFunctions: List<String>,
    val strictEnums: List<String>,
    val nonStrictEnums: List<String>,
    /** Source code cinterop compiles into the klib, after the `---` line; null for none. */
    val body: String? = null,
)
