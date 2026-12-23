package io.github.pyrlyn.natigen.model

/** The parts of a C++ API that natigen knows how to describe, in source order. */
data class CppApi(
    val records: List<CppRecord>,
    val enums: List<CppEnum>,
    val functions: List<CppFunction>,
    val variables: List<CppVariable>,
    /** Constructs left out before any code was generated, as diagnostics. */
    val skipped: List<Diagnostic>,
)

/** A name in C++ ([qualified]) and its parts without inline namespaces, which the C name is built from. */
data class CppName(val qualified: String, val path: List<String>) {
    val isGlobal: Boolean get() = path.size == 1

    /** Global names get a prefix because the C++ declaration already owns the plain one. */
    val c: String get() = scoped(path.dropLast(1), path.last())

    companion object {
        const val GLOBAL_PREFIX = "cpp"

        fun scoped(scope: List<String>, name: String): String = (scope.ifEmpty { listOf(GLOBAL_PREFIX) } + name).joinToString("_")
    }
}

/**
 * A class, struct or union. [isValue] is true for plain data that C can lay out itself; everything
 * else is an opaque handle in C.
 */
data class CppRecord(
    val name: CppName,
    val keyword: String,
    val isValue: Boolean,
    val complete: Boolean,
    val fields: List<CppVariable>,
    val bases: List<CppName>,
    val destructible: Boolean,
    val location: SourceLocation,
) {
    /** Global plain data is already a C type and keeps its name. */
    val cName: String get() = if (isValue && name.isGlobal) name.qualified else name.c
}

/** [name] is null for an anonymous enum, whose constants belong to [scope]. */
data class CppEnum(
    val name: CppName?,
    val scope: List<String>,
    val scoped: Boolean,
    val integerType: TypeRef,
    val constants: List<EnumConstant>,
    val location: SourceLocation,
) {
    /** A global unscoped enum is already a C type and keeps its name and constants. */
    val isC: Boolean get() = !scoped && scope.isEmpty()
}

enum class CppFunctionKind(val description: String) {
    /** Already callable from C; only its declaration is repeated. */
    EXTERN_C("function"),
    FUNCTION("C++ function"),
    METHOD("C++ method"),
    STATIC_METHOD("C++ static method"),
    CONSTRUCTOR("C++ constructor"),
}

data class CppFunction(
    /** Namespaces, and for members also the class. */
    val scope: List<String>,
    val name: String,
    val qualified: String,
    val kind: CppFunctionKind,
    /** The class of a member. */
    val owner: CppName?,
    val result: CppType,
    val parameters: List<CppParameter>,
    val constant: Boolean = false,
    val variadic: Boolean = false,
    val noexcept: Boolean = false,
    /** The compiler declares it, so it may well not exist; then nobody needs to hear about it. */
    val implicit: Boolean = false,
    val location: SourceLocation,
)

data class CppParameter(val name: String, val type: CppType)

/** A public field ([owner] set, [static] false), static data member, or namespace variable. */
data class CppVariable(
    val scope: List<String>,
    val name: String,
    val qualified: String,
    val owner: CppName?,
    val static: Boolean,
    val type: CppType,
    val location: SourceLocation,
)

enum class CppPassing { VALUE, POINTER, REFERENCE }

/** [constant] describes the pointee of a pointer or reference, and the value itself otherwise. */
data class CppType(val base: CppBase, val passing: CppPassing = CppPassing.VALUE, val constant: Boolean = false)

sealed interface CppBase {
    /** The same type in C and C++. */
    data class Plain(val type: TypeRef) : CppBase

    data class Enum(val name: CppName) : CppBase

    data class Record(val name: CppName) : CppBase

    /** `std::string`, or `std::string_view` when [view]. */
    data class Text(val view: Boolean) : CppBase

    data class UniquePointer(val name: CppName) : CppBase

    data class Unsupported(val spelling: String) : CppBase
}
