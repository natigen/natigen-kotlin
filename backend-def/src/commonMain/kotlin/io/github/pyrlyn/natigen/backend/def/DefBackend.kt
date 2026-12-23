package io.github.pyrlyn.natigen.backend.def

import io.github.pyrlyn.natigen.backend.Backend
import io.github.pyrlyn.natigen.backend.BackendConfig
import io.github.pyrlyn.natigen.backend.BackendOption
import io.github.pyrlyn.natigen.backend.GeneratedFile
import io.github.pyrlyn.natigen.bridge.Bridge
import io.github.pyrlyn.natigen.discovery.CompilerFlags
import io.github.pyrlyn.natigen.discovery.FrameworkHeader
import io.github.pyrlyn.natigen.model.ApiModel
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.FunctionDecl
import io.github.pyrlyn.natigen.model.HeaderRole
import io.github.pyrlyn.natigen.model.NamedKind
import io.github.pyrlyn.natigen.model.Severity
import io.github.pyrlyn.natigen.model.TypeRef
import io.github.pyrlyn.natigen.text.Suggestions

/**
 * Writes a `.def` file for Kotlin/Native cinterop, which binds C and Objective-C only. C++ reaches it
 * through the C functions of [ApiModel.bridge], written into the body of the file; without a bridge
 * C++ constructs are errors.
 */
class DefBackend : Backend {
    override val id: String = "def"

    override fun options(): List<BackendOption> = listOf(
        BackendOption(PACKAGE, "Kotlin package of the bindings (default: the output file name)", "PKG", repeatable = false),
        BackendOption(LINKER_OPT, "Linker flag for all platforms (linkerOpts)", "FLAG", repeatable = true),
        BackendOption(PLATFORM_COMPILER_OPT, "Compiler flag for one platform, e.g. osx:-DMAC (compilerOpts.osx)", "PLATFORM:FLAG", repeatable = true),
        BackendOption(PLATFORM_LINKER_OPT, "Linker flag for one platform, e.g. linux:-ldl (linkerOpts.linux)", "PLATFORM:FLAG", repeatable = true),
        BackendOption(STATIC_LIBRARY, "Static library to embed in the klib (staticLibraries)", "FILE", repeatable = true),
        BackendOption(LIBRARY_PATH, "Directory to search for static libraries (libraryPaths)", "DIR", repeatable = true),
        BackendOption(DOCUMENTATION, "Header documentation: kotlin or markdown (def), javadoc (jvm), or off", "FORMAT", repeatable = false),
        BackendOption(EXCLUDE_FUNCTION, "Function to leave out of the bindings (excludedFunctions)", "NAME", repeatable = true),
    )

    override fun validate(model: ApiModel, config: BackendConfig): List<Diagnostic> = buildList {
        val documentation = config.single(DOCUMENTATION)
        if (documentation != null && documentation !in listOf("kotlin", "markdown", "off")) {
            add(Diagnostic(Severity.ERROR, "--$DOCUMENTATION expects kotlin, markdown or off"))
        }
        if (documentation == "kotlin") {
            for (function in documentedFunctions(model, config).filterNot(KotlinDocumentation::supported)) {
                add(Diagnostic(Severity.WARNING, "function '${function.name}' has documentation but no safe Kotlin facade mapping; raw binding unchanged", function.location))
            }
        }
        val bridge = model.bridge
        if (bridge != null) addAll(bridge.diagnostics + model.cppModel?.bridge?.diagnostics.orEmpty())
        for (declaration in if (bridge == null) model.cppDeclarations else emptyList()) {
            val message = "${declaration.kind.description} '${declaration.name}' is not supported: cinterop binds C only; " +
                "expose it through an extern \"C\" API or parse the header as C with --language c"
            add(Diagnostic(Severity.ERROR, message, declaration.location))
        }
        val packageName = packageName(model, config)
        if (!PACKAGE_NAME.matches(packageName)) add(Diagnostic(Severity.ERROR, "invalid Kotlin package name: '$packageName'"))
        for (option in listOf(PLATFORM_COMPILER_OPT, PLATFORM_LINKER_OPT)) {
            config.all(option).filter { platformFlag(it) == null }.forEach {
                add(Diagnostic(Severity.ERROR, "--$option expects PLATFORM:FLAG (e.g. osx:-lfoo), got '$it'"))
            }
            config.all(option).mapNotNull(::platformFlag).map { it.first }.distinct().filter { it !in PLATFORMS }.forEach { platform ->
                val hint = PLATFORM_ALIASES[platform]?.let { " (did you mean '$it'?)" } ?: Suggestions.hint(platform, PLATFORMS)
                add(Diagnostic(Severity.WARNING, "--$option: cinterop knows no platform '$platform' and will ignore its flags$hint"))
            }
        }
        // A bridge leaves out what cannot be bound and says so itself.
        if (bridge != null) return@buildList
        addAll(ObjCDiagnostics.of(model))
        for (function in unbindable(model)) {
            add(Diagnostic(Severity.WARNING, "function '${function.name}' uses a type cinterop cannot bind; added to excludedFunctions", function.location))
        }
    }

