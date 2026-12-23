package io.github.pyrlyn.natigen.bridge

import io.github.pyrlyn.natigen.model.ApiModel
import io.github.pyrlyn.natigen.model.CppApi
import io.github.pyrlyn.natigen.model.CppBase
import io.github.pyrlyn.natigen.model.CppEnum
import io.github.pyrlyn.natigen.model.CppFunction
import io.github.pyrlyn.natigen.model.CppFunctionKind
import io.github.pyrlyn.natigen.model.CppName
import io.github.pyrlyn.natigen.model.CppParameter
import io.github.pyrlyn.natigen.model.CppPassing
import io.github.pyrlyn.natigen.model.CppRecord
import io.github.pyrlyn.natigen.model.CppType
import io.github.pyrlyn.natigen.model.CppVariable
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.EnumDecl
import io.github.pyrlyn.natigen.model.IntegerKind
import io.github.pyrlyn.natigen.model.Severity
import io.github.pyrlyn.natigen.model.SourceLocation
import io.github.pyrlyn.natigen.model.TypeRef

/**
 * Builds the [Bridge] of a C++ [ApiModel].
 *
 * Ownership: a class returned by value or in a `std::unique_ptr` is a new object the caller frees
 * with `<Class>_free`; pointers and references are borrowed. Returned strings are copies the caller
 * frees with `natigen_free`. Plain structs go through pointers, because cinterop cannot pass them by
 * value in C++ mode. An exception ends the call with a zero result, and
 * `natigen_last_error()` returns its text once.
 */
class CppBridge private constructor(private val model: ApiModel, private val api: CppApi) {
    private val records = api.records.associateBy { it.name.qualified }
    private val enums = api.enums.mapNotNull { enum -> enum.name?.let { it.qualified to enum } }.toMap()
    private val usedNames = RESERVED_NAMES.toMutableSet().apply {
        for (declarations in listOf(model.functions, model.records, model.enums, model.typedefs, model.macros)) addAll(declarations.map { it.name })
    }
    private val diagnostics = api.skipped.toMutableList()
    private val items = mutableListOf<BridgeItem>()

    /** A function of the shim before it has its final name. */
    private class Pending(val base: String, val suffix: String, val subject: String?, val location: SourceLocation, val code: (String) -> String)

    /** A C parameter and the C++ expression that uses it. */
    private class Argument(val declaration: String, val expression: String)

    /** How a C++ result leaves the shim: [type] is what C sees, [statement] turns the call into it. */
    private class Result(val type: String, val out: String? = null, val statement: (String) -> String)

    private fun build(): Bridge {
        val pending = api.functions.filter { it.kind != CppFunctionKind.EXTERN_C || !redeclare(it) }.mapNotNull(::function) +
            api.records.flatMap(::members) + api.variables.flatMap(::accessors)
        val overloaded = pending.groupingBy { it.base }.eachCount().filterValues { it > 1 }.keys
        for (function in pending) {
            val name = if (function.base in overloaded && function.suffix.isNotEmpty()) "${function.base}_${function.suffix}" else function.base
            items += BridgeItem(function.code(unique(name)), function.subject, function.location)
        }
        val text = items.joinToString("\n") { it.code }
        val copies = "Natigen::copy" in text
        val calls = "Natigen::run" in text
        val service = buildList {
            if (calls) add("static const char *natigen_last_error(void) { const bool failed = Natigen::failed(); Natigen::failed() = false; return failed ? Natigen::error().c_str() : nullptr; }")
            if (copies) add("static void natigen_free(void *memory) { std::free(memory); }")
        }
        val mirrored = api.enums.filterNot { it.isC }
        return Bridge(
            prologue = buildList {
                if (calls) addAll(listOf("exception", "string"))
                if (copies) addAll(listOf("cstdlib", "cstring"))
                if ("std::string_view" in text) add("string_view")
                if ("Natigen::own" in text) add("memory")
                if (mirroredRecords().isNotEmpty()) add("cstddef")
            }.sorted().map { "#include <$it>" } +
                (if (calls) helper(copies, owns = "Natigen::own" in text) else emptyList()) + "extern \"C\" {" + service,
            items = types(mirrored) + items,
            epilogue = macros() + "}",
            enums = model.enums.filter { it.name.isNotEmpty() } + mirrored.mapNotNull(::enumDeclaration),
            diagnostics = diagnostics.toList(),
        )
    }

