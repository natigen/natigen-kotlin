package io.github.pyrlyn.natigen.clang

import io.github.pyrlyn.natigen.clang.native.CXCursor_UnionDecl
import io.github.pyrlyn.natigen.clang.native.CXType_Attributed
import io.github.pyrlyn.natigen.clang.native.CXType_Bool
import io.github.pyrlyn.natigen.clang.native.CXType_Char16
import io.github.pyrlyn.natigen.clang.native.CXType_Char32
import io.github.pyrlyn.natigen.clang.native.CXType_Char_S
import io.github.pyrlyn.natigen.clang.native.CXType_Char_U
import io.github.pyrlyn.natigen.clang.native.CXType_ConstantArray
import io.github.pyrlyn.natigen.clang.native.CXType_Double
import io.github.pyrlyn.natigen.clang.native.CXType_Elaborated
import io.github.pyrlyn.natigen.clang.native.CXType_Enum
import io.github.pyrlyn.natigen.clang.native.CXType_Float
import io.github.pyrlyn.natigen.clang.native.CXType_FunctionNoProto
import io.github.pyrlyn.natigen.clang.native.CXType_FunctionProto
import io.github.pyrlyn.natigen.clang.native.CXType_IncompleteArray
import io.github.pyrlyn.natigen.clang.native.CXType_Int
import io.github.pyrlyn.natigen.clang.native.CXType_Long
import io.github.pyrlyn.natigen.clang.native.CXType_LongLong
import io.github.pyrlyn.natigen.clang.native.CXType_Pointer
import io.github.pyrlyn.natigen.clang.native.CXType_Record
import io.github.pyrlyn.natigen.clang.native.CXType_SChar
import io.github.pyrlyn.natigen.clang.native.CXType_Short
import io.github.pyrlyn.natigen.clang.native.CXType_Typedef
import io.github.pyrlyn.natigen.clang.native.CXType_UChar
import io.github.pyrlyn.natigen.clang.native.CXType_UInt
import io.github.pyrlyn.natigen.clang.native.CXType_ULong
import io.github.pyrlyn.natigen.clang.native.CXType_ULongLong
import io.github.pyrlyn.natigen.clang.native.CXType_UShort
import io.github.pyrlyn.natigen.clang.native.CXType_Void
import io.github.pyrlyn.natigen.clang.native.CXType_WChar
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isAnonymous
import io.github.pyrlyn.natigen.clang.native.ng_getArgType
import io.github.pyrlyn.natigen.clang.native.ng_getArrayElementType
import io.github.pyrlyn.natigen.clang.native.ng_getArraySize
import io.github.pyrlyn.natigen.clang.native.ng_getNumArgTypes
import io.github.pyrlyn.natigen.clang.native.ng_getPointeeType
import io.github.pyrlyn.natigen.clang.native.ng_getResultType
import io.github.pyrlyn.natigen.clang.native.ng_getTypeDeclaration
import io.github.pyrlyn.natigen.clang.native.ng_isConstQualifiedType
import io.github.pyrlyn.natigen.clang.native.ng_isFunctionTypeVariadic
import io.github.pyrlyn.natigen.clang.native.ng_Type_getModifiedType
import io.github.pyrlyn.natigen.clang.native.ng_Type_getNamedType
import io.github.pyrlyn.natigen.model.FloatingKind
import io.github.pyrlyn.natigen.model.IntegerKind
import io.github.pyrlyn.natigen.model.NamedKind
import io.github.pyrlyn.natigen.model.Record
import io.github.pyrlyn.natigen.model.TypeRef
import io.github.pyrlyn.natigen.clang.native.CXType_BlockPointer
import io.github.pyrlyn.natigen.clang.native.CXType_ExtVector
import io.github.pyrlyn.natigen.clang.native.CXType_ObjCClass
import io.github.pyrlyn.natigen.clang.native.CXType_ObjCId
import io.github.pyrlyn.natigen.clang.native.CXType_ObjCObjectPointer
import io.github.pyrlyn.natigen.clang.native.CXType_ObjCSel
import io.github.pyrlyn.natigen.clang.native.CXType_ObjCTypeParam
import io.github.pyrlyn.natigen.clang.native.CXType_Vector
import io.github.pyrlyn.natigen.clang.native.ng_Type_getSizeOf
import io.github.pyrlyn.natigen.clang.native.ng_getCanonicalType
import io.github.pyrlyn.natigen.model.Language

/**
 * Maps libclang types to [TypeRef]. [onRecord] is told about every named struct/union a type
 * refers to, so opaque handles (declared only through a typedef or a pointer) still reach the
 * model; [isProjectDeclaration] tells project typedefs, which the model defines, from system ones;
 * [inlineRecord] builds anonymous records that are defined in place.
 */