    override fun generate(model: ApiModel, config: BackendConfig): List<GeneratedFile> {
        val projectHeaders = model.headers.filter { it.role != HeaderRole.SYSTEM }
        val namedEnums = model.enums.filter { it.name.isNotEmpty() && it.constants.isNotEmpty() }
        val (flagEnums, plainEnums) = namedEnums.partition(EnumStyle::isFlagSet)
        val (forcedIncludes, compilerOptions) = splitForcedIncludes(model.compilerOptions)
        val objc = model.language.isObjC
        model.bridge?.let { bridge ->
            return listOf(GeneratedFile(config.output, bridged(model, bridge, packageName(model, config), config))) +
                listOfNotNull(cppFile(model, config))
        }
        val def = DefFile(
            language = "Objective-C".takeIf { objc },
            headers = forcedIncludes + projectHeaders.filter { it.role == HeaderRole.INPUT }.map { it.includeName },
            headerFilter = projectHeaders.map { it.includeName }.distinct().sorted(),
            packageName = packageName(model, config),
            compilerOptions = compilerOptions,
            platformCompilerOptions = withHost(platformFlags(config.all(PLATFORM_COMPILER_OPT)), config.hostFlags.platform, config.hostFlags.compilerOptions),
            linkerOptions = config.all(LINKER_OPT) + if (objc) frameworkOptions(model) else emptyList(),
            platformLinkerOptions = withHost(platformFlags(config.all(PLATFORM_LINKER_OPT)), config.hostFlags.platform, config.hostFlags.linkerOptions),
            staticLibraries = config.all(STATIC_LIBRARY).distinct().sorted(),
            libraryPaths = config.all(LIBRARY_PATH).distinct(),
            excludedFunctions = (config.all(EXCLUDE_FUNCTION) + unbindable(model).map { it.name }).distinct().sorted(),
            // NS_ENUM and NS_OPTIONS say what they are, and cinterop reads that; guessing from values
            // would turn a two-flag NS_OPTIONS into an enum class.
            strictEnums = if (objc) emptyList() else plainEnums.map { it.name }.sorted(),
            nonStrictEnums = if (objc) emptyList() else flagEnums.map { it.name }.sorted(),
        )
        return buildList {
            add(GeneratedFile(config.output, DefWriter.write(def)))
            when (config.single(DOCUMENTATION)) {
                "kotlin" -> {
                    val functions = documentedFunctions(model, config).filter(KotlinDocumentation::supported)
                    add(GeneratedFile(config.output + ".kt", KotlinDocumentation.write(def.packageName, functions)))
                }
                "markdown" -> add(GeneratedFile(config.output + ".md", ApiDocumentation.write(model, def.excludedFunctions.toSet())))
            }
        }
    }

