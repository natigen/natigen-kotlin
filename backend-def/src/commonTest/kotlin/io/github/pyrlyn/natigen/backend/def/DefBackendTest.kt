package io.github.pyrlyn.natigen.backend.def

import io.github.pyrlyn.natigen.backend.BackendConfig
import io.github.pyrlyn.natigen.bridge.Bridge
import io.github.pyrlyn.natigen.backend.HostFlags
import io.github.pyrlyn.natigen.model.CppDeclaration
import io.github.pyrlyn.natigen.model.CppKind
import io.github.pyrlyn.natigen.model.Language
import io.github.pyrlyn.natigen.model.FloatingKind
import io.github.pyrlyn.natigen.model.FunctionDecl
import io.github.pyrlyn.natigen.model.Header
import io.github.pyrlyn.natigen.model.HeaderRole
import io.github.pyrlyn.natigen.model.NamedKind
import io.github.pyrlyn.natigen.model.Parameter
import io.github.pyrlyn.natigen.model.Severity
import io.github.pyrlyn.natigen.model.TypeRef
import io.github.pyrlyn.natigen.model.Typedef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DefBackendTest {
    private val backend = DefBackend()

    private fun generate(config: BackendConfig, model: io.github.pyrlyn.natigen.model.ApiModel = model()): String =
        backend.generate(model, config).single().content

    @Test
    fun headersKeepInputOrderAndFilterIsSortedWithoutSystemHeaders() {
        val headers = listOf(
            Header("/lib/z.h", "lib/z.h", HeaderRole.INPUT),
            Header("/lib/a.h", "lib/a.h", HeaderRole.INPUT),
            Header("/lib/m.h", "lib/m.h", HeaderRole.PROJECT),
            Header("/usr/include/stdio.h", "stdio.h", HeaderRole.SYSTEM),
        )
        val text = generate(BackendConfig("out/lib.def", emptyMap()), model(headers))
        assertTrue("headers = lib/z.h lib/a.h\n" in text, text)
        assertTrue("headerFilter = lib/a.h lib/m.h lib/z.h\n" in text, text)
    }

    @Test
    fun forcedIncludesBecomeLeadingHeadersOutsideTheFilter() {
        val headers = listOf(
            Header("/mingw/include/tlhelp32.h", "tlhelp32.h", HeaderRole.INPUT),
            Header("/mingw/include/windows.h", "windows.h", HeaderRole.SYSTEM),
        )
        val parsed = model(headers).copy(compilerOptions = listOf("-include", "windows.h", "-DUNICODE", "-includewinsock2.h"))
        val text = generate(BackendConfig("out/toolhelp.def", emptyMap()), parsed)
        assertTrue("headers = windows.h winsock2.h tlhelp32.h\n" in text, text)
        assertTrue("headerFilter = tlhelp32.h\n" in text, text)
        assertTrue("compilerOpts = -DUNICODE\n" in text, text)
    }

    @Test
    fun packageDefaultsToSanitizedOutputName() {
        assertTrue("package = libfoo_2\n" in generate(BackendConfig("build/libfoo-2.def", emptyMap())))
        assertTrue("package = _3d\n" in generate(BackendConfig("3d.def", emptyMap())))
        assertTrue("package = org.x\n" in generate(BackendConfig("a.def", mapOf(DefBackend.PACKAGE to listOf("org.x")))))
    }

    @Test
    fun enumsSplitIntoStrictAndNonStrict() {
        val text = generate(BackendConfig("a.def", emptyMap()), model { it.copy(enums = listOf(enumOf("perm", 1, 2, 4), enumOf("color", 0, 1, 2), enumOf("", 1, 2, 4))) })
        assertTrue("strictEnums = color\n" in text, text)
        assertTrue("nonStrictEnums = perm\n" in text, text)
    }

    @Test
    fun unbindableFunctionsAreExcludedThroughTypedefChains() {
        val longDouble = TypeRef.Unsupported("long double")
        val model = model {
            it.copy(
                typedefs = listOf(Typedef("wide", longDouble, HERE), Typedef("wider", TypeRef.Named("wide", NamedKind.TYPEDEF), HERE)),
                functions = listOf(
                    FunctionDecl("ok", TypeRef.Floating(FloatingKind.DOUBLE), emptyList(), false, HERE),
                    FunctionDecl("chained", TypeRef.Void, listOf(Parameter("v", TypeRef.Pointer(TypeRef.Named("wider", NamedKind.TYPEDEF), false))), false, HERE),
                ),
            )
        }
        val config = BackendConfig("a.def", mapOf(DefBackend.EXCLUDE_FUNCTION to listOf("zeta")))
        assertTrue("excludedFunctions = chained zeta\n" in generate(config, model))
        val diagnostics = backend.validate(model, config)
        assertEquals(listOf(Severity.WARNING), diagnostics.map { it.severity })
    }

    @Test
    fun cppDeclarationsAreErrorsWithLocations() {
        val model = model { it.copy(cppDeclarations = listOf(CppDeclaration("Widget", CppKind.CLASS, HERE))) }
        val diagnostic = backend.validate(model, BackendConfig("a.def", emptyMap())).single()
        assertEquals(Severity.ERROR, diagnostic.severity)
        assertTrue(diagnostic.render().startsWith("/lib/a.h:1:1: error: C++ class 'Widget' is not supported"), diagnostic.render())
    }

    @Test
    fun aBridgeReplacesTheHeadersAndItsCppGetsAFileOfItsOwn() {
        fun bridge(line: String) = Bridge(listOf(line), emptyList(), emptyList(), emptyList(), emptyList())
        val cpp = model { it.copy(language = Language.CPP, compilerOptions = listOf("-std=c++17"), bridge = bridge("int f(void);")) }
        val objc = model {
            it.copy(
                language = Language.OBJCPP,
                compilerOptions = listOf("-std=c++17", "-DX"),
                cppDeclarations = listOf(CppDeclaration("Widget", CppKind.CLASS, HERE)),
                bridge = bridge("@class Kit;"),
                cppModel = cpp,
            )
        }
        val config = BackendConfig("gen/kit.def", mapOf(DefBackend.PACKAGE to listOf("a.kit")))
        assertEquals(emptyList(), backend.validate(objc, config))
        val (first, second) = backend.generate(objc, config)
        assertEquals("gen/kit.def" to "gen/kit_cpp.def", first.path to second.path)
        assertTrue("language = Objective-C\n" in first.content && "compilerOpts = -DX\n" in first.content, first.content)
        assertTrue(first.content.endsWith("---\n@class Kit;\n"), first.content)
        assertTrue("package = a.kit.cpp\ncompilerOpts = -std=c++17\n" in second.content, second.content)
        assertTrue(second.content.endsWith("---\n#include <a.h>\nint f(void);\n"), second.content)
    }

    @Test
    fun badPackageAndPlatformFlagsAreErrors() {
        val config = BackendConfig(
            "a.def",
            mapOf(DefBackend.PACKAGE to listOf("1bad"), DefBackend.PLATFORM_LINKER_OPT to listOf("-lz", "linux:-ldl")),
        )
        val messages = backend.validate(model(), config).map { it.message }
        assertEquals(2, messages.size, messages.toString())
        assertTrue(messages.any { "invalid Kotlin package name" in it })
        assertTrue(messages.any { "expects PLATFORM:FLAG" in it && "-lz" in it })
    }

    @Test
    fun outputIsDeterministic() {
        val config = BackendConfig("a.def", mapOf(DefBackend.LINKER_OPT to listOf("-lz")))
        assertEquals(generate(config), generate(config))
    }

    @Test
    fun unknownPlatformSuffixesAreWarningsWithASuggestion() {
        val config = BackendConfig(
            "a.def",
            mapOf(DefBackend.PLATFORM_LINKER_OPT to listOf("macos:-lz", "linx:-ldl", "linux_x64:-lm", "mingw:-lws2_32")),
        )
        val diagnostics = backend.validate(model(), config)
        assertEquals(listOf(Severity.WARNING, Severity.WARNING), diagnostics.map { it.severity }, diagnostics.toString())
        assertTrue(diagnostics.any { "'macos'" in it.message && "did you mean 'osx'" in it.message }, diagnostics.toString())
        assertTrue(diagnostics.any { "'linx'" in it.message && "did you mean 'linux'" in it.message }, diagnostics.toString())
    }

    @Test
    fun hostFlagsGoToTheHostPlatformAfterTheUsersFlags() {
        val config = BackendConfig(
            "a.def",
            mapOf(DefBackend.PLATFORM_LINKER_OPT to listOf("osx:-framework", "osx:Foundation"), DefBackend.LINKER_OPT to listOf("-lm")),
            HostFlags("osx", listOf("-I/opt/z/include"), listOf("-L/opt/z/lib", "-lz")),
        )
        val text = generate(config)
        assertTrue("compilerOpts.osx = -I/opt/z/include\n" in text, text)
        assertTrue("linkerOpts = -lm\n" in text, text)
        assertTrue("linkerOpts.osx = -framework Foundation -L/opt/z/lib -lz\n" in text, text)
    }

    @Test
    fun windowsOutputPathsGiveTheSamePackage() {
        assertTrue("package = zlib\n" in generate(BackendConfig("C:\\work\\out\\zlib.def", emptyMap())))
    }
}