internal class TypeMapper(
    private val onRecord: (Cursor) -> Unit,
    private val inlineRecord: (Cursor) -> Record,
    private val language: Language,
    private val isProjectDeclaration: (Cursor) -> Boolean,
) {
    fun map(type: ClangType): TypeRef {
        val kind = type.kind
        INTEGERS[kind]?.let { return TypeRef.Integer(it) }
        return when (kind) {
            CXType_Void -> TypeRef.Void
            CXType_Bool -> TypeRef.Bool
            CXType_Float -> TypeRef.Floating(FloatingKind.FLOAT)
            CXType_Double -> TypeRef.Floating(FloatingKind.DOUBLE)
            CXType_Pointer -> ng_getPointeeType(type).let { TypeRef.Pointer(map(it), ng_isConstQualifiedType(it) != 0u) }
            CXType_ConstantArray -> TypeRef.Array(map(ng_getArrayElementType(type)), ng_getArraySize(type))
            CXType_IncompleteArray -> TypeRef.Array(map(ng_getArrayElementType(type)), null)
            CXType_Typedef -> typedef(type)
            CXType_Elaborated -> map(ng_Type_getNamedType(type))
            CXType_Attributed -> map(ng_Type_getModifiedType(type))
            CXType_Record -> record(ng_getTypeDeclaration(type))
            CXType_Enum -> ng_getTypeDeclaration(type).let { declaration ->
                TypeRef.Named(if (ng_Cursor_isAnonymous(declaration) != 0u) "" else declaration.spelling, NamedKind.ENUM)
            }
            CXType_FunctionProto -> TypeRef.Function(
                result = map(ng_getResultType(type)),
                parameters = List(ng_getNumArgTypes(type)) { map(ng_getArgType(type, it.toUInt())) },
                variadic = ng_isFunctionTypeVariadic(type) != 0u,
            )
            CXType_FunctionNoProto -> TypeRef.Function(map(ng_getResultType(type)), emptyList(), variadic = false)
            CXType_BlockPointer -> TypeRef.Block(map(ng_getPointeeType(type)))
            CXType_ObjCObjectPointer, CXType_ObjCId, CXType_ObjCClass, CXType_ObjCSel, CXType_ObjCTypeParam -> TypeRef.ObjCObject(type.spelling)
            CXType_Vector, CXType_ExtVector -> vector(type)
            else -> TypeRef.Unsupported(type.spelling)
        }
    }

    /**
     * The model does not define system typedefs, so a backend could not see that `simd_float2` hides
     * a type cinterop drops; Objective-C headers use those often enough to look through them here.
     */
    private fun typedef(type: ClangType): TypeRef {
        val declaration = ng_getTypeDeclaration(type)
        if (language == Language.OBJC && !isProjectDeclaration(declaration)) {
            when (map(ng_getCanonicalType(type))) {
                is TypeRef.Unsupported -> return TypeRef.Unsupported(type.spelling)
                is TypeRef.Vector128 -> return TypeRef.Vector128(type.spelling)
                else -> Unit
            }
        }
        return TypeRef.Named(declaration.spelling, NamedKind.TYPEDEF)
    }

    /** Size decides, not the element count: cinterop binds `simd_float3`, which is padded to 16 bytes. */
    private fun vector(type: ClangType): TypeRef =
        if (language == Language.OBJC && ng_Type_getSizeOf(type) == VECTOR_BYTES) TypeRef.Vector128(type.spelling) else TypeRef.Unsupported(type.spelling)

    private fun record(declaration: Cursor): TypeRef {
        if (ng_Cursor_isAnonymous(declaration) != 0u) return TypeRef.InlineRecord(inlineRecord(declaration))
        onRecord(declaration)
        val kind = if (declaration.kind == CXCursor_UnionDecl) NamedKind.UNION else NamedKind.STRUCT
        return TypeRef.Named(declaration.spelling, kind)
    }

    private companion object {
        const val VECTOR_BYTES = 16L

        val INTEGERS = mapOf(
            CXType_Char_U to IntegerKind.CHAR,
            CXType_Char_S to IntegerKind.CHAR,
            CXType_SChar to IntegerKind.SIGNED_CHAR,
            CXType_UChar to IntegerKind.UNSIGNED_CHAR,
            CXType_Short to IntegerKind.SHORT,
            CXType_UShort to IntegerKind.UNSIGNED_SHORT,
            CXType_Int to IntegerKind.INT,
            CXType_UInt to IntegerKind.UNSIGNED_INT,
            CXType_Long to IntegerKind.LONG,
            CXType_ULong to IntegerKind.UNSIGNED_LONG,
            CXType_LongLong to IntegerKind.LONG_LONG,
            CXType_ULongLong to IntegerKind.UNSIGNED_LONG_LONG,
            CXType_WChar to IntegerKind.WCHAR,
            CXType_Char16 to IntegerKind.CHAR16,
            CXType_Char32 to IntegerKind.CHAR32,
        )
    }
}
