package io.github.pyrlyn.natigen.model

/** A C type, independent of any output format. */
sealed interface TypeRef {
    data object Void : TypeRef

    data object Bool : TypeRef

    data class Integer(val kind: IntegerKind) : TypeRef

    data class Floating(val kind: FloatingKind) : TypeRef

    /** [constPointee] is true for `const T *`. */
    data class Pointer(val pointee: TypeRef, val constPointee: Boolean) : TypeRef

    /** [size] is null for flexible and incomplete arrays (`T[]`). */
    data class Array(val element: TypeRef, val size: Long?) : TypeRef

    /** A function type; only ever seen behind a [Pointer] or a typedef. */
    data class Function(val result: TypeRef, val parameters: List<TypeRef>, val variadic: Boolean) : TypeRef

    /** A reference to a named declaration: a typedef, struct, union or enum. */
    data class Named(val name: String, val kind: NamedKind) : TypeRef

    /** An anonymous struct or union defined in place, e.g. as the type of a field. */
    data class InlineRecord(val record: Record) : TypeRef

    /** An Objective-C block; cinterop maps it to a Kotlin function type. */
    data class Block(val signature: TypeRef) : TypeRef

    /** An Objective-C object pointer, `id`, `Class`, `SEL` or a type parameter, as written in the header. */
    data class ObjCObject(val spelling: String) : TypeRef

    /** A 16-byte SIMD vector, the only vector size cinterop binds. */
    data class Vector128(val spelling: String) : TypeRef

    /** A type C/cinterop cannot express (`long double`, `__int128`, C++ references, ...). */
    data class Unsupported(val spelling: String) : TypeRef
}

enum class IntegerKind(val spelling: String) {
    CHAR("char"),
    SIGNED_CHAR("signed char"),
    UNSIGNED_CHAR("unsigned char"),
    SHORT("short"),
    UNSIGNED_SHORT("unsigned short"),
    INT("int"),
    UNSIGNED_INT("unsigned int"),
    LONG("long"),
    UNSIGNED_LONG("unsigned long"),
    LONG_LONG("long long"),
    UNSIGNED_LONG_LONG("unsigned long long"),
    WCHAR("wchar_t"),
    CHAR16("char16_t"),
    CHAR32("char32_t"),
}

enum class FloatingKind(val spelling: String) {
    FLOAT("float"),
    DOUBLE("double"),
}

enum class NamedKind(val keyword: String) {
    TYPEDEF("typedef"),
    STRUCT("struct"),
    UNION("union"),
    ENUM("enum"),
}

/** True when [this] or any type it is built from is [TypeRef.Unsupported]. */
fun TypeRef.containsUnsupported(): Boolean = when (this) {
    is TypeRef.Unsupported -> true
    is TypeRef.Pointer -> pointee.containsUnsupported()
    is TypeRef.Array -> element.containsUnsupported()
    is TypeRef.Block -> signature.containsUnsupported()
    is TypeRef.Function -> result.containsUnsupported() || parameters.any { it.containsUnsupported() }
    is TypeRef.InlineRecord -> record.fields.any { it.type.containsUnsupported() }
    TypeRef.Void, TypeRef.Bool, is TypeRef.Integer, is TypeRef.Floating, is TypeRef.Named,
    is TypeRef.ObjCObject, is TypeRef.Vector128 -> false
}
