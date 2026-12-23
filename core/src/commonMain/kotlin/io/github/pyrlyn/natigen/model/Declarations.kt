package io.github.pyrlyn.natigen.model

/** A top-level declaration from a project header. */
sealed interface Declaration {
    val name: String
    val location: SourceLocation
    val documentation: Documentation?
}

data class Parameter(val name: String, val type: TypeRef, val documentation: Documentation? = null)

data class FunctionDecl(
    override val name: String,
    val result: TypeRef,
    val parameters: List<Parameter>,
    val variadic: Boolean,
    override val location: SourceLocation,
    override val documentation: Documentation? = null,
    val hasPrototype: Boolean = true,
    val availability: Availability = Availability.ALWAYS,
) : Declaration

enum class RecordKind(val keyword: String) {
    STRUCT("struct"),
    UNION("union"),
}

/** [bitWidth] is null for ordinary fields; [name] is empty for C11 anonymous members. */
data class Field(val name: String, val type: TypeRef, val bitWidth: Int?, val documentation: Documentation? = null)

/**
 * A struct or union. [complete] is false for opaque handles (declared, never defined); then
 * [fields] is empty and [size]/[alignment] are null.
 */
data class Record(
    override val name: String,
    val kind: RecordKind,
    val fields: List<Field>,
    val complete: Boolean,
    val packed: Boolean,
    val size: Long?,
    val alignment: Long?,
    override val location: SourceLocation,
    override val documentation: Documentation? = null,
) : Declaration

data class EnumConstant(val name: String, val value: Long, val documentation: Documentation? = null)

/**
 * An enum. [integerType] is the underlying type; [fixedType] is true when the source names it
 * (`enum E : uint8_t`). Values of unsigned enums are stored bit-for-bit in [EnumConstant.value].
 */
data class EnumDecl(
    override val name: String,
    val integerType: TypeRef,
    val fixedType: Boolean,
    val constants: List<EnumConstant>,
    override val location: SourceLocation,
    override val documentation: Documentation? = null,
) : Declaration

data class Typedef(override val name: String, val target: TypeRef, override val location: SourceLocation, override val documentation: Documentation? = null) : Declaration

/** An object-like macro; function-like macros are not collected. [body] is its tokens joined by spaces. */
data class Macro(override val name: String, val body: String, override val location: SourceLocation, override val documentation: Documentation? = null) : Declaration

/** A C++ construct that C cannot express; only a backend with a [io.github.pyrlyn.natigen.bridge.Bridge] can bind it. */
data class CppDeclaration(
    override val name: String,
    val kind: CppKind,
    override val location: SourceLocation,
    override val documentation: Documentation? = null,
) : Declaration

enum class CppKind(val description: String) {
    CLASS("C++ class"),
    CLASS_TEMPLATE("C++ class template"),
    FUNCTION_TEMPLATE("C++ function template"),
    ALIAS_TEMPLATE("C++ alias template"),
    TYPE_ALIAS("C++ type alias"),
    CXX_FUNCTION("function with C++ linkage"),
    SCOPED_ENUM("C++ scoped enum"),
    NAMESPACE_MEMBER("declaration inside a C++ namespace"),
}
