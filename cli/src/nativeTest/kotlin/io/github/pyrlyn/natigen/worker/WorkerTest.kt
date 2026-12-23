package io.github.pyrlyn.natigen.worker

import io.github.pyrlyn.natigen.ExitCode
import io.github.pyrlyn.natigen.backend.GeneratedFile
import io.github.pyrlyn.natigen.environment
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.Language
import io.github.pyrlyn.natigen.model.Severity
import io.github.pyrlyn.natigen.model.SourceLocation
import io.github.pyrlyn.natigen.readTextOrNull
import io.github.pyrlyn.natigen.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.fail

class WorkerTest {
    private val worker = Worker { inv -> Generated(0, listOf(GeneratedFile(inv.output, "headers=${inv.inputs}\n")), emptyList()) }

    private fun request(platforms: String, extra: String = "", version: String = "1") =
        """{"contract_version":$version,"base_dir":"/work/sdk","name":"z","output":"gen",$extra"platforms":$platforms}"""

    private fun run(input: String, w: Worker = worker, args: List<String> = listOf("--worker")): Pair<Int, Map<*, *>> {
        val result = w.run(args, input)
        assertTrue(result.response.endsWith("\n") && '\r' !in result.response, "response is not LF-terminated")
        val doc = Json.parse(result.response) as Map<*, *>
        assertEquals(1L, doc["contract_version"])
        val files = doc["files"] as List<*>
        val diagnostics = doc["diagnostics"] as List<*>
        if (result.exitCode != 0) {
            assertTrue(files.isEmpty(), "files on failure")
            assertTrue(diagnostics.any { (it as Map<*, *>)["severity"] == "error" }, "no error diagnostic on failure")
        }
        return result.exitCode to doc
    }

    private fun message(doc: Map<*, *>) = ((doc["diagnostics"] as List<*>).first() as Map<*, *>)["message"] as String

    @Test
    fun validRequestProducesOneFilePerPlatform() {
        val (code, doc) = run(request("""{"linux":{"driver":"c","headers":["include/z.h"],"compiler_options":["-DZ"],"sysroot":"/sdk"},"macos":{"driver":"jvm","headers":["/abs/z.h"],"framework_paths":["fw"]}}"""))
        assertEquals(0, code)
        val files = (doc["files"] as List<*>).map { (it as Map<*, *>)["path"] to it["content"] }
        assertEquals(
            listOf("gen/macos/z.java" to "headers=[/abs/z.h]\n", "gen/linux/z.def" to "headers=[/work/sdk/include/z.h]\n").sortedBy { it.first },
            files.sortedBy { it.first.toString() },
        )
    }

    @Test
    fun invocationCarriesTheMappedFields() {
        var seen: io.github.pyrlyn.natigen.Invocation? = null
        val w = Worker { seen = it; Generated(0, emptyList(), emptyList()) }
        run(request("""{"linux":{"driver":"c","headers":["a.h"],"compiler_options":["-DX"],"framework_paths":["fw"],"sysroot":"sdk"}}"""), w)
        val inv = seen ?: fail("not called")
        assertEquals("def", inv.backend)
        assertEquals(listOf("-F/work/sdk/fw", "-DX"), inv.compilerOptions)
        assertEquals("/work/sdk/sdk", inv.sysroot)
    }

    @Test
    fun windowsIsParsedForKotlinNativeMingwX64UnlessTheOptionsNameATarget() {
        val seen = mutableListOf<io.github.pyrlyn.natigen.Invocation>()
        val w = Worker { seen += it; Generated(0, emptyList(), emptyList()) }
        run(request("""{"windows":{"driver":"c","headers":["a.h"]},"linux":{"driver":"c","headers":["a.h"]},"macos":{"driver":"c","headers":["a.h"]}}"""), w)
        assertEquals(listOf("macos" to null, "windows" to "x86_64-w64-mingw32", "linux" to null), seen.map { it.output.split("/")[1] to it.target })
        seen.clear()
        run(request("""{"windows":{"driver":"c","headers":["a.h"],"compiler_options":["--target=x86_64-pc-windows-msvc"]}}"""), w)
        assertEquals(null, seen.single().target, "an explicit target in compiler_options wins")
    }

    @Test
    fun objcIsParsedAsObjectiveCForKotlinNativesDeploymentTargets() {
        val seen = mutableListOf<io.github.pyrlyn.natigen.Invocation>()
        val w = Worker { seen += it; Generated(0, emptyList(), emptyList()) }
        run(request("""{"ios":{"driver":"objc","headers":["a.h"]},"macos":{"driver":"objc","headers":["a.h"]}}"""), w)
        assertEquals(listOf("gen/ios/z.def" to "arm64-apple-ios15.0", "gen/macos/z.def" to "arm64-apple-macos12.0"), seen.map { it.output to it.target })
        assertEquals(listOf<Language?>(Language.OBJC, Language.OBJC), seen.map { it.language })
        seen.clear()
        run(request("""{"macos":{"driver":"objc","headers":["a.h"],"compiler_options":["--target=arm64-apple-macos14.0"]}}"""), w)
        assertEquals(null, seen.single().target, "an explicit target in compiler_options wins")
    }

