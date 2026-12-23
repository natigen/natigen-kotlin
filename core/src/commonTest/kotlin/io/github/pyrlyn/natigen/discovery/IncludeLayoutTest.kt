package io.github.pyrlyn.natigen.discovery

import io.github.pyrlyn.natigen.model.HeaderRole
import kotlin.test.Test
import kotlin.test.assertEquals

class IncludeLayoutTest {
    private val system = listOf("/sdk/usr/local/include", "/sdk/usr/include")

    @Test
    fun inputUnderSystemRootKeepsOnlyItself() {
        val layout = IncludeLayout(emptyList(), system, listOf("/sdk/usr/include/zlib.h"), emptyList())
        assertEquals(emptyList(), layout.addedIncludeDirectories)
        assertEquals("zlib.h", layout.includeName("/sdk/usr/include/zlib.h"))
        assertEquals(HeaderRole.INPUT, layout.role("/sdk/usr/include/zlib.h"))
        assertEquals(HeaderRole.SYSTEM, layout.role("/sdk/usr/include/zconf.h"))
    }

    @Test
    fun siblingsOfAnInputInALibraryDirectoryAreProject() {
        val layout = IncludeLayout(emptyList(), system, listOf("/sdk/usr/include/curl/curl.h"), emptyList())
        assertEquals("curl/easy.h", layout.includeName("/sdk/usr/include/curl/easy.h"))
        assertEquals(HeaderRole.PROJECT, layout.role("/sdk/usr/include/curl/easy.h"))
        assertEquals(HeaderRole.SYSTEM, layout.role("/sdk/usr/include/stdio.h"))
    }

    @Test
    fun frameworkHeadersAreNamedAfterTheirFramework() {
        val input = "/work/Kit.framework/Versions/A/Headers/Kit.h"
        val search = FrameworkSearch(listOf("/sdk/System/Library/Frameworks"))
        val layout = IncludeLayout(emptyList(), system, listOf(input), emptyList(), frameworks = search)
        assertEquals("Kit/Kit.h", layout.includeName(input))
        assertEquals(emptyList(), layout.addedIncludeDirectories)
        assertEquals(listOf("/work"), layout.addedFrameworkDirectories)
        assertEquals(HeaderRole.PROJECT, layout.role("/work/Kit.framework/Versions/A/Headers/KitTypes.h"))
    }

    @Test
    fun systemFrameworksNeedNoSearchDirectory() {
        val inputs = listOf(
            "/sdk/System/Library/Frameworks/AppKit.framework/Versions/C/Headers/AppKit.h",
            "/sdk/System/Cryptexes/OS/System/Library/Frameworks/WebKit.framework/Versions/A/Headers/WebKit.h",
        )
        val search = FrameworkSearch(FrameworkSearch.sdkDirectories("/sdk"))
        val layout = IncludeLayout(emptyList(), system, inputs, emptyList(), frameworks = search)
        assertEquals(emptyList(), layout.addedFrameworkDirectories)
    }

    @Test
    fun uncoveredInputGetsItsDirectoryAdded() {
        val layout = IncludeLayout(emptyList(), system, listOf("/work/lib/api.h"), emptyList())
        assertEquals(listOf("/work/lib"), layout.addedIncludeDirectories)
        assertEquals("api.h", layout.includeName("/work/lib/api.h"))
    }

    @Test
    fun userIncludeDirectoryNamesNestedInputs() {
        val layout = IncludeLayout(listOf("/work/include"), system, listOf("/work/include/mylib/a.h"), listOf("/work/include/mylib"))
        assertEquals(emptyList(), layout.addedIncludeDirectories)
        assertEquals("mylib/a.h", layout.includeName("/work/include/mylib/a.h"))
        assertEquals(HeaderRole.PROJECT, layout.role("/work/include/mylib/detail/b.h"))
        assertEquals(HeaderRole.SYSTEM, layout.role("/work/include/other/c.h"))
    }

    @Test
    fun multiarchDirectoryNamesHeadersBeforeUsrInclude() {
        val linux = listOf("/usr/local/include", "/usr/include/x86_64-linux-gnu", "/usr/include")
        val layout = IncludeLayout(emptyList(), linux, listOf("/usr/include/x86_64-linux-gnu/curl/curl.h"), emptyList())
        assertEquals("curl/curl.h", layout.includeName("/usr/include/x86_64-linux-gnu/curl/curl.h"))
        assertEquals(HeaderRole.PROJECT, layout.role("/usr/include/x86_64-linux-gnu/curl/easy.h"))
    }

    @Test
    fun siblingsInASharedPrefixBelongToOtherLibraries() {
        val shared = listOf("/opt/homebrew/include")
        val layout = IncludeLayout(listOf("/opt/homebrew/include"), system, listOf("/opt/homebrew/include/png.h"), emptyList(), shared)
        assertEquals(HeaderRole.INPUT, layout.role("/opt/homebrew/include/png.h"))
        assertEquals(HeaderRole.SYSTEM, layout.role("/opt/homebrew/include/zlib.h"), "another library in the same prefix")
        assertEquals("zlib.h", layout.includeName("/opt/homebrew/include/zlib.h"))
        val nested = IncludeLayout(emptyList(), system, listOf("/opt/homebrew/include/curl/curl.h"), emptyList(), shared)
        assertEquals(HeaderRole.PROJECT, nested.role("/opt/homebrew/include/curl/easy.h"), "a library's own directory inside the prefix")
    }

    @Test
    fun aSharedPrefixDoesNotChangeTheSearchOrder() {
        val layout = IncludeLayout(emptyList(), system, listOf("/usr/local/include/api.h"), emptyList(), listOf("/usr/local/include"))
        assertEquals(listOf("/usr/local/include"), layout.addedIncludeDirectories)
    }

    @Test
    fun anSdkThatIsNotSearchedStillHoldsOnlySystemHeaders() {
        // The input comes from one SDK while the compiler searches another one.
        val sdk = "/Library/Developer/CommandLineTools/SDKs/MacOSX.sdk/usr/include"
        val layout = IncludeLayout(emptyList(), listOf("/Xcode/MacOSX.sdk/usr/include"), listOf("$sdk/zlib.h"), emptyList())
        assertEquals(HeaderRole.INPUT, layout.role("$sdk/zlib.h"))
        assertEquals(HeaderRole.SYSTEM, layout.role("$sdk/unistd.h"))
        assertEquals(HeaderRole.SYSTEM, layout.role("$sdk/sys/types.h"))
    }
}
