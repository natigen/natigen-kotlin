package io.github.pyrlyn.natigen.clang

import io.github.pyrlyn.natigen.bridge.Bridge
import io.github.pyrlyn.natigen.bridge.BridgeItem
import io.github.pyrlyn.natigen.bridge.CDeclarator
import io.github.pyrlyn.natigen.bridge.CppBridge
import io.github.pyrlyn.natigen.clang.native.CXAvailabilityKind
import io.github.pyrlyn.natigen.clang.native.CXCursor_EnumDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_FlagEnum
import io.github.pyrlyn.natigen.clang.native.CXCursor_FunctionDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_LinkageSpec
import io.github.pyrlyn.natigen.clang.native.CXCursor_NSReturnsNotRetained
import io.github.pyrlyn.natigen.clang.native.CXCursor_NSReturnsRetained
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCCategoryDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCClassMethodDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCClassRef
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCDesignatedInitializer
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCInstanceMethodDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCInterfaceDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCPropertyDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCProtocolDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCProtocolRef
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCSuperClassRef
import io.github.pyrlyn.natigen.clang.native.CXCursor_StructDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_TemplateTypeParameter
import io.github.pyrlyn.natigen.clang.native.CXCursor_TypedefDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_UnionDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_VarDecl
import io.github.pyrlyn.natigen.clang.native.CXLinkageKind
import io.github.pyrlyn.natigen.clang.native.CXTranslationUnit
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getArgument
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getNumArguments
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getObjCPropertyAttributes
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getObjCPropertyGetterName
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getObjCPropertySetterName
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isObjCOptional
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isVariadic
import io.github.pyrlyn.natigen.clang.native.ng_getCursorAvailability
import io.github.pyrlyn.natigen.clang.native.ng_getCursorLinkage
import io.github.pyrlyn.natigen.clang.native.ng_getCursorLocation
import io.github.pyrlyn.natigen.clang.native.ng_getCursorResultType
import io.github.pyrlyn.natigen.clang.native.ng_getCursorType
import io.github.pyrlyn.natigen.clang.native.ng_getTypeDeclaration
import io.github.pyrlyn.natigen.clang.native.ng_getTypedefDeclUnderlyingType
import io.github.pyrlyn.natigen.clang.native.ng_isCursorDefinition
import io.github.pyrlyn.natigen.model.CppApi
import io.github.pyrlyn.natigen.model.CppBase
import io.github.pyrlyn.natigen.model.CppFunctionKind
import io.github.pyrlyn.natigen.model.CppPassing
import io.github.pyrlyn.natigen.model.Diagnostic
import io.github.pyrlyn.natigen.model.EnumDecl
import io.github.pyrlyn.natigen.model.Macro
import io.github.pyrlyn.natigen.model.SourceLocation

/**
 * Repeats the declarations of Objective-C++ headers in plain Objective-C, because cinterop cannot
 * read C++ in an Objective-C `.def`. Only declarations change, not the ABI: a C++ reference is a
 * pointer, a pointer to a class is a pointer to an opaque struct, an `enum class` is its integer.
 */