    /**
     * The headers go into the body: cinterop would try to bind the C++ in `headers`. A filter that
     * matches no header keeps their declarations out, and the shim repeats what C can use as it is.
     */
    private fun bridged(model: ApiModel, bridge: Bridge, packageName: String, config: BackendConfig): String {
        val objc = model.language.isObjC
        val (forcedIncludes, options) = splitForcedIncludes(model.compilerOptions)
        val includes = forcedIncludes + model.headers.filter { it.role == HeaderRole.INPUT }.map { it.includeName }
        val (flagEnums, plainEnums) = bridge.enums.filter { it.constants.isNotEmpty() }.partition { bridge.flagEnums?.contains(it.name) ?: EnumStyle.isFlagSet(it) }
        val platformOptions = platformFlags(config.all(PLATFORM_COMPILER_OPT))
        val libraryFamilies = if (objc) emptyList() else APPLE_FAMILIES
        val def = DefFile(
            language = if (objc) "Objective-C" else "C++",
            headers = emptyList(),
            headerFilter = listOf(NO_HEADERS),
            packageName = packageName,
            compilerOptions = if (objc) CompilerFlags(options).withoutCpp else options,
            platformCompilerOptions = withHost(
                (platformOptions.keys + libraryFamilies).associateWith { (if (it in libraryFamilies) LIBCXX else emptyList()) + platformOptions[it].orEmpty() },
                config.hostFlags.platform,
                config.hostFlags.compilerOptions,
            ),
            linkerOptions = config.all(LINKER_OPT) + if (objc) frameworkOptions(model) else emptyList(),
            platformLinkerOptions = withHost(platformFlags(config.all(PLATFORM_LINKER_OPT)), config.hostFlags.platform, config.hostFlags.linkerOptions),
            staticLibraries = config.all(STATIC_LIBRARY).distinct().sorted(),
            libraryPaths = config.all(LIBRARY_PATH).distinct(),
            excludedFunctions = config.all(EXCLUDE_FUNCTION).distinct().sorted(),
            strictEnums = plainEnums.map { it.name }.distinct().sorted(),
            nonStrictEnums = flagEnums.map { it.name }.distinct().sorted(),
            // Objective-C cannot read the Objective-C++ headers; the bridge repeats what they declare.
            body = (if (objc) "" else includes.joinToString("") { "#include <$it>\n" }) + bridge.render(),
        )
        return DefWriter.write(def)
    }

    /** The C++ behind Objective-C++ headers, in a file and a package of its own next to the main one. */
    private fun cppFile(model: ApiModel, config: BackendConfig): GeneratedFile? {
        val cpp = model.cppModel ?: return null
        val bridge = cpp.bridge ?: return null
        val path = config.output.removeSuffix(DEF_EXTENSION) + "_cpp$DEF_EXTENSION"
        return GeneratedFile(path, bridged(cpp, bridge, packageName(model, config) + ".cpp", config))
    }

    /** Links the frameworks the input headers belong to, found where the headers were. */
    private fun frameworkOptions(model: ApiModel): List<String> {
        val names = model.headers.filter { it.role == HeaderRole.INPUT }.mapNotNull { FrameworkHeader.parse(it.path)?.linkName }.distinct()
        if (names.isEmpty()) return emptyList()
        return CompilerFlags(model.compilerOptions).frameworkDirectories.map { "-F$it" } + names.flatMap { listOf("-framework", it) }
    }

    /**
     * `-include windows.h` makes clang read a prerequisite header before the inputs; Win32 headers
     * such as `tlhelp32.h` need it. cinterop aborts on `-include` in `compilerOpts` (Kotlin/Native
     * 2.5.0, mingw_x64), so a forced include becomes a leading `headers` entry instead: the same
     * translation unit, and it stays out of `headerFilter`, so its declarations are not bound again.
     */
    private fun splitForcedIncludes(options: List<String>): Pair<List<String>, List<String>> {
        val forced = mutableListOf<String>()
        val rest = mutableListOf<String>()
        var i = 0
        while (i < options.size) {
            val option = options[i]
            when {
                option == FORCED_INCLUDE && i + 1 < options.size -> { forced += options[i + 1]; i++ }
                option.startsWith(FORCED_INCLUDE) && option.length > FORCED_INCLUDE.length && !option.startsWith("-include-") ->
                    forced += option.removePrefix(FORCED_INCLUDE)
                else -> rest += option
            }
            i++
        }
        return forced to rest
    }

    private fun documentedFunctions(model: ApiModel, config: BackendConfig): List<FunctionDecl> {
        val excluded = (config.all(EXCLUDE_FUNCTION) + unbindable(model).map { it.name }).toSet()
        return model.functions.filter { it.documentation != null && it.name !in excluded }
    }

    private fun packageName(model: ApiModel, config: BackendConfig): String =
        config.single(PACKAGE) ?: defaultPackage(config.outputFileName.substringBefore('.').ifEmpty { model.language.id })

