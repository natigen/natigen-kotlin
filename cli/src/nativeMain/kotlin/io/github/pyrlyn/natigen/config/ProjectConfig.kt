package io.github.pyrlyn.natigen.config

import io.github.pyrlyn.natigen.model.Language
import com.akuleshov7.ktoml.TomlInputConfig
import com.akuleshov7.ktoml.exceptions.TomlDecodingException
import com.akuleshov7.ktoml.parsers.TomlParser
import com.akuleshov7.ktoml.tree.nodes.TableType
import com.akuleshov7.ktoml.tree.nodes.TomlKeyValueArray
import com.akuleshov7.ktoml.tree.nodes.TomlKeyValuePrimitive
import com.akuleshov7.ktoml.tree.nodes.TomlNode
import com.akuleshov7.ktoml.tree.nodes.TomlStubEmptyNode
import com.akuleshov7.ktoml.tree.nodes.TomlTable
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlArray
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlBasicString
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlLiteralString
import com.akuleshov7.ktoml.tree.nodes.pairs.values.TomlValue
import io.github.pyrlyn.natigen.backend.BackendRegistry
import io.github.pyrlyn.natigen.text.Suggestions

/** natigen.toml could not be used; every problem is one line of [problems], `file:line: error: ...`. */
class ConfigException(val problems: List<String>) : Exception(problems.joinToString("\n"))

/**
 * A validated natigen.toml. [values] holds the top-level keys, [backends] the table of each
 * backend (`[def]`, `[jvm]`). Every value is a list: one element for string keys. Paths are as
 * written; [ConfigPaths] resolves them against [directory].
 */
data class ProjectConfig(
    val path: String,
    val directory: String,
    val values: Map<String, List<String>>,
    val backends: Map<String, Map<String, List<String>>>,
) {
    fun string(key: String): String? = values[key]?.singleOrNull()

    fun list(key: String): List<String> = values[key].orEmpty()
}

/**
 * The keys natigen.toml accepts. Each is the long name of a command-line option, so a setting
 * moves between the two without renaming; `inputs` stands for the positional HEADERS.
 */
object ConfigKeys {
    const val INPUTS = "inputs"
    const val OUTPUT = "output"
    const val BACKEND = "backend"
    const val TARGET = "target"
    const val SYSROOT = "sysroot"
    const val LIBCLANG = "libclang"
    const val LANGUAGE = "language"
    const val INCLUDE_DIR = "include-dir"
    const val DEFINE = "define"
    const val COMPILER_OPT = "compiler-opt"
    const val INCLUDE = "include"
    const val EXCLUDE = "exclude"
    const val PKG_CONFIG = "pkg-config"

    /** Read from the working directory unless `--config` names another file or `--no-config` is given. */
    const val FILE_NAME = "natigen.toml"

    val STRINGS = setOf(OUTPUT, BACKEND, TARGET, SYSROOT, LIBCLANG, LANGUAGE)
    val LISTS = setOf(INPUTS, INCLUDE_DIR, DEFINE, COMPILER_OPT, INCLUDE, EXCLUDE, PKG_CONFIG)

    /** Keys holding file system paths, resolved against the config file's directory. */
    val PATHS = setOf(INPUTS, OUTPUT, INCLUDE_DIR, SYSROOT, LIBCLANG)
}

/** Parses and validates natigen.toml against the keys of natigen and of every backend in [registry]. */
class ConfigReader(private val registry: BackendRegistry) {
    fun read(path: String, text: String): ProjectConfig {
        val file = try {
            TomlParser(TomlInputConfig.compliant()).parseString(text)
        } catch (e: TomlDecodingException) {
            throw ConfigException(listOf("$path: error: invalid TOML: ${e.message}"))
        }
        val problems = mutableListOf<String>()
        val values = mutableMapOf<String, List<String>>()
        val backends = mutableMapOf<String, Map<String, List<String>>>()
        for (node in file.children) {
            when (node) {
                is TomlTable -> readTable(node, path, backends, problems)
                is TomlStubEmptyNode -> Unit
                else -> valueOf(node)?.let { readTopLevel(node, it, path, values, problems) }
                    ?: run { problems += "$path:${node.lineNo}: error: unexpected ${node.name}" }
            }
        }
        if (problems.isNotEmpty()) throw ConfigException(problems)
        val directory = path.substringBeforeLast('/', missingDelimiterValue = "")
        return ProjectConfig(path, directory, values, backends)
    }