    // Types

    private fun mirroredRecords() = api.records.filter { it.isValue && !it.name.isGlobal && it.complete }

    private fun types(mirrored: List<CppEnum>): List<BridgeItem> = buildList {
        fun add(code: String, subject: String?, location: SourceLocation) = add(BridgeItem(code, subject, location))
        for (record in api.records.filterNot { it.isValue }) add("struct ${record.cName};", "C++ class '${record.name.qualified}'", record.location)
        // A redeclaration in the body is what makes cinterop bind a type from a header it does not filter in.
        for (record in api.records.filter { it.isValue && it.name.isGlobal }) add("typedef ${record.cName} ${record.cName};", "${record.keyword} '${record.cName}'", record.location)
        for (enum in api.enums.filter { it.isC }) enum.name?.let { add("typedef ${it.qualified} ${it.qualified};", "enum '${it.qualified}'", enum.location) }
        for (enum in mirrored) {
            val constants = enum.constants.joinToString(", ") { "${constantName(enum, it.name)} = ${literal(it.value, enum.integerType)}" }
            val integer = CDeclarator.declare(enum.integerType, "") ?: "int"
            add("enum ${enum.name?.let { it.c + " " }.orEmpty()}: $integer { $constants };", "C++ enum '${enum.name?.qualified ?: (enum.scope + "<anonymous>").joinToString("::")}'", enum.location)
        }
        // A field may point to a struct that is defined further down.
        for (record in mirroredRecords()) add("${record.keyword} ${record.cName};", "C++ ${record.keyword} '${record.name.qualified}'", record.location)
        for (record in mirroredRecords()) add(mirror(record), "layout of C++ ${record.keyword} '${record.name.qualified}'", record.location)
    }

    /** A C copy of a namespaced plain struct with the check of every field against the original, on one line so that they stay or go together. */
    private fun mirror(record: CppRecord): String {
        val fields = record.fields.joinToString(" ") { "${fieldDeclaration(it)};" }
        val name = record.cName
        val checks = listOf("sizeof($name) == sizeof(${record.name.qualified})") +
            record.fields.map { "offsetof($name, ${it.name}) == offsetof(${record.name.qualified}, ${it.name})" }
        return "${record.keyword} $name { $fields }; static_assert(${checks.joinToString(" && ")}, \"layout of ${record.name.qualified}\");"
    }

    private fun fieldDeclaration(field: CppVariable): String {
        val star = if (field.type.passing == CppPassing.VALUE) "" else "*"
        return when (val base = field.type.base) {
            is CppBase.Plain -> CDeclarator.declare(base.type, field.name).orEmpty()
            is CppBase.Enum -> "${cName(base)} $star${field.name}"
            is CppBase.Record -> "${cName(base)} $star${field.name}"
            else -> error("${field.qualified} is not plain data")
        }
    }

    private fun constantName(enum: CppEnum, constant: String) = CppName.scoped(enum.name?.path?.let { if (it.size == 1) listOf(CppName.GLOBAL_PREFIX) + it else it } ?: enum.scope, constant)

    private fun enumDeclaration(enum: CppEnum): EnumDecl? = enum.name?.let { name ->
        EnumDecl(name.c, enum.integerType, fixedType = true, constants = enum.constants, location = enum.location)
    }

    private fun literal(value: Long, type: TypeRef): String = when {
        value >= 0 -> value.toString()
        type is TypeRef.Integer && type.kind in UNSIGNED -> "${value.toULong()}ull"
        value == Long.MIN_VALUE -> "(${value + 1}ll - 1)"
        else -> value.toString()
    }

