package io.github.pyrlyn.natigen

import io.github.pyrlyn.natigen.model.ApiModel
import io.github.pyrlyn.natigen.model.Availability
import io.github.pyrlyn.natigen.model.HeaderRole
import io.github.pyrlyn.natigen.model.ObjCMember
import io.github.pyrlyn.natigen.model.ObjCMemberKind
import io.github.pyrlyn.natigen.model.Record
import io.github.pyrlyn.natigen.model.SourceLocation
import io.github.pyrlyn.natigen.model.TypeRef

/**
 * A stable text dump of an [ApiModel] for golden tests. Types use a prefix notation
 * (`ptr<const char>`, `fn(int) -> void`) so nothing depends on C declarator syntax. System headers
 * and the target triple are left out: they differ between machines.
 */
object ApiModelPrinter {
    fun print(model: ApiModel, relativeTo: String): String = buildString {
        fun where(location: SourceLocation) = "@${location.file.removePrefix("$relativeTo/")}:${location.line}"
        appendLine("language ${model.language.id}")
        model.headers.filter { it.role != HeaderRole.SYSTEM }.forEach { appendLine("header ${it.role.name.lowercase()} ${it.includeName}") }
        model.functions.forEach { function ->
            val parameters = function.parameters.map { "${type(it.type)} ${it.name}".trim() } + listOfNotNull("...".takeIf { function.variadic })
            appendLine("function ${function.name}(${parameters.joinToString(", ")}) -> ${type(function.result)}${availability(function.availability)} ${where(function.location)}")
        }
        model.records.forEach { appendLine("${record(it)} ${where(it.location)}") }
        model.enums.forEach { enum ->
            val constants = enum.constants.joinToString(", ") { "${it.name}=${it.value}" }
            val fixed = if (enum.fixedType) " fixed" else ""
            appendLine("enum ${enum.name.ifEmpty { "<anonymous>" }} : ${type(enum.integerType)}$fixed { $constants } ${where(enum.location)}")
        }
        model.typedefs.forEach { appendLine("typedef ${it.name} = ${type(it.target)} ${where(it.location)}") }
        model.macros.forEach { appendLine("macro ${it.name} = ${it.body} ${where(it.location)}") }
        model.cppDeclarations.forEach { appendLine("c++ ${it.kind.name.lowercase()} ${it.name} ${where(it.location)}") }
        model.objcDeclarations.forEach { declaration ->
            val superclass = declaration.superclass?.let { " : $it" }.orEmpty()
            val protocols = if (declaration.protocols.isEmpty()) "" else " <${declaration.protocols.joinToString(", ")}>"
            appendLine("${declaration.kind.description} ${declaration.name}$superclass$protocols${availability(declaration.availability)} ${where(declaration.location)}")
            declaration.members.forEach { appendLine("  ${member(it)} ${where(it.location)}") }
        }
    }

    private fun member(member: ObjCMember): String {
        val parameters = member.parameters.map(::type) + listOfNotNull("...".takeIf { member.variadic })
        val signature = if (member.kind == ObjCMemberKind.PROPERTY) ": ${type(member.result)}" else "(${parameters.joinToString(", ")}) -> ${type(member.result)}"
        val optional = if (member.optional) " optional" else ""
        return "${member.kind.prefix}${member.name}$signature$optional${availability(member.availability)}"
    }

    private fun availability(availability: Availability): String =
        listOfNotNull(availability.introduced?.let { "since=$it" }, "deprecated".takeIf { availability.deprecated }, "unavailable".takeIf { availability.unavailable })
            .joinToString("") { " $it" }

    private fun record(record: Record): String {
        val head = "${record.kind.keyword} ${record.name.ifEmpty { "<anonymous>" }}"
        if (!record.complete) return "$head opaque"
        val fields = record.fields.joinToString("; ") { field ->
            val bits = field.bitWidth?.let { " : $it" }.orEmpty()
            "${type(field.type)} ${field.name.ifEmpty { "<member>" }}$bits"
        }
        val packed = if (record.packed) " packed" else ""
        return "$head { $fields } size=${record.size} align=${record.alignment}$packed"
    }

    private fun type(type: TypeRef): String = when (type) {
        TypeRef.Void -> "void"
        TypeRef.Bool -> "bool"
        is TypeRef.Integer -> type.kind.spelling
        is TypeRef.Floating -> type.kind.spelling
        is TypeRef.Pointer -> "ptr<${if (type.constPointee) "const " else ""}${type(type.pointee)}>"
        is TypeRef.Array -> "array<${type(type.element)}, ${type.size ?: "flexible"}>"
        is TypeRef.Function -> {
            val parameters = type.parameters.map(::type) + listOfNotNull("...".takeIf { type.variadic })
            "fn(${parameters.joinToString(", ")}) -> ${type(type.result)}"
        }
        is TypeRef.Named -> "${type.kind.keyword} ${type.name.ifEmpty { "<anonymous>" }}"
        is TypeRef.InlineRecord -> "inline ${record(type.record)}"
        is TypeRef.Block -> "block<${type(type.signature)}>"
        is TypeRef.ObjCObject -> "objc<${type.spelling}>"
        is TypeRef.Vector128 -> "vector128<${type.spelling}>"
        is TypeRef.Unsupported -> "unsupported<${type.spelling}>"
    }
}