    private fun readTopLevel(node: TomlNode, value: TomlValue, path: String, values: MutableMap<String, List<String>>, problems: MutableList<String>) {
        val key = node.name
        val where = "$path:${node.lineNo}"
        val list = when (key) {
            in ConfigKeys.STRINGS -> string(value)?.let(::listOf) ?: run {
                problems += "$where: error: '$key' expects a string"
                return
            }
            in ConfigKeys.LISTS -> strings(value) ?: run {
                problems += "$where: error: '$key' expects an array of strings"
                return
            }
            else -> {
                val known = ConfigKeys.STRINGS + ConfigKeys.LISTS
                problems += "$where: error: unknown key '$key'${Suggestions.hint(key, known)}"
                return
            }
        }
        when {
            key == ConfigKeys.BACKEND && list.single() !in registry.ids ->
                problems += "$where: error: unknown backend '${list.single()}'; known: ${registry.ids.joinToString()}"
            key == ConfigKeys.LANGUAGE && list.single() !in LANGUAGES ->
                problems += "$where: error: 'language' is one of ${LANGUAGES.joinToString()}, not '${list.single()}'"
            else -> values[key] = list
        }
    }

    private fun readTable(table: TomlTable, path: String, backends: MutableMap<String, Map<String, List<String>>>, problems: MutableList<String>) {
        val where = "$path:${table.lineNo}"
        val name = table.fullTableKey.toString()
        val backend = registry[name]
        if (backend == null || table.type != TableType.PRIMITIVE) {
            problems += "$where: error: unknown table [$name]; tables are named after a backend: ${registry.ids.joinToString()}" +
                Suggestions.hint(name, registry.ids)
            return
        }
        val options = backend.options().associateBy { it.name }
        val values = mutableMapOf<String, List<String>>()
        for (child in table.children) {
            val value = valueOf(child)
            if (value == null) {
                if (child !is TomlStubEmptyNode) problems += "$path:${child.lineNo}: error: [$name] cannot hold the table [${child.name}]"
                continue
            }
            val key = child.name
            val option = options[key]
            if (option == null) {
                problems += "$path:${child.lineNo}: error: unknown key '$key' in [$name]${Suggestions.hint(key, options.keys)}"
                continue
            }
            val list = if (option.repeatable) strings(value) else string(value)?.let(::listOf)
            if (list == null) {
                problems += "$path:${child.lineNo}: error: '$key' in [$name] expects ${if (option.repeatable) "an array of strings" else "a string"}"
                continue
            }
            values[key] = list
        }
        backends[name] = values
    }

    private fun valueOf(node: TomlNode): TomlValue? = when (node) {
        is TomlKeyValuePrimitive -> node.value
        is TomlKeyValueArray -> node.value
        else -> null
    }

    private fun string(value: TomlValue): String? = when (value) {
        is TomlBasicString, is TomlLiteralString -> value.content as? String
        else -> null
    }

    private fun strings(value: TomlValue): List<String>? {
        val array = value as? TomlArray ?: return null
        val elements = array.content as? List<*> ?: return null
        return elements.map { element -> (element as? TomlValue)?.let(::string) ?: return null }
    }

    private companion object {
        val LANGUAGES = Language.entries.map { it.id }
    }
}

/**
 * Resolves the path keys of a config against its directory. A relative config path keeps the
 * result relative (`sub/natigen.toml` with `include-dir = ["inc"]` gives `sub/inc`), so
 * generated files do not gain machine-specific absolute paths.
 */
object ConfigPaths {
    fun resolve(directory: String, path: String): String = when {
        isAbsolute(path) || directory.isEmpty() || directory == "." -> path
        else -> "${directory.trimEnd('/')}/$path"
    }

    /** POSIX `/x` and Windows `C:\x`, `C:/x`, `\\server\x`. */
    fun isAbsolute(path: String): Boolean =
        path.startsWith("/") || path.startsWith("\\") || (path.length > 2 && path[0].isLetter() && path[1] == ':' && (path[2] == '\\' || path[2] == '/'))
}