    /** The headers are hidden from cinterop, so their constants are repeated in the body. */
    private fun macros(): List<String> =
        api.enums.filter { it.isC && it.name == null }.flatMap { enum -> enum.constants.map { "#define ${it.name} ${literal(it.value, enum.integerType)}" } } +
            model.macros.flatMap { listOf("#undef ${it.name}", "#define ${it.name} ${it.body}") }

    // Functions

    /** Repeats the declaration of a function C can already call; false when its types need a shim. */
    private fun redeclare(function: CppFunction): Boolean {
        fun plain(type: CppType) = (type.base as? CppBase.Plain)?.type?.takeIf { type.passing == CppPassing.VALUE }
        val pointer = { type: CppType -> cPointer(type) }
        val parameters = function.parameters.mapIndexed { index, it ->
            val name = parameterName(it, index)
            plain(it.type)?.let { type -> CDeclarator.declare(type, name) } ?: pointer(it.type)?.let { type -> type + name } ?: return false
        } + listOfNotNull("...".takeIf { function.variadic })
        val signature = "${function.name}(${parameters.joinToString(", ").ifEmpty { "void" }})"
        val declaration = plain(function.result)?.let { CDeclarator.declare(it, signature) } ?: pointer(function.result)?.let { it + signature } ?: return false
        items += BridgeItem(declaration + (if (function.noexcept) " noexcept;" else ";"), subject(function), function.location)
        return true
    }

    /** `const X *` for a pointer to a type that has the same name in C. */
    private fun cPointer(type: CppType): String? {
        val record = (type.base as? CppBase.Record)?.let { records[it.name.qualified] } ?: return null
        if (type.passing != CppPassing.POINTER || record.cName != record.name.qualified) return null
        return "${if (type.constant) "const " else ""}${record.cName} *"
    }

    private fun subject(function: CppFunction): String = "${function.kind.description} '${function.qualified}'"

    private fun function(function: CppFunction): Pending? {
        val subject = subject(function)
        val unsupported = (function.parameters.map { it.type } + function.result).firstNotNullOfOrNull { (it.base as? CppBase.Unsupported)?.spelling }
        if (unsupported != null) return skip(subject, "type '$unsupported' has no C form", function.location)
        if (function.variadic) return skip(subject, "it takes variable arguments", function.location)
        val arguments = function.parameters.mapIndexed { index, it -> argument(it.type, parameterName(it, index)) ?: return skip(subject, "parameter '${it.name}' has no C form", function.location) }
        val values = arguments.joinToString(", ") { it.expression }
        val owner = function.owner?.qualified
        val self = if (function.kind == CppFunctionKind.METHOD) self(checkNotNull(function.owner), function.constant) else null
        val call = when (function.kind) {
            CppFunctionKind.METHOD -> "${checkNotNull(self).expression}->${function.name}($values)"
            CppFunctionKind.STATIC_METHOD -> "$owner::${function.name}($values)"
            CppFunctionKind.CONSTRUCTOR -> "new $owner($values)"
            else -> "::${function.qualified}($values)"
        }
        val constructed = CppType(CppBase.Record(function.owner ?: CppName("", listOf(""))), CppPassing.POINTER)
        val result = result(if (function.kind == CppFunctionKind.CONSTRUCTOR) constructed else function.result)
            ?: return skip(subject, "its result has no C form", function.location)
        val types = function.parameters.map { suffix(it.type) }
        val name = if (function.kind == CppFunctionKind.CONSTRUCTOR) "new" else function.name
        return Pending(
            base = CppName.scoped(function.scope, name),
            suffix = (types + listOfNotNull("const".takeIf { function.constant && hasMutableTwin(function) })).joinToString("_"),
            subject = subject.takeUnless { function.implicit },
            location = function.location,
            code = { shim(it, listOfNotNull(self) + arguments, result, call, function.noexcept && function.kind != CppFunctionKind.CONSTRUCTOR) },
        )
    }