    /** Host-only flags (pkg-config) go after the user's flags for the same platform. */
    private fun withHost(flags: Map<String, List<String>>, platform: String, host: List<String>): Map<String, List<String>> {
        if (host.isEmpty()) return flags
        return flags + (platform to (flags[platform].orEmpty() + host).distinct())
    }

    /** Functions with a parameter or result type that cinterop rejects, seen through typedef chains. */
    private fun unbindable(model: ApiModel): List<FunctionDecl> = model.functions.filter { function ->
        (function.parameters.map { it.type } + function.result).any {
            if (model.language.isObjC) ObjCDiagnostics.isDropped(it, model) else unsupported(it, model, mutableSetOf())
        }
    }

    private fun unsupported(type: TypeRef, model: ApiModel, seen: MutableSet<String>): Boolean = when (type) {
        is TypeRef.Named -> type.kind == NamedKind.TYPEDEF && seen.add(type.name) &&
            model.typedef(type.name)?.let { unsupported(it.target, model, seen) } == true
        is TypeRef.Pointer -> unsupported(type.pointee, model, seen)
        is TypeRef.Array -> unsupported(type.element, model, seen)
        is TypeRef.Function -> (type.parameters + type.result).any { unsupported(it, model, seen) }
        is TypeRef.Block -> unsupported(type.signature, model, seen)
        is TypeRef.Unsupported -> true
        TypeRef.Void, TypeRef.Bool, is TypeRef.Integer, is TypeRef.Floating, is TypeRef.InlineRecord,
        is TypeRef.ObjCObject, is TypeRef.Vector128 -> false
    }

    private fun platformFlags(values: List<String>): Map<String, List<String>> = values.mapNotNull(::platformFlag)
        .groupBy({ it.first }, { it.second })

    private fun platformFlag(value: String): Pair<String, String>? {
        val platform = value.substringBefore(':', missingDelimiterValue = "")
        val flag = value.substringAfter(':', missingDelimiterValue = "")
        return (platform to flag).takeIf { PLATFORM.matches(platform) && flag.isNotEmpty() }
    }

    companion object {
        private const val FORCED_INCLUDE = "-include"
        private const val DEF_EXTENSION = ".def"
        private const val NO_HEADERS = "natigen-shim-only"

        /** cinterop does not look for the C++ standard library of an Apple SDK by itself. */
        private val APPLE_FAMILIES = listOf("osx", "ios", "tvos", "watchos")
        private val LIBCXX = listOf("-iwithsysroot", "/usr/include/c++/v1")
        const val PACKAGE = "package"
        const val LINKER_OPT = "linker-opt"
        const val PLATFORM_COMPILER_OPT = "platform-compiler-opt"
        const val PLATFORM_LINKER_OPT = "platform-linker-opt"
        const val STATIC_LIBRARY = "static-library"
        const val LIBRARY_PATH = "library-path"
        const val DOCUMENTATION = "documentation"
        const val EXCLUDE_FUNCTION = "exclude-function"

        private val PACKAGE_NAME = Regex("""[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*""")
        private val PLATFORM = Regex("""[a-z][a-z0-9_]*""")

        /** Platform suffixes cinterop reads: target families, then Kotlin/Native target names. */
        val PLATFORMS = listOf(
            "osx", "ios", "tvos", "watchos", "linux", "mingw", "android",
            "macos_x64", "macos_arm64", "ios_arm64", "ios_x64", "ios_simulator_arm64",
            "tvos_arm64", "tvos_x64", "tvos_simulator_arm64",
            "watchos_arm32", "watchos_arm64", "watchos_x64", "watchos_simulator_arm64", "watchos_device_arm64",
            "linux_x64", "linux_arm64", "linux_arm32_hfp", "mingw_x64",
            "android_x86", "android_x64", "android_arm32", "android_arm64",
        )
        private val PLATFORM_ALIASES = mapOf("macos" to "osx", "darwin" to "osx", "windows" to "mingw", "win32" to "mingw", "win" to "mingw")

        /** `libfoo-2.0` -> `libfoo_2_0`; a leading digit gets an underscore. */
        internal fun defaultPackage(stem: String): String {
            val cleaned = stem.lowercase().map { if (it.isLetterOrDigit()) it else '_' }.joinToString("")
            return if (cleaned.first().isDigit()) "_$cleaned" else cleaned
        }
    }
}