    @Test
    fun cppHeadersAndTheLanguageOptionChooseTheLanguage() {
        fun language(driver: String, header: String, options: String = ""): Pair<Language?, List<String>> {
            var seen: io.github.pyrlyn.natigen.Invocation? = null
            val w = Worker { seen = it; Generated(0, emptyList(), emptyList()) }
            assertEquals(0, run(request("""{"macos":{"driver":"$driver","headers":["$header"],"compiler_options":[$options]}}"""), w).first)
            return (seen ?: fail("not called")).let { it.language to it.compilerOptions }
        }
        assertEquals(Language.OBJCPP to emptyList(), language("objc", "a.hh"))
        assertEquals(Language.OBJCPP to listOf("-DX"), language("objc", "a.h", """"-x","objective-c++","-DX""""))
        assertEquals(Language.CPP to listOf("-DX"), language("c", "a.h", """"-DX","-xc++-header""""))
        assertEquals(null to emptyList(), language("c", "a.hpp"), "the generator detects C++ by itself")
    }

    @Test
    fun wrapperOffKeepsCppOutOfTheResult() {
        val seen = mutableListOf<Boolean>()
        val w = Worker { seen += it.bridge; Generated(0, emptyList(), emptyList()) }
        for (field in listOf("", ""","wrapper":"auto"""", ""","wrapper":"off"""")) run(request("""{"linux":{"driver":"c","headers":["a.hpp"]$field}}"""), w)
        assertEquals(listOf(true, true, false), seen)
    }

    @Test
    fun badRequestsExitTwo() {
        val cases = mapOf(
            "invalid json" to "{",
            "empty" to "",
            "not an object" to "[]",
            "bom" to "\uFEFF" + request("{}"),
            "trailing data" to request("{}") + "{}",
            "duplicate key" to """{"name":"a","name":"b"}""",
            "wrong contract_version" to request("{}", version = "2"),
            "missing name" to """{"contract_version":1,"base_dir":"/w","output":"gen","platforms":{}}""",
            "missing platforms" to """{"contract_version":1,"base_dir":"/w","name":"z","output":"gen"}""",
            "relative base_dir" to """{"contract_version":1,"base_dir":"w","name":"z","output":"gen","platforms":{}}""",
            "escaping output" to """{"contract_version":1,"base_dir":"/w","name":"z","output":"../x","platforms":{}}""",
            "unknown field" to request("{}", extra = "\"extra\":1,"),
            "unknown platform" to request("""{"beos":{"driver":"c"}}"""),
            "unknown driver" to request("""{"linux":{"driver":"rust","headers":["a.h"]}}"""),
            "unknown platform field" to request("""{"linux":{"driver":"c","headers":["a.h"],"color":"red"}}"""),
            "headers not strings" to request("""{"linux":{"driver":"c","headers":[1]}}"""),
            "unknown wrapper" to request("""{"linux":{"driver":"c","headers":["a.h"],"wrapper":"yes"}}"""),
            "objc reads C++" to request("""{"macos":{"driver":"objc","headers":["a.h"],"compiler_options":["-xc++"]}}"""),
            "no headers" to request("""{"linux":{"driver":"c"}}"""),
            "deep nesting" to "[".repeat(10_000),
            "huge garbage" to "x".repeat(4 shl 20),
        )
        for ((name, input) in cases) {
            val (code, doc) = run(input)
            assertEquals(ExitCode.USAGE.code, code, "$name: ${message(doc)}")
        }
    }

    @Test
    fun unsupportedDriversAndFieldsExitThreeAndNameThem() {
        val cases = mapOf(
            "objc" to request("""{"linux":{"driver":"objc","headers":["a.h"]}}"""),
            "swift" to request("""{"ios":{"driver":"swift"}}"""),
            "include" to request("""{"linux":{"driver":"c","headers":["a.h"],"include":{"functions":["z_*"]}}}"""),
            "deps" to request("""{"linux":{"driver":"c","headers":["a.h"],"deps":{"pkg_config":["zlib"]}}}"""),
            "facade" to request("""{"linux":{"driver":"c","headers":["a.h"]}}""", extra = "\"facade\":{\"library\":\"lib/z.dart\"},"),
            "fixups" to request("""{"linux":{"driver":"c","headers":["a.h"]}}""", extra = "\"fixups\":[],"),
            "verify" to request("""{"linux":{"driver":"c","headers":["a.h"]}}""", extra = "\"verify\":{},"),
            "wrapper" to request("""{"linux":{"driver":"c","headers":["a.h"],"wrapper":"only"}}"""),
            "wrapper is not supported" to request("""{"linux":{"driver":"jvm","headers":["a.h"],"wrapper":"off"}}"""),
            "language" to request("""{"linux":{"driver":"c","headers":["a.h"],"compiler_options":["-x","cuda"]}}"""),
            "no driver" to request("""{"linux":{"headers":["a.h"]}}"""),
        )
        for ((name, input) in cases) {
            val (code, doc) = run(input)
            assertEquals(ExitCode.UNSUPPORTED.code, code, name)
            assertTrue(name in message(doc) || name == "no driver", "$name: ${message(doc)}")
        }
    }

    @Test
    fun anythingButWorkerFlagIsRefused() {
        for (args in listOf(emptyList(), listOf("--help"), listOf("--worker", "x"), listOf("a.h", "-o", "a.def"))) {
            assertEquals(ExitCode.USAGE.code, run(request("{}"), args = args).first, "$args")
        }
    }

    @Test
    fun generatorFailuresKeepTheirCodeAndRelativeLocations() {
        val w = Worker { Generated(4, emptyList(), listOf(Diagnostic(Severity.ERROR, "expected ';'", SourceLocation("/work/sdk/include/a.h", 3, 7)))) }
        val (code, doc) = run(request("""{"linux":{"driver":"c","headers":["include/a.h"]}}"""), w)
        assertEquals(4, code)
        val d = (doc["diagnostics"] as List<*>).first() as Map<*, *>
        assertEquals(listOf("include/a.h", 3L, 7L), listOf(d["file"], d["line"], d["column"]))
    }

    @Test
    fun generatorCrashBecomesInternalError() {
        val w = Worker { error("boom") }
        assertEquals(EXIT_INTERNAL, run(request("""{"linux":{"driver":"c","headers":["a.h"]}}"""), w).first)
    }

    @Test
    fun jsonRoundTrip() {
        val text = """{"a":[1,-2.5e3,true,false,null,"q\"\\\n\u0001é"],"b":{}}"""
        assertEquals(Json.parse(text), Json.parse(Json.write(Json.parse(text))))
    }

    /** The vendored schema and the worker agree on every field and driver name. */
    @Test
    fun vendoredSchemaMatchesTheWorker() {
        val root = environment("NATIGEN_FIXTURES")?.removeSuffix("/fixtures") ?: fail("NATIGEN_FIXTURES is not set")
        val schema = Json.parse(readTextOrNull("$root/contract/request.schema.json") ?: fail("no vendored schema")) as Map<*, *>
        assertEquals(WorkerRequest.TOP_LEVEL, (schema["properties"] as Map<*, *>).keys)
        assertEquals(WorkerRequest.REQUIRED, schema["required"])
        val platform = (schema["\$defs"] as Map<*, *>)["platform"] as Map<*, *>
        val fields = platform["properties"] as Map<*, *>
        assertEquals(WorkerRequest.PLATFORM_FIELDS, fields.keys)
        assertEquals(WorkerRequest.DRIVERS, ((fields["driver"] as Map<*, *>)["enum"] as List<*>).toSet())
    }

    /** The real pipeline: libclang parses a header and the def backend writes the .def. */
    @Test
    fun realGenerationWithLibclang() {
        val dir = "/tmp/natigen-worker-test"
        writeText("$dir/include/z.h", "int z_add(int a, int b);\n")
        val (code, doc) = run(request("""{"linux":{"driver":"c","headers":["include/z.h"]}}""").replace("/work/sdk", dir), Worker())
        assertEquals(0, code, doc.toString())
        val file = (doc["files"] as List<*>).single() as Map<*, *>
        assertEquals("gen/linux/z.def", file["path"])
        assertTrue("headers = z.h" in (file["content"] as String), file["content"].toString())
    }

    /**
     * A Win32 API header parsed against Kotlin/Native's MinGW-w64 sysroot. Runs only where that
     * sysroot is installed (any Kotlin/Native mingwX64 build downloads it); prints why otherwise.
     */
    @Test
    fun realWindowsGenerationWithTheKotlinNativeMingwSysroot() {
        val konan = environment("KONAN_DATA_DIR") ?: environment("HOME")?.let { "$it/.konan" } ?: return
        val sysroot = listOf(3, 2, 1).map { "$konan/dependencies/msys2-mingw-w64-x86_64-$it" }
            .firstOrNull { readTextOrNull("$it/x86_64-w64-mingw32/include/tlhelp32.h") != null }
        if (sysroot == null) {
            println("skipped: no Kotlin/Native MinGW-w64 sysroot under $konan/dependencies")
            return
        }
        val header = "$sysroot/x86_64-w64-mingw32/include/tlhelp32.h"
        val dir = "/tmp/natigen-worker-windows-test"
        val (code, doc) = run(
            request("""{"windows":{"driver":"c","headers":["$header"],"compiler_options":["-include","windows.h","-DUNICODE"]}}""").replace("/work/sdk", dir),
            Worker(),
        )
        assertEquals(0, code, doc.toString())
        val file = (doc["files"] as List<*>).single() as Map<*, *>
        assertEquals("gen/windows/z.def", file["path"])
        val content = file["content"] as String
        assertTrue("headers = windows.h tlhelp32.h\n" in content, content)
        assertTrue("headerFilter = tlhelp32.h\n" in content, "windows.h and the CRT must stay out of headerFilter: $content")
        assertTrue("compilerOpts = -DUNICODE" in content && "-include" !in content, content)
    }
}