    private fun hasMutableTwin(function: CppFunction): Boolean = api.functions.any {
        !it.constant && it.scope == function.scope && it.name == function.name && it.parameters.map { p -> p.type } == function.parameters.map { p -> p.type }
    }

    private fun skip(subject: String, reason: String, location: SourceLocation): Pending? {
        diagnostics += notBridged(subject, reason, location)
        return null
    }

    /** Destructor, upcasts and public fields of an opaque class. */
    private fun members(record: CppRecord): List<Pending> {
        if (record.isValue || !record.complete) return emptyList()
        val c = record.cName
        val qualified = record.name.qualified
        return buildList {
            if (record.destructible) {
                add(Pending("${c}_free", "", null, record.location) { shim(it, listOf(self(record.name, false)), VOID, "delete reinterpret_cast<$qualified *>(self)", noexcept = true) })
            }
            for (base in record.bases.filter { it.qualified in records }) {
                val target = checkNotNull(records[base.qualified]).cName
                add(
                    Pending("${c}_as_${base.path.joinToString("_")}", "", null, record.location) {
                        "static $target *$it($c *self) { return reinterpret_cast<$target *>(static_cast<${base.qualified} *>(reinterpret_cast<$qualified *>(self))); }"
                    },
                )
            }
            for (field in record.fields) addAll(accessors(field))
        }
    }

    private fun accessors(variable: CppVariable): List<Pending> {
        val owner = variable.owner.takeUnless { variable.static }
        val subject = "C++ ${if (variable.owner == null) "variable" else "field"} '${variable.qualified}'"
        val base = variable.type.base
        if (base is CppBase.Unsupported) return listOfNotNull(skip(subject, "type '${base.spelling}' has no C form", variable.location))
        fun lvalue(constant: Boolean) = owner?.let { "${self(it, constant).expression}->${variable.name}" } ?: "::${variable.qualified}"
        val record = (base as? CppBase.Record)?.let { records[it.name.qualified] }
        val array = ((base as? CppBase.Plain)?.type as? TypeRef.Array)
        // An opaque member lives inside its owner, so the caller gets a pointer to it, not a copy.
        val inPlace = array != null || (record != null && !record.isValue && variable.type.passing == CppPassing.VALUE)
        val type = when {
            array != null -> CppType(CppBase.Plain(TypeRef.Pointer(array.element, variable.type.constant)))
            inPlace -> variable.type.copy(passing = CppPassing.REFERENCE)
            else -> variable.type
        }
        val result = result(type) ?: return listOfNotNull(skip(subject, "it has no C form", variable.location))
        val readOnly = !inPlace || variable.type.constant
        // Reading and writing plain data cannot throw.
        val safe = base is CppBase.Plain || base is CppBase.Enum
        val getter = Pending(CppName.scoped(variable.scope, "get_${variable.name}"), "", subject, variable.location) {
            shim(it, listOfNotNull(owner?.let { name -> self(name, readOnly) }), result, lvalue(readOnly), noexcept = safe)
        }
        val writable = !inPlace && variable.type.passing != CppPassing.REFERENCE && !(variable.type.constant && variable.type.passing == CppPassing.VALUE)
        val value = if (writable && base !is CppBase.UniquePointer && !(base is CppBase.Text && base.view)) argument(variable.type, "value") else null
        val setter = value?.let { argument ->
            Pending(CppName.scoped(variable.scope, "set_${variable.name}"), "", null, variable.location) {
                shim(it, listOfNotNull(owner?.let { name -> self(name, false) }, argument), VOID, "${lvalue(false)} = ${argument.expression}", noexcept = safe)
            }
        }
        return listOfNotNull(getter, setter)
    }

    private fun self(owner: CppName, constant: Boolean): Argument {
        val qualifier = if (constant) "const " else ""
        val name = records[owner.qualified]?.cName ?: owner.c
        return Argument("$qualifier$name *self", "reinterpret_cast<$qualifier${owner.qualified} *>(self)")
    }

