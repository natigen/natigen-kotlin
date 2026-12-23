package io.github.pyrlyn.natigen.config

import io.github.pyrlyn.natigen.defaultRegistry
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ConfigReaderTest {
    private fun read(text: String, path: String = "dir/natigen.toml") = ConfigReader(defaultRegistry()).read(path, text.trimIndent())

    private fun problems(text: String): List<String> = assertFailsWith<ConfigException> { read(text) }.problems

    @Test
    fun readsTopLevelKeysAndTheTableOfEachBackend() {
        val config = read(
            """
            # zlib bindings
            inputs = ["include/zlib.h"]
            output = 'build/zlib.def'
            backend = "def"
            target = "arm64-apple-macos14"
            include-dir = ["include", "/opt/z/include"]
            pkg-config = []

            [def]
            package = "org.zlib"
            linker-opt = ["-lz"]

            [jvm]
            library = ["z"]
            """,
        )
        assertEquals("dir/natigen.toml", config.path)
        assertEquals("dir", config.directory)
        assertEquals(listOf("include/zlib.h"), config.list(ConfigKeys.INPUTS))
        assertEquals("build/zlib.def", config.string(ConfigKeys.OUTPUT))
        assertEquals(listOf("include", "/opt/z/include"), config.list(ConfigKeys.INCLUDE_DIR))
        assertEquals(emptyList(), config.list(ConfigKeys.PKG_CONFIG))
        assertEquals(mapOf("package" to listOf("org.zlib"), "linker-opt" to listOf("-lz")), config.backends["def"])
        assertEquals(mapOf("library" to listOf("z")), config.backends["jvm"])
    }

    @Test
    fun unknownKeysAreErrorsWithTheirLineAndASuggestion() {
        val problems = problems(
            """
            inputs = ["a.h"]
            include-dirs = ["inc"]

            [def]
            linker-opts = ["-lz"]
            """,
        )
        assertEquals(2, problems.size, problems.toString())
        assertEquals("dir/natigen.toml:2: error: unknown key 'include-dirs' (did you mean 'include-dir'?)", problems[0])
        assertEquals("dir/natigen.toml:5: error: unknown key 'linker-opts' in [def] (did you mean 'linker-opt'?)", problems[1])
    }

    @Test
    fun valuesOfTheWrongTypeAreErrors() {
        val problems = problems(
            """
            inputs = "a.h"
            output = ["a.def"]
            include = [1, 2]
            [def]
            package = ["a", "b"]
            linker-opt = "-lz"
            """,
        )
        assertEquals(5, problems.size, problems.toString())
        assertTrue(problems[0].endsWith("'inputs' expects an array of strings"), problems[0])
        assertTrue(problems[1].endsWith("'output' expects a string"), problems[1])
        assertTrue(problems[3].endsWith("'package' in [def] expects a string"), problems[3])
        assertTrue(problems[4].endsWith("'linker-opt' in [def] expects an array of strings"), problems[4])
    }

    @Test
    fun unknownBackendsLanguagesAndTablesAreErrors() {
        val problems = problems(
            """
            backend = "kotlin"
            language = "rust"
            [deff]
            package = "x"
            """,
        )
        assertEquals(3, problems.size, problems.toString())
        assertTrue("unknown backend 'kotlin'; known: def, jvm" in problems[0], problems[0])
        assertTrue("'language' is one of c, c++, objective-c, objective-c++, not 'rust'" in problems[1], problems[1])
        assertTrue("unknown table [deff]" in problems[2] && "did you mean 'def'" in problems[2], problems[2])
    }

    @Test
    fun invalidTomlIsReportedWithTheFileName() {
        val problems = problems("inputs = [\"a.h\"\n[def")
        assertTrue(problems.single().startsWith("dir/natigen.toml: error: invalid TOML:"), problems.single())
    }

    @Test
    fun pathsResolveAgainstTheConfigDirectoryAndStayRelative() {
        assertEquals("inc", ConfigPaths.resolve("", "inc"))
        assertEquals("inc", ConfigPaths.resolve(".", "inc"))
        assertEquals("sub/inc", ConfigPaths.resolve("sub/", "inc"))
        assertEquals("/abs/inc", ConfigPaths.resolve("sub", "/abs/inc"))
        assertEquals("C:\\inc", ConfigPaths.resolve("sub", "C:\\inc"))
        assertEquals("C:/inc", ConfigPaths.resolve("sub", "C:/inc"))
        assertEquals("\\\\server\\inc", ConfigPaths.resolve("sub", "\\\\server\\inc"))
    }
}
