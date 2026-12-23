package io.github.pyrlyn.natigen.clang

import io.github.pyrlyn.natigen.clang.native.CXCursor_CXXAccessSpecifier
import io.github.pyrlyn.natigen.clang.native.CXCursor_CXXBaseSpecifier
import io.github.pyrlyn.natigen.clang.native.CXCursor_CXXMethod
import io.github.pyrlyn.natigen.clang.native.CXCursor_ClassDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ClassTemplate
import io.github.pyrlyn.natigen.clang.native.CXCursor_ClassTemplatePartialSpecialization
import io.github.pyrlyn.natigen.clang.native.CXCursor_Constructor
import io.github.pyrlyn.natigen.clang.native.CXCursor_ConversionFunction
import io.github.pyrlyn.natigen.clang.native.CXCursor_Destructor
import io.github.pyrlyn.natigen.clang.native.CXCursor_EnumConstantDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_EnumDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_FieldDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_FunctionDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_FunctionTemplate
import io.github.pyrlyn.natigen.clang.native.CXCursor_LinkageSpec
import io.github.pyrlyn.natigen.clang.native.CXCursor_MacroDefinition
import io.github.pyrlyn.natigen.clang.native.CXCursor_Namespace
import io.github.pyrlyn.natigen.clang.native.CXCursor_PackedAttr
import io.github.pyrlyn.natigen.clang.native.CXCursor_StructDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_TypeAliasDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_TypeAliasTemplateDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_TypedefDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_UnionDecl
import io.github.pyrlyn.natigen.clang.native.CXTranslationUnit
import io.github.pyrlyn.natigen.clang.native.CXType_UChar
import io.github.pyrlyn.natigen.clang.native.CXType_UInt
import io.github.pyrlyn.natigen.clang.native.CXType_ULong
import io.github.pyrlyn.natigen.clang.native.CXType_ULongLong
import io.github.pyrlyn.natigen.clang.native.CXType_UShort
import io.github.pyrlyn.natigen.clang.native.CXType_Char_U
import io.github.pyrlyn.natigen.clang.native.CXType_FunctionProto
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getArgument
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getNumArguments
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isAnonymous
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isAnonymousRecordDecl
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isBitField
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isMacroFunctionLike
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isNull
import io.github.pyrlyn.natigen.clang.native.ng_EnumDecl_isScoped
import io.github.pyrlyn.natigen.clang.native.ng_Type_getAlignOf
import io.github.pyrlyn.natigen.clang.native.ng_Type_getSizeOf
import io.github.pyrlyn.natigen.clang.native.ng_getCanonicalType
import io.github.pyrlyn.natigen.clang.native.ng_getCursorDefinition
import io.github.pyrlyn.natigen.clang.native.ng_getCursorLocation
import io.github.pyrlyn.natigen.clang.native.ng_getCursorResultType
import io.github.pyrlyn.natigen.clang.native.ng_getCursorType
import io.github.pyrlyn.natigen.clang.native.ng_getEnumConstantDeclUnsignedValue
import io.github.pyrlyn.natigen.clang.native.ng_getEnumConstantDeclValue
import io.github.pyrlyn.natigen.clang.native.ng_getEnumDeclIntegerType
import io.github.pyrlyn.natigen.clang.native.ng_getFieldDeclBitWidth
import io.github.pyrlyn.natigen.clang.native.ng_getTypeDeclaration
import io.github.pyrlyn.natigen.clang.native.ng_getTypedefDeclUnderlyingType
import io.github.pyrlyn.natigen.clang.native.ng_isFunctionTypeVariadic
import io.github.pyrlyn.natigen.model.CppDeclaration
import io.github.pyrlyn.natigen.model.CppKind
import io.github.pyrlyn.natigen.model.EnumConstant
import io.github.pyrlyn.natigen.model.EnumDecl
import io.github.pyrlyn.natigen.model.Field
import io.github.pyrlyn.natigen.model.FunctionDecl
import io.github.pyrlyn.natigen.model.Language
import io.github.pyrlyn.natigen.model.Macro
import io.github.pyrlyn.natigen.model.Parameter
import io.github.pyrlyn.natigen.model.Record
import io.github.pyrlyn.natigen.model.RecordKind
import io.github.pyrlyn.natigen.model.SourceLocation
import io.github.pyrlyn.natigen.model.TypeRef
import io.github.pyrlyn.natigen.model.Typedef
import io.github.pyrlyn.natigen.clang.native.CXAvailabilityKind
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCCategoryDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCClassMethodDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCClassRef
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCInstanceMethodDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCInterfaceDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCPropertyDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCProtocolDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCProtocolRef
import io.github.pyrlyn.natigen.clang.native.CXCursor_ObjCSuperClassRef
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isObjCOptional
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isVariadic
import io.github.pyrlyn.natigen.clang.native.ng_getCursorAvailability
import io.github.pyrlyn.natigen.model.Availability
import io.github.pyrlyn.natigen.model.ObjCDeclaration
import io.github.pyrlyn.natigen.model.ObjCKind
import io.github.pyrlyn.natigen.model.ObjCMember
import io.github.pyrlyn.natigen.model.ObjCMemberKind

