package io.github.pyrlyn.natigen.bridge

import io.github.pyrlyn.natigen.model.TypeRef

/** Writes C declarations such as `int (*callback)(int, void *)` from a [TypeRef]. */
object CDeclarator {
    /** [type] declaring [name]; an empty name gives the type alone. Null when C has no such type. */
    fun declare(type: TypeRef, name: String): String? = when (type) {
        TypeRef.Void -> join("void", name)
        TypeRef.Bool -> join("bool", name)
        is TypeRef.Integer -> join(type.kind.spelling, name)
        is TypeRef.Floating -> join(type.kind.spelling, name)
        // The body of the .def is C++, where a tag needs no keyword.
        is TypeRef.Named -> join(type.name, name).takeIf { type.name.isNotEmpty() }
        is TypeRef.Pointer -> pointer(type, name)
        is TypeRef.Array -> declare(type.element, "$name[${type.size ?: ""}]")
        is TypeRef.Function -> function(type, name)
        is TypeRef.InlineRecord, is TypeRef.Block, is TypeRef.ObjCObject, is TypeRef.Vector128, is TypeRef.Unsupported -> null
    }

    private fun pointer(type: TypeRef.Pointer, name: String): String? {
        val pointee = type.pointee
        val inner = if (pointee is TypeRef.Function || pointee is TypeRef.Array) "(*$name)" else "*$name"
        if (!type.constPointee) return declare(pointee, inner)
        // `const` binds to the innermost declarator: before a plain type, after the star of a pointer.
        return if (pointee is TypeRef.Pointer) declare(pointee, "const $inner") else declare(pointee, inner)?.let { "const $it" }
    }

    private fun function(type: TypeRef.Function, name: String): String? {
        val parameters = type.parameters.map { declare(it, "") ?: return null } + listOfNotNull("...".takeIf { type.variadic })
        return declare(type.result, "$name(${parameters.joinToString(", ").ifEmpty { "void" }})")
    }

    private fun join(type: String, name: String): String = if (name.isEmpty()) type else "$type $name"
}
