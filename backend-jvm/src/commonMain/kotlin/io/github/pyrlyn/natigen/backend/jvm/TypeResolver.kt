package io.github.pyrlyn.natigen.backend.jvm

import io.github.pyrlyn.natigen.model.ApiModel
import io.github.pyrlyn.natigen.model.EnumDecl
import io.github.pyrlyn.natigen.model.FloatingKind
import io.github.pyrlyn.natigen.model.IntegerKind
import io.github.pyrlyn.natigen.model.NamedKind
import io.github.pyrlyn.natigen.model.Record
import io.github.pyrlyn.natigen.model.TypeRef

/**
 * Resolves [TypeRef]s to [JavaType]s: typedef chains are followed to the underlying type, and
 * standard typedefs from system headers (`size_t`, `uint32_t`, `FILE`, ...), which the model
 * names but does not define, are mapped from the target ABI.
 */
internal class TypeResolver(private val model: ApiModel, val abi: CAbi) {
    private val records: Map<String, Record> = model.records.associateBy { it.name }
    private val enums: Map<String, EnumDecl> = model.enums.filter { it.name.isNotEmpty() }.associateBy { it.name }

    fun record(name: String): Record? = records[name]

    fun resolve(type: TypeRef): JavaType = resolve(type, mutableSetOf())


    /**
     * The function type [type] points to, following typedefs: `typedef void (*cb)(int)` and
     * `compare_fn *` (`typedef int compare_fn(...)`) both give the function type. Null otherwise.
     */
    fun functionPointerSignature(type: TypeRef): TypeRef.Function? {
        val pointer = canonicalType(type) as? TypeRef.Pointer ?: return null
        return canonicalType(pointer.pointee) as? TypeRef.Function
    }

    fun canonicalType(type: TypeRef): TypeRef {
        var current = type
        val seen = mutableSetOf<String>()
        while (current is TypeRef.Named && current.kind == NamedKind.TYPEDEF && seen.add(current.name)) {
            current = model.typedef(current.name)?.target ?: break
        }
        return current
    }

    private fun resolve(type: TypeRef, seen: MutableSet<String>): JavaType = when (type) {
        TypeRef.Void -> JavaType.Void
        TypeRef.Bool -> JavaType.Scalar(ScalarKind.BOOLEAN, BYTE_BYTES)
        is TypeRef.Integer -> integer(type.kind)
        is TypeRef.Floating -> when (type.kind) {
            FloatingKind.FLOAT -> JavaType.Scalar(ScalarKind.FLOAT, INT_BYTES)
            FloatingKind.DOUBLE -> JavaType.Scalar(ScalarKind.DOUBLE, LONG_BYTES)
        }
        is TypeRef.Pointer -> JavaType.Pointer(abi.pointerBytes)
        is TypeRef.Array -> JavaType.Array(resolve(type.element, seen), type.size)
        is TypeRef.Function -> JavaType.Function
        is TypeRef.InlineRecord -> JavaType.Record("", type.record)
        // On Apple arm64 `long double` is the same as `double`.
        is TypeRef.Unsupported -> if (type.spelling == LONG_DOUBLE) longDouble() else JavaType.Unsupported(type.spelling)
        is TypeRef.Named -> named(type, seen)
        is TypeRef.Block -> JavaType.Unsupported("Objective-C block")
        is TypeRef.ObjCObject -> JavaType.Unsupported(type.spelling)
        is TypeRef.Vector128 -> JavaType.Unsupported(type.spelling)
    }

    private fun named(type: TypeRef.Named, seen: MutableSet<String>): JavaType = when (type.kind) {
        NamedKind.TYPEDEF -> {
            val definition = model.typedef(type.name)
            when {
                definition != null && seen.add(type.name) -> resolve(definition.target, seen).let { resolved ->
                    // `typedef struct foo foo;` keeps the record name so layouts can be shared.
                    if (resolved is JavaType.Record && resolved.name.isEmpty() && resolved.record?.name?.isNotEmpty() == true) {
                        resolved.copy(name = resolved.record.name)
                    } else {
                        resolved
                    }
                }
                definition != null -> JavaType.Unsupported("recursive typedef '${type.name}'")
                else -> systemTypedef(type.name) ?: JavaType.Unsupported("typedef '${type.name}'")
            }
        }
        NamedKind.STRUCT, NamedKind.UNION -> JavaType.Record(type.name, records[type.name])
        NamedKind.ENUM -> {
            val enum = enums[type.name]
            if (enum == null) JavaType.Unsupported("enum '${type.name}'") else resolve(enum.integerType, seen)
        }
    }

    private companion object {
        const val LONG_DOUBLE = "long double"
    }

    fun integer(kind: IntegerKind): JavaType.Scalar {
        val size = abi.sizeOf(kind)
        val unsigned = abi.isUnsigned(kind)
        val carrier = when (size) {
            BYTE_BYTES -> ScalarKind.BYTE
            SHORT_BYTES -> if (kind == IntegerKind.CHAR16) ScalarKind.CHAR else ScalarKind.SHORT
            INT_BYTES -> ScalarKind.INT
            else -> ScalarKind.LONG
        }
        return JavaType.Scalar(carrier, size, unsigned = unsigned && size >= INT_BYTES)
    }

    /** Standard typedefs that come from system headers and are therefore not in the model. */
    private fun systemTypedef(name: String): JavaType? = when (name) {
        "int8_t" -> integer(IntegerKind.SIGNED_CHAR)
        "uint8_t" -> integer(IntegerKind.UNSIGNED_CHAR)
        "int16_t" -> integer(IntegerKind.SHORT)
        "uint16_t" -> integer(IntegerKind.UNSIGNED_SHORT)
        "int32_t" -> integer(IntegerKind.INT)
        "uint32_t" -> integer(IntegerKind.UNSIGNED_INT)
        "int64_t" -> integer(IntegerKind.LONG_LONG)
        "uint64_t" -> integer(IntegerKind.UNSIGNED_LONG_LONG)
        "size_t", "uintptr_t", "rsize_t" -> pointerSized(unsigned = true)
        "ssize_t", "ptrdiff_t", "intptr_t", "off_t" -> pointerSized(unsigned = false)
        "intmax_t" -> JavaType.Scalar(ScalarKind.LONG, LONG_BYTES)
        "uintmax_t" -> JavaType.Scalar(ScalarKind.LONG, LONG_BYTES, unsigned = true)
        else -> null
    }

    private fun pointerSized(unsigned: Boolean): JavaType.Scalar {
        val carrier = if (abi.pointerBytes == LONG_BYTES) ScalarKind.LONG else ScalarKind.INT
        return JavaType.Scalar(carrier, abi.pointerBytes, unsigned = unsigned && abi.pointerBytes >= INT_BYTES)
    }

    fun longDouble(): JavaType = when (abi.longDouble) {
        CAbi.LongDouble.DOUBLE -> JavaType.Scalar(ScalarKind.DOUBLE, LONG_BYTES)
        CAbi.LongDouble.X87, CAbi.LongDouble.QUAD -> JavaType.Unsupported("long double")
    }
}