    private fun shim(name: String, arguments: List<Argument>, result: Result, call: String, noexcept: Boolean): String {
        val parameters = (arguments.map { it.declaration } + listOfNotNull(result.out)).joinToString(", ").ifEmpty { "void" }
        val body = result.statement(call)
        val guarded = if (noexcept) body else "${if (result.type == "void") "" else "return "}Natigen::run<${result.type}>([&]() -> ${result.type} { $body });"
        return "static ${join(result.type, name)}($parameters) { $guarded }"
    }

    private fun join(type: String, name: String) = if (type.endsWith("*")) "$type$name" else "$type $name"

    private fun parameterName(parameter: CppParameter, index: Int): String = when (parameter.name) {
        "" -> "arg$index"
        "self", "result" -> "${parameter.name}_"
        else -> parameter.name
    }

    private fun cName(base: CppBase): String = when (base) {
        is CppBase.Enum -> enums[base.name.qualified]?.let { if (it.isC) base.name.qualified else base.name.c } ?: base.name.c
        is CppBase.Record -> records[base.name.qualified]?.cName ?: base.name.c
        else -> error("$base has no C name")
    }

    private fun argument(type: CppType, name: String): Argument? {
        val byValue = type.passing == CppPassing.VALUE || (type.passing == CppPassing.REFERENCE && type.constant)
        return when (val base = type.base) {
            is CppBase.Plain ->
                if (byValue) CDeclarator.declare(base.type, name)?.let { Argument(it, name) }
                else CDeclarator.declare(TypeRef.Pointer(base.type, constPointee = false), name)?.let { Argument(it, "*$name") }
            is CppBase.Enum ->
                if (byValue) Argument("${cName(base)} $name", "static_cast<${base.name.qualified}>($name)") else pointer(type, cName(base), base.name, name)
            is CppBase.Record -> pointer(if (byValue) type.copy(constant = true) else type, cName(base), base.name, name)
            is CppBase.Text ->
                if (byValue) Argument("const char *$name", "std::string${if (base.view) "_view" else ""}($name ? $name : \"\")") else null
            is CppBase.UniquePointer -> {
                val target = base.name.qualified
                if (type.passing == CppPassing.VALUE) Argument("${cName(CppBase.Record(base.name))} *$name", "Natigen::own(reinterpret_cast<$target *>($name))") else null
            }
            is CppBase.Unsupported -> null
        }
    }

    private fun pointer(type: CppType, c: String, cpp: CppName, name: String): Argument {
        val qualifier = if (type.constant) "const " else ""
        val star = if (type.passing == CppPassing.POINTER) "" else "*"
        return Argument("$qualifier$c *$name", "${star}reinterpret_cast<$qualifier${cpp.qualified} *>($name)")
    }

    private fun result(type: CppType): Result? {
        val byValue = type.passing == CppPassing.VALUE || (type.passing == CppPassing.REFERENCE && type.constant)
        return when (val base = type.base) {
            is CppBase.Plain -> when {
                base.type == TypeRef.Void -> VOID
                byValue -> CDeclarator.declare(base.type, "")?.takeUnless { "(" in it }?.let { c -> Result(c) { "return $it;" } }
                else -> CDeclarator.declare(TypeRef.Pointer(base.type, constPointee = false), "")?.takeUnless { "(" in it }?.let { c -> Result(c) { "return &$it;" } }
            }
            is CppBase.Enum -> if (byValue) Result(cName(base)) { "return static_cast<${cName(base)}>($it);" } else borrowed(type, cName(base))
            is CppBase.Record -> when {
                type.passing != CppPassing.VALUE -> borrowed(type, cName(base))
                records[base.name.qualified]?.isValue == true -> Result("void", "${cName(base)} *result") { "*reinterpret_cast<${base.name.qualified} *>(result) = $it;" }
                else -> Result("${cName(base)} *") { "return reinterpret_cast<${cName(base)} *>(new ${base.name.qualified}($it));" }
            }
            is CppBase.Text -> if (type.passing == CppPassing.POINTER) null else Result("char *") { "return Natigen::copy($it);" }
            is CppBase.UniquePointer -> if (type.passing != CppPassing.VALUE) null else cName(CppBase.Record(base.name)).let { c -> Result("$c *") { "return reinterpret_cast<$c *>($it.release());" } }
            is CppBase.Unsupported -> null
        }
    }

