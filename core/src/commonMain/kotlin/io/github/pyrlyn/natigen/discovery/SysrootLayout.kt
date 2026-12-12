package io.github.pyrlyn.natigen.discovery

/** Include directories that a sysroot's layout implies, beyond its `usr/include`. */
object SysrootLayout {
    private val MINGW_TRIPLE = Regex("""[a-z0-9_]+-w64-mingw32""")

    /**
     * A MinGW-w64 sysroot (Kotlin/Native's `msys2-mingw-w64-x86_64-*`, MSYS2 `clang64`/`mingw64`)
     * keeps the CRT and Win32 API headers in `<sysroot>/<triple>/include` and a few more in
     * `<sysroot>/include`; clang searches both, in that order, for a `*-w64-mingw32` target.
     * [children] are the names of the entries of [sysroot]. Treating these directories as system
     * directories keeps `windows.h` and its hundreds of neighbours out of `headerFilter` when
     * one Win32 header (`tlhelp32.h`) is the input: only the inputs belong to the binding.
     */
    fun mingwIncludeDirectories(sysroot: String, children: List<String>): List<String> {
        val triples = children.filter { MINGW_TRIPLE.matches(it) }.sorted()
        if (sysroot.isEmpty() || triples.isEmpty()) return emptyList()
        return triples.map { "$sysroot/$it/include" } + "$sysroot/include"
    }
}
