package io.github.pyrlyn.natigen.discovery

import kotlin.test.Test
import kotlin.test.assertEquals

class SysrootLayoutTest {
    @Test
    fun mingwSysrootAddsTheTripleIncludeThenTheSharedInclude() {
        assertEquals(
            listOf("/k/msys2/x86_64-w64-mingw32/include", "/k/msys2/include"),
            SysrootLayout.mingwIncludeDirectories("/k/msys2", listOf("bin", "include", "lib", "x86_64-w64-mingw32")),
        )
    }

    @Test
    fun otherSysrootsAddNothing() {
        assertEquals(emptyList(), SysrootLayout.mingwIncludeDirectories("/Xcode/MacOSX.sdk", listOf("usr", "System")))
        assertEquals(emptyList(), SysrootLayout.mingwIncludeDirectories("/linux/sysroot", listOf("usr", "lib", "etc")))
        assertEquals(emptyList(), SysrootLayout.mingwIncludeDirectories("", listOf("x86_64-w64-mingw32")))
    }

    @Test
    fun aWin32HeaderInTheMingwIncludeIsNotAProjectHeader() {
        val system = SysrootLayout.mingwIncludeDirectories("/k/msys2", listOf("x86_64-w64-mingw32"))
        val input = "/k/msys2/x86_64-w64-mingw32/include/tlhelp32.h"
        val layout = IncludeLayout(emptyList(), system, listOf(input), emptyList())
        assertEquals(io.github.pyrlyn.natigen.model.HeaderRole.INPUT, layout.role(input))
        assertEquals(io.github.pyrlyn.natigen.model.HeaderRole.SYSTEM, layout.role("/k/msys2/x86_64-w64-mingw32/include/windows.h"))
        assertEquals("tlhelp32.h", layout.includeName(input))
        assertEquals(emptyList(), layout.addedIncludeDirectories)
    }
}