    private fun borrowed(type: CppType, c: String): Result {
        val qualifier = if (type.constant) "const " else ""
        val address = if (type.passing == CppPassing.POINTER) "" else "&"
        return Result("$qualifier$c *") { "return reinterpret_cast<$qualifier$c *>($address$it);" }
    }

    /** What an overload is told apart by: `int`, `string`, `demo_Widget`, `char_ptr`. */
    private fun suffix(type: CppType): String = when (val base = type.base) {
        is CppBase.Plain -> CDeclarator.declare(base.type, "").orEmpty().replace("const ", "").replace("*", " ptr").split(NON_WORD).filter { it.isNotEmpty() }.joinToString("_")
        is CppBase.Enum -> base.name.path.joinToString("_")
        is CppBase.Record -> base.name.path.joinToString("_")
        is CppBase.UniquePointer -> base.name.path.joinToString("_")
        is CppBase.Text -> "string"
        is CppBase.Unsupported -> ""
    }

    private fun unique(name: String): String {
        val free = generateSequence(1) { it + 1 }.map { if (it == 1) name else "${name}_$it" }.first { it !in usedNames }
        usedNames += free
        return free
    }

    companion object {
        /** Null when [model] has no C++ part, so its headers can be bound as they are. */
        fun of(model: ApiModel): Bridge? = model.cppApi?.takeIf { model.cppDeclarations.isNotEmpty() }?.let { CppBridge(model, it).build() }

        fun notBridged(subject: String, reason: String, location: SourceLocation?) = Diagnostic(Severity.WARNING, "$subject is not bridged: $reason", location)

        private val RESERVED_NAMES = setOf("natigen_last_error", "natigen_free")
        private val NON_WORD = Regex("[^A-Za-z0-9_]+")
        private val UNSIGNED = setOf(
            IntegerKind.UNSIGNED_CHAR, IntegerKind.UNSIGNED_SHORT, IntegerKind.UNSIGNED_INT, IntegerKind.UNSIGNED_LONG, IntegerKind.UNSIGNED_LONG_LONG,
        )
        private val VOID = Result("void") { "$it;" }

        /**
         * cinterop binds every function, variable and struct of the body but no templates, so the
         * helper is a template to stay out of the Kotlin package. It also drops, without a word,
         * every function whose own code names a template, so the shim reaches it through an alias.
         */
        private fun helper(copies: Boolean, owns: Boolean): List<String> = buildList {
            addAll(HELPER)
            if (copies) addAll(COPY)
            if (owns) add("    template <typename T> static std::unique_ptr<T> own(T *object) { return std::unique_ptr<T>(object); }")
            addAll(listOf("};", "using Natigen = NatigenHelper<void>;", "}"))
        }

        private val HELPER = """
            namespace {
            template <typename Unused> struct NatigenHelper {
                static std::string &error() { static thread_local std::string value; return value; }
                static bool &failed() { static thread_local bool value = false; return value; }
                template <typename R, typename F> static R run(F call) noexcept {
                    failed() = false;
            #if defined(__cpp_exceptions)
                    try {
                        return call();
                    } catch (const std::exception &exception) {
                        error() = exception.what();
                    } catch (...) {
                        error() = "unknown C++ exception";
                    }
                    failed() = true;
                    return R();
            #else
                    return call();
            #endif
                }
        """.trimIndent().lines()

        private val COPY = """
                template <typename T> static char *copy(const T &text) {
                    char *memory = static_cast<char *>(std::malloc(text.size() + 1));
                    if (memory == nullptr) std::abort();
                    std::memcpy(memory, text.data(), text.size());
                    memory[text.size()] = '\0';
                    return memory;
                }
        """.trimIndent().lines().map { "    $it" }
    }
}