/** Declarations gathered from the project headers of one translation unit. */
internal class CollectedDeclarations(
    val functions: List<FunctionDecl>,
    val records: List<Record>,
    val enums: List<EnumDecl>,
    val typedefs: List<Typedef>,
    val macros: List<Macro>,
    val cppDeclarations: List<CppDeclaration>,
    val objcDeclarations: List<ObjCDeclaration>,
)

/**
 * Walks the translation unit and keeps the declarations whose location [locate] maps to a project
 * header. Redeclarations collapse by name; a definition wins over a forward declaration.
 */
internal class DeclarationCollector(
    private val unit: CXTranslationUnit,
    private val language: Language,
    private val collectDocumentation: Boolean,
    private val target: TargetTriple,
    private val locate: (Cursor) -> SourceLocation?,
) {
    private val functions = linkedMapOf<String, FunctionDecl>()
    private val records = linkedMapOf<String, Record>()
    private val recordsInProgress = mutableSetOf<String>()
    private val enums = linkedMapOf<String, EnumDecl>()
    private val typedefs = linkedMapOf<String, Typedef>()
    private val macros = linkedMapOf<String, Macro>()
    private val cppDeclarations = mutableListOf<CppDeclaration>()
    private val objcDeclarations = linkedMapOf<String, ObjCDeclaration>()
    private val types = TypeMapper(
        onRecord = ::addRecord,
        inlineRecord = { buildRecord(it, name = "") },
        language = language,
        isProjectDeclaration = { locate(it) != null },
    )

    fun collect(root: Cursor): CollectedDeclarations {
        // At file scope a C++ header gives functions C++ linkage unless they sit in extern "C".
        visit(root.children(), if (language == Language.CPP) Scope.CPP_LINKAGE else Scope.C)
        return CollectedDeclarations(
            functions = functions.values.sortedBy { it.name },
            records = records.values.sortedBy { it.name },
            enums = enums.values.sortedBy { it.name },
            typedefs = typedefs.values.sortedBy { it.name },
            macros = macros.values.sortedBy { it.name },
            cppDeclarations = cppDeclarations.distinct().sortedWith(compareBy({ it.location.file }, { it.location.line })),
            objcDeclarations = objcDeclarations.values.sortedWith(compareBy({ it.name }, { it.kind })),
        )
    }

    private fun documentation(cursor: Cursor) = if (collectDocumentation && locate(cursor) != null) cursor.documentation() else null

    /** Where a declaration sits: plain C, C++ with C++ linkage, or inside a C++ namespace. */
    private enum class Scope { C, CPP_LINKAGE, NAMESPACE }

    private fun visit(cursors: List<Cursor>, scope: Scope) {
        for (cursor in cursors) {
            val location = locate(cursor)
            if (location == null && cursor.kind != CXCursor_LinkageSpec && cursor.kind != CXCursor_Namespace) continue
            when (cursor.kind) {
                CXCursor_LinkageSpec -> visit(cursor.children(), if (isExternC(cursor)) Scope.C else Scope.CPP_LINKAGE)
                CXCursor_Namespace -> visit(cursor.children(), Scope.NAMESPACE)
                else -> if (location != null) declaration(cursor, location, scope)
            }
        }
    }

    private fun declaration(cursor: Cursor, location: SourceLocation, scope: Scope) {
        val kind = cursor.kind
        cppKind(cursor, scope)?.let {
            cppDeclarations += CppDeclaration(cursor.spelling, it, location, documentation(cursor))
            return
        }
        when (kind) {
            CXCursor_FunctionDecl -> addFunction(cursor, location)
            CXCursor_StructDecl, CXCursor_UnionDecl -> if (ng_Cursor_isAnonymous(cursor) == 0u) addRecord(cursor)
            CXCursor_EnumDecl -> addEnum(cursor, location)
            CXCursor_TypedefDecl -> addTypedef(cursor, location)
            CXCursor_MacroDefinition -> addMacro(cursor, location)
            CXCursor_ObjCInterfaceDecl -> addObjC(cursor, location, ObjCKind.CLASS)
            CXCursor_ObjCProtocolDecl -> addObjC(cursor, location, ObjCKind.PROTOCOL)
            CXCursor_ObjCCategoryDecl -> addObjC(cursor, location, ObjCKind.CATEGORY)
        }
    }

    /** The C++ construct [cursor] is, or null when C can express it. */
    private fun cppKind(cursor: Cursor, scope: Scope): CppKind? {
        if (language != Language.CPP) return null
        return when (cursor.kind) {
            CXCursor_ClassDecl -> CppKind.CLASS
            CXCursor_ClassTemplate, CXCursor_ClassTemplatePartialSpecialization -> CppKind.CLASS_TEMPLATE
            CXCursor_FunctionTemplate -> CppKind.FUNCTION_TEMPLATE
            CXCursor_TypeAliasTemplateDecl -> CppKind.ALIAS_TEMPLATE
            CXCursor_TypeAliasDecl -> CppKind.TYPE_ALIAS
            CXCursor_StructDecl, CXCursor_UnionDecl -> CppKind.CLASS.takeIf { hasClassMembers(cursor) } ?: namespaced(scope)
            CXCursor_EnumDecl -> CppKind.SCOPED_ENUM.takeIf { ng_EnumDecl_isScoped(cursor) != 0u } ?: namespaced(scope)
            CXCursor_FunctionDecl -> CppKind.CXX_FUNCTION.takeIf { scope != Scope.C }
            CXCursor_MacroDefinition -> null
            else -> namespaced(scope)
        }
    }

    private fun namespaced(scope: Scope): CppKind? = CppKind.NAMESPACE_MEMBER.takeIf { scope == Scope.NAMESPACE }

    private fun hasClassMembers(cursor: Cursor): Boolean = cursor.children().any { it.kind in CLASS_MEMBER_KINDS }

    /** `extern "C"` as opposed to `extern "C++"`; libclang only exposes the difference through tokens. */
    private fun isExternC(cursor: Cursor): Boolean = cursor.tokens(unit).startsWith(EXTERN_C)

    private fun addFunction(cursor: Cursor, location: SourceLocation) {
        if (cursor.spelling in functions) return
        functions[cursor.spelling] = run {
            val parameters = List(ng_Cursor_getNumArguments(cursor).coerceAtLeast(0)) {
                val argument = ng_Cursor_getArgument(cursor, it.toUInt())
                Parameter(argument.spelling, adjustParameter(types.map(ng_getCursorType(argument))), documentation(argument))
            }
            // `int f();` has no prototype: unknown parameters, which is not the same as `...`.
            val type = ng_getCursorType(cursor)
            val variadic = type.kind == CXType_FunctionProto && ng_isFunctionTypeVariadic(type) != 0u
            FunctionDecl(cursor.spelling, types.map(ng_getCursorResultType(cursor)), parameters, variadic, location, documentation(cursor), type.kind == CXType_FunctionProto, availability(cursor))
        }
    }

    /** C adjusts an array parameter (`int v[8]`) to a pointer to its element. */
    private fun adjustParameter(type: TypeRef): TypeRef = if (type is TypeRef.Array) TypeRef.Pointer(type.element, constPointee = false) else type

    private fun addRecord(cursor: Cursor) {
        val location = locate(cursor) ?: return
        val name = cursor.spelling
        // A struct that points to itself reaches here again while it is being built.
        if (name in recordsInProgress || records[name]?.complete == true) return
        val definition = ng_getCursorDefinition(cursor)
        if (ng_Cursor_isNull(definition) != 0u) {
            if (name !in records) records[name] = opaqueRecord(cursor, name, location)
            return
        }
        recordsInProgress += name
        try {
            records[name] = buildRecord(definition, name)
        } finally {
            recordsInProgress -= name
        }
    }

    private fun opaqueRecord(cursor: Cursor, name: String, location: SourceLocation): Record =
        Record(name, recordKind(cursor), emptyList(), complete = false, packed = false, size = null, alignment = null, location = location, documentation = documentation(cursor))

    private fun buildRecord(definition: Cursor, name: String): Record {
        val fields = mutableListOf<Field>()
        var packed = false
        for (child in definition.children()) {
            when (child.kind) {
                CXCursor_FieldDecl -> fields += Field(
                    name = child.spelling,
                    type = types.map(ng_getCursorType(child)),
                    bitWidth = ng_getFieldDeclBitWidth(child).takeIf { ng_Cursor_isBitField(child) != 0u },
                    documentation = documentation(child),
                )
                CXCursor_StructDecl, CXCursor_UnionDecl -> when {
                    // C11 anonymous member: its fields belong to the enclosing record.
                    ng_Cursor_isAnonymousRecordDecl(child) != 0u -> fields += Field("", types.map(ng_getCursorType(child)), null, documentation(child))
                    // A named nested type is a file-scope type in C.
                    ng_Cursor_isAnonymous(child) == 0u -> addRecord(child)
                }
                CXCursor_EnumDecl -> locate(child)?.let { addEnum(child, it) }
                CXCursor_PackedAttr -> packed = true
            }
        }
        val type = ng_getCursorType(definition)
        return Record(
            name = name,
            kind = recordKind(definition),
            fields = fields,
            complete = true,
            packed = packed,
            size = ng_Type_getSizeOf(type).takeIf { it >= 0 },
            alignment = ng_Type_getAlignOf(type).takeIf { it >= 0 },
            location = locate(definition) ?: SourceLocation("", 0, 0),
            documentation = documentation(definition),
        )
    }

    private fun recordKind(cursor: Cursor): RecordKind = if (cursor.kind == CXCursor_UnionDecl) RecordKind.UNION else RecordKind.STRUCT

    private fun addTypedef(cursor: Cursor, location: SourceLocation) {
        val name = cursor.spelling
        if (name in typedefs) return
        val underlying = ng_getTypedefDeclUnderlyingType(cursor)
        val declaration = ng_getTypeDeclaration(underlying)
        // `typedef enum { ... } name;` is known by the typedef's name, in C and in cinterop.
        if (declaration.kind == CXCursor_EnumDecl && ng_Cursor_isAnonymous(declaration) != 0u) {
            locate(declaration)?.let { enumLocation ->
                enums.remove(enumLocation.toString())
                addEnum(declaration, enumLocation, name)
            }
        }
        typedefs[name] = Typedef(name, types.map(underlying), location, documentation(cursor))
    }

    private fun addEnum(cursor: Cursor, location: SourceLocation, typedefName: String? = null) {
        val name = typedefName ?: if (ng_Cursor_isAnonymous(cursor) != 0u) "" else cursor.spelling
        val key = name.ifEmpty { location.toString() }
        if (enums[key]?.constants?.isNotEmpty() == true) return
        val integerType = ng_getEnumDeclIntegerType(cursor)
        val unsigned = ng_getCanonicalType(integerType).kind in UNSIGNED_KINDS
        val constants = cursor.children().filter { it.kind == CXCursor_EnumConstantDecl }.map {
            val value = if (unsigned) ng_getEnumConstantDeclUnsignedValue(it).toLong() else ng_getEnumConstantDeclValue(it)
            EnumConstant(it.spelling, value, documentation(it))
        }
        enums[key] = EnumDecl(name, types.map(integerType), hasFixedType(cursor), constants, location, documentation(cursor))
    }

    /** `enum E : uint8_t { ... }`: a `:` between the name and the opening brace. */
    private fun hasFixedType(cursor: Cursor): Boolean =
        cursor.tokens(unit).substringBefore("{").split(' ').any { it == ":" }

    private fun addObjC(cursor: Cursor, location: SourceLocation, kind: ObjCKind) {
        val children = cursor.children()
        fun references(kind: UInt) = children.filter { it.kind == kind }.map { it.spelling }
        val name = when (kind) {
            ObjCKind.CATEGORY -> "${references(CXCursor_ObjCClassRef).firstOrNull().orEmpty()}(${cursor.spelling})"
            else -> cursor.spelling
        }
        val key = "${kind.name} $name"
        // `@protocol P;` comes back with no children; the definition replaces it.
        if (objcDeclarations[key]?.members?.isNotEmpty() == true) return
        val properties = children.filter { it.kind == CXCursor_ObjCPropertyDecl }.map { ng_getCursorLocation(it).let(::fileLocation) }.toSet()
        objcDeclarations[key] = ObjCDeclaration(
            name = name,
            kind = kind,
            superclass = references(CXCursor_ObjCSuperClassRef).firstOrNull(),
            protocols = references(CXCursor_ObjCProtocolRef),
            // clang synthesises accessors at the property's own location; the property stands for them.
            members = children.mapNotNull { child -> objcMember(child).takeIf { child.kind == CXCursor_ObjCPropertyDecl || fileLocation(ng_getCursorLocation(child)) !in properties } },
            availability = availability(cursor),
            location = location,
            documentation = documentation(cursor),
        )
    }

    private fun objcMember(cursor: Cursor): ObjCMember? {
        val kind = when (cursor.kind) {
            CXCursor_ObjCInstanceMethodDecl -> ObjCMemberKind.INSTANCE_METHOD
            CXCursor_ObjCClassMethodDecl -> ObjCMemberKind.CLASS_METHOD
            CXCursor_ObjCPropertyDecl -> ObjCMemberKind.PROPERTY
            else -> return null
        }
        val isProperty = kind == ObjCMemberKind.PROPERTY
        return ObjCMember(
            name = cursor.spelling,
            kind = kind,
            result = types.map(if (isProperty) ng_getCursorType(cursor) else ng_getCursorResultType(cursor)),
            parameters = if (isProperty) emptyList() else List(ng_Cursor_getNumArguments(cursor).coerceAtLeast(0)) {
                adjustParameter(types.map(ng_getCursorType(ng_Cursor_getArgument(cursor, it.toUInt()))))
            },
            variadic = !isProperty && ng_Cursor_isVariadic(cursor) != 0u,
            optional = ng_Cursor_isObjCOptional(cursor) != 0u,
            availability = availability(cursor),
            location = locate(cursor) ?: return null,
        )
    }

    /** Read for Objective-C only: C bindings have never reported availability. */
    private fun availability(cursor: Cursor): Availability {
        if (language != Language.OBJC) return Availability.ALWAYS
        val kind = ng_getCursorAvailability(cursor)
        return Availability(
            introduced = target.availabilityPlatform?.let { introduced(cursor, it) },
            deprecated = kind == CXAvailabilityKind.CXAvailability_Deprecated,
            unavailable = kind == CXAvailabilityKind.CXAvailability_NotAvailable,
        )
    }

    private fun addMacro(cursor: Cursor, location: SourceLocation) {
        if (ng_Cursor_isMacroFunctionLike(cursor) != 0u) return
        // The first token is the macro's own name.
        val body = cursor.tokens(unit).substringAfter(' ', missingDelimiterValue = "")
        if (body.isNotEmpty() && cursor.spelling !in macros) macros[cursor.spelling] = Macro(cursor.spelling, body, location, documentation(cursor))
    }

    private companion object {
        const val EXTERN_C = "extern \"C\""
        val CLASS_MEMBER_KINDS = setOf(
            CXCursor_CXXMethod,
            CXCursor_Constructor,
            CXCursor_Destructor,
            CXCursor_ConversionFunction,
            CXCursor_CXXBaseSpecifier,
            CXCursor_CXXAccessSpecifier,
            CXCursor_FunctionTemplate,
        )
        val UNSIGNED_KINDS = setOf(CXType_Char_U, CXType_UChar, CXType_UShort, CXType_UInt, CXType_ULong, CXType_ULongLong)
    }
}