internal class ObjCppCollector(
    private val unit: CXTranslationUnit,
    private val cpp: CppCollector,
    private val api: CppApi,
    /** Headers with C++ and no Objective-C: their functions go into the C++ `.def`. */
    private val cppHeaders: Set<String>,
    private val locate: (Cursor) -> SourceLocation?,
) {
    private val records = api.records.associateBy { it.name.qualified }
    private val enums = api.enums.mapNotNull { enum -> enum.name?.let { it.qualified to enum } }.toMap()
    private val handles = mutableSetOf<String>()
    private val classes = linkedSetOf<String>()
    private val protocols = linkedSetOf<String>()
    private val declaredEnums = mutableListOf<EnumDecl>()
    private val flagEnums = mutableSetOf<String>()
    private val items = mutableListOf<BridgeItem>()
    private val diagnostics = mutableListOf<Diagnostic>()

    fun collect(root: Cursor, imports: List<String>, macros: List<Macro>): Bridge {
        visit(root.children())
        reportCpp()
        // `bool` is a keyword in C++ and a macro of this header in Objective-C.
        val prologue = (listOf("stdbool.h") + imports).distinct().map { "#import <$it>" } + handles.sorted().map { "struct $it;" } +
            classes.map { "@class $it;" } + protocols.map { "@protocol $it;" }
        return Bridge(
            prologue = prologue,
            items = items.toList(),
            epilogue = macros.filter { mixed(it.location) }.flatMap { listOf("#undef ${it.name}", "#define ${it.name} ${it.body}") },
            enums = declaredEnums,
            flagEnums = flagEnums,
            diagnostics = diagnostics,
        )
    }

    private fun visit(cursors: List<Cursor>) {
        for (cursor in cursors) {
            if (cursor.kind == CXCursor_LinkageSpec) {
                visit(cursor.children())
                continue
            }
            val location = locate(cursor) ?: continue
            when (cursor.kind) {
                CXCursor_ObjCClassRef -> classes += cursor.spelling
                CXCursor_ObjCProtocolRef -> protocols += cursor.spelling
                CXCursor_ObjCInterfaceDecl -> if (cursor.tokens(unit).startsWith("@ class")) classes += cursor.spelling else addClass(cursor, location)
                CXCursor_ObjCCategoryDecl -> addClass(cursor, location)
                CXCursor_ObjCProtocolDecl -> if (ng_isCursorDefinition(cursor) != 0u) addClass(cursor, location) else protocols += cursor.spelling
                CXCursor_EnumDecl -> addEnum(cursor, location)
                CXCursor_StructDecl, CXCursor_UnionDecl -> addStruct(cursor, location)
                CXCursor_TypedefDecl -> addTypedef(cursor, location)
                CXCursor_FunctionDecl -> if (mixed(location) && cursor.hasCLinkage) addFunction(cursor, location)
                CXCursor_VarDecl -> if (mixed(location) && ng_getCursorLinkage(cursor) == CXLinkageKind.CXLinkage_External) declare(ng_getCursorType(cursor), cursor.spelling)?.let { items += BridgeItem("extern $it;", "variable '${cursor.spelling}'", location) }
            }
        }
    }

    /** C++ next to Objective-C has no `.def` it could go into: one language would not read the other. */
    private fun reportCpp() {
        val subjects = api.functions.filter { it.kind == CppFunctionKind.FUNCTION && mixed(it.location) }.map { "${it.kind.description} '${it.qualified}'" to it.location } +
            api.records.filter { it.complete && !(it.isValue && it.name.isGlobal) && mixed(it.location) }.map { "C++ class '${it.name.qualified}'" to it.location }
        for ((subject, location) in subjects) {
            diagnostics += CppBridge.notBridged(subject, "it is declared next to Objective-C; move it to a header without Objective-C", location)
        }
        diagnostics += api.skipped.filter { it.location?.let(::mixed) == true }
    }

    private fun mixed(location: SourceLocation) = location.file !in cppHeaders

    // Objective-C

    private fun addClass(cursor: Cursor, location: SourceLocation) {
        val children = cursor.children()
        fun references(kind: UInt) = children.filter { it.kind == kind }.map { it.spelling }
        val conformance = references(CXCursor_ObjCProtocolRef).takeIf { it.isNotEmpty() }?.joinToString(", ", " <", ">").orEmpty()
        val (subject, head) = when (cursor.kind) {
            CXCursor_ObjCProtocolDecl -> "protocol '${cursor.spelling}'" to "@protocol ${cursor.spelling}"
            CXCursor_ObjCCategoryDecl -> references(CXCursor_ObjCClassRef).firstOrNull().orEmpty().let { "category '$it(${cursor.spelling})'" to "@interface $it (${cursor.spelling})" }
            else -> {
                classes += cursor.spelling
                val parameters = references(CXCursor_TemplateTypeParameter).takeIf { it.isNotEmpty() }?.joinToString(", ", "<", ">").orEmpty()
                val superclass = references(CXCursor_ObjCSuperClassRef).firstOrNull()?.let { " : $it" }.orEmpty()
                "class '${cursor.spelling}'" to "@interface ${cursor.spelling}$parameters$superclass"
            }
        }
        items += BridgeItem(head + conformance, "Objective-C $subject", location, block = subject, opensBlock = true)
        val properties = children.filter { it.kind == CXCursor_ObjCPropertyDecl }.map { fileLocation(ng_getCursorLocation(it)) }.toSet()
        for (child in children) {
            val code = when (child.kind) {
                CXCursor_ObjCPropertyDecl -> property(child)
                // clang synthesises accessors at the property's own location; the property stands for them.
                CXCursor_ObjCInstanceMethodDecl, CXCursor_ObjCClassMethodDecl -> if (fileLocation(ng_getCursorLocation(child)) in properties) continue else method(child)
                else -> continue
            }
            val member = "Objective-C member '${child.spelling}' of $subject"
            val place = locate(child) ?: location
            if (code == null) {
                diagnostics += CppBridge.notBridged(member, "it passes a C++ type by value that Objective-C cannot declare", place)
                continue
            }
            val requirement = if (cursor.kind != CXCursor_ObjCProtocolDecl) "" else if (ng_Cursor_isObjCOptional(child) != 0u) "@optional " else "@required "
            items += BridgeItem("$requirement$code${attributes(child)};", member, place, block = subject)
        }
        items += BridgeItem("@end", null, location, block = subject)
    }

    private fun attributes(cursor: Cursor): String {
        val unavailable = ng_getCursorAvailability(cursor) == CXAvailabilityKind.CXAvailability_NotAvailable
        val names = cursor.children().mapNotNull { ATTRIBUTES[it.kind] } + listOfNotNull("unavailable".takeIf { unavailable })
        return names.distinct().joinToString("") { " __attribute__(($it))" }
    }

    private fun method(cursor: Cursor): String? {
        val sign = if (cursor.kind == CXCursor_ObjCClassMethodDecl) "+" else "-"
        val result = declare(ng_getCursorResultType(cursor), "") ?: return null
        val parameters = List(ng_Cursor_getNumArguments(cursor).coerceAtLeast(0)) { ng_Cursor_getArgument(cursor, it.toUInt()) }
        if (parameters.isEmpty()) return "$sign ($result)${cursor.spelling}"
        val labels = cursor.spelling.split(':')
        val pieces = parameters.mapIndexed { index, parameter ->
            val type = declare(ng_getCursorType(parameter), "") ?: return null
            "${labels.getOrElse(index) { "" }}:($type)${parameter.spelling.ifEmpty { "arg$index" }}"
        }
        return "$sign ($result)${pieces.joinToString(" ")}" + if (ng_Cursor_isVariadic(cursor) != 0u) ", ..." else ""
    }

    private fun property(cursor: Cursor): String? {
        val declaration = declare(ng_getCursorType(cursor), cursor.spelling) ?: return null
        val flags = ng_Cursor_getObjCPropertyAttributes(cursor, 0u)
        val attributes = PROPERTY_ATTRIBUTES.filterKeys { flags and it != 0u }.values.map {
            when (it) {
                "getter" -> "getter=${ng_Cursor_getObjCPropertyGetterName(cursor).consume()}"
                "setter" -> "setter=${ng_Cursor_getObjCPropertySetterName(cursor).consume()}"
                else -> it
            }
        }
        return "@property " + (if (attributes.isEmpty()) "" else attributes.joinToString(", ", "(", ") ")) + declaration
    }

    // C

    private fun addEnum(cursor: Cursor, location: SourceLocation) {
        val enum = api.enums.firstOrNull { it.location == location && it.isC } ?: return
        if (enum.constants.isEmpty()) return
        val name = enum.name?.qualified.orEmpty()
        val integer = CDeclarator.declare(enum.integerType, "") ?: return
        val constants = enum.constants.joinToString(", ") { "${it.name} = ${it.value}" }
        val flags = cursor.children().any { it.kind == CXCursor_FlagEnum }
        val item = if (name.isEmpty()) "enum : $integer { $constants };" else "typedef enum $name : $integer { $constants } ${if (flags) "__attribute__((flag_enum)) " else ""}$name;"
        if (items.any { it.code == item }) return
        items += BridgeItem(item, "enum '$name'", location)
        if (name.isEmpty()) return
        declaredEnums += EnumDecl(name, enum.integerType, fixedType = true, constants = enum.constants, location = location)
        if (flags) flagEnums += name
    }

    private fun addStruct(cursor: Cursor, location: SourceLocation) {
        val record = records[cursor.spelling]?.takeIf { it.isValue && it.name.isGlobal } ?: return
        if (ng_isCursorDefinition(cursor) == 0u) return
        val text = cursor.tokens(unit)
        // `typedef struct { ... } Name;` is written as a whole by its typedef.
        if (text.substringBefore('{').trim() == record.keyword) return
        items += BridgeItem("$text;", "struct '${cursor.spelling}'", location)
        items += BridgeItem("typedef ${record.keyword} ${cursor.spelling} ${cursor.spelling};", null, location)
    }

    private fun addTypedef(cursor: Cursor, location: SourceLocation) {
        val underlying = ng_getTypedefDeclUnderlyingType(cursor)
        val declaration = ng_getTypeDeclaration(underlying)
        if (declaration.kind == CXCursor_EnumDecl && declaration.spelling == cursor.spelling) return
        val item = when {
            declaration.kind != CXCursor_StructDecl && declaration.kind != CXCursor_UnionDecl -> declare(underlying, cursor.spelling)?.let { "typedef $it;" }
            declaration.spelling != cursor.spelling -> declare(underlying, cursor.spelling)?.let { "typedef $it;" }
            else -> cursor.tokens(unit).takeIf { it.substringBefore('{').split(' ').size <= ANONYMOUS_TYPEDEF_WORDS && '{' in it }?.let { "$it;" }
        } ?: return
        items += BridgeItem(item, null, location)
    }

    private fun addFunction(cursor: Cursor, location: SourceLocation) {
        val subject = "function '${cursor.spelling}'"
        val parameters = List(ng_Cursor_getNumArguments(cursor).coerceAtLeast(0)) { ng_Cursor_getArgument(cursor, it.toUInt()) }
            .map { declare(ng_getCursorType(it), it.spelling) } + listOfNotNull("...".takeIf { ng_Cursor_isVariadic(cursor) != 0u })
        val declaration = if (null in parameters) null else declare(ng_getCursorResultType(cursor), "${cursor.spelling}(${parameters.joinToString(", ").ifEmpty { "void" }})")
        if (declaration == null) {
            diagnostics += CppBridge.notBridged(subject, "it passes a C++ type by value that Objective-C cannot declare", location)
        } else {
            items += BridgeItem("$declaration${attributes(cursor)};", subject, location)
        }
    }

    // Types

    /** [type] declaring [name] in Objective-C, or null when it has no such form. */
    private fun declare(type: ClangType, name: String): String? {
        val mapped = cpp.type(type)
        val c = when (val base = mapped.base) {
            is CppBase.Enum -> enums[base.name.qualified]?.takeUnless { it.isC }?.let { CDeclarator.declare(it.integerType, "") }
            is CppBase.Record -> {
                val record = cpp.record(base.name)
                if (record.isValue && record.name.isGlobal) null else "struct ${record.cName}".also { handles += record.cName }
            }
            is CppBase.Plain -> null
            is CppBase.Text, is CppBase.UniquePointer -> return null
            // The compiler has the last word: this may be an Objective-C type the C++ model does not know.
            is CppBase.Unsupported -> return spelled(type, name)
        }
        if (c == null) {
            return if (mapped.passing == CppPassing.REFERENCE) spelled(type, name)?.replaceFirst("&", "* _Nonnull ") else spelled(type, name)
        }
        if (mapped.base is CppBase.Record && mapped.passing == CppPassing.VALUE) return null
        val pointer = when (mapped.passing) {
            CppPassing.VALUE -> ""
            CppPassing.REFERENCE -> " * _Nonnull"
            CppPassing.POINTER -> " *" + (NULLABILITY.find(type.spelling)?.value?.let { " $it" } ?: "")
        }
        return "${if (mapped.constant && pointer.isNotEmpty()) "const " else ""}$c$pointer" + if (name.isEmpty()) "" else " $name"
    }

    /** clang's own spelling with [name] put where C wants it: `void (^ _Nonnull handler)(int)`, `int values[4]`. */
    private fun spelled(type: ClangType, name: String): String? {
        val text = type.spelling
        if ("::" in text) return null
        if (name.isEmpty()) return text
        val declarator = DECLARATOR.find(text)
        return when {
            declarator != null -> text.replaceRange(declarator.range, "${declarator.value.dropLast(1)} $name)")
            text.endsWith("]") && '[' in text -> "${text.substringBefore('[')}$name[${text.substringAfter('[')}"
            else -> "$text $name"
        }
    }

    private companion object {
        const val ANONYMOUS_TYPEDEF_WORDS = 3
        val NULLABILITY = Regex("_Nonnull|_Nullable|_Null_unspecified")
        val DECLARATOR = Regex("""\([\^*][^()]*\)""")
        val ATTRIBUTES = mapOf(
            CXCursor_ObjCDesignatedInitializer to "objc_designated_initializer",
            CXCursor_NSReturnsRetained to "ns_returns_retained",
            CXCursor_NSReturnsNotRetained to "ns_returns_not_retained",
        )

        /** `CXObjCPropertyAttrKind` */
        val PROPERTY_ATTRIBUTES = mapOf(
            0x01u to "readonly", 0x02u to "getter", 0x04u to "assign", 0x08u to "readwrite", 0x10u to "retain", 0x20u to "copy", 0x40u to "nonatomic",
            0x80u to "setter", 0x100u to "atomic", 0x200u to "weak", 0x400u to "strong", 0x800u to "unsafe_unretained", 0x1000u to "class",
        )
    }
}
