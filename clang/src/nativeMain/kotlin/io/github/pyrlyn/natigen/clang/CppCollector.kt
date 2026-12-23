package io.github.pyrlyn.natigen.clang

import io.github.pyrlyn.natigen.bridge.CppBridge
import io.github.pyrlyn.natigen.clang.native.CXAvailabilityKind
import io.github.pyrlyn.natigen.clang.native.CXCursor_AlignedAttr
import io.github.pyrlyn.natigen.clang.native.CXCursor_CXXBaseSpecifier
import io.github.pyrlyn.natigen.clang.native.CXCursor_CXXMethod
import io.github.pyrlyn.natigen.clang.native.CXCursor_ClassDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_ClassTemplate
import io.github.pyrlyn.natigen.clang.native.CXCursor_Constructor
import io.github.pyrlyn.natigen.clang.native.CXCursor_ConversionFunction
import io.github.pyrlyn.natigen.clang.native.CXCursor_Destructor
import io.github.pyrlyn.natigen.clang.native.CXCursor_EnumConstantDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_EnumDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_FieldDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_FunctionDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_FunctionTemplate
import io.github.pyrlyn.natigen.clang.native.CXCursor_LinkageSpec
import io.github.pyrlyn.natigen.clang.native.CXCursor_Namespace
import io.github.pyrlyn.natigen.clang.native.CXCursor_NonTypeTemplateParameter
import io.github.pyrlyn.natigen.clang.native.CXCursor_PackedAttr
import io.github.pyrlyn.natigen.clang.native.CXCursor_TemplateTemplateParameter
import io.github.pyrlyn.natigen.clang.native.CXCursor_TemplateTypeParameter
import io.github.pyrlyn.natigen.clang.native.CXCursor_StructDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_TranslationUnit
import io.github.pyrlyn.natigen.clang.native.CXCursor_TypeAliasDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_TypedefDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_UnionDecl
import io.github.pyrlyn.natigen.clang.native.CXCursor_VarDecl
import io.github.pyrlyn.natigen.clang.native.CXType_Attributed
import io.github.pyrlyn.natigen.clang.native.CXType_ConstantArray
import io.github.pyrlyn.natigen.clang.native.CXType_Elaborated
import io.github.pyrlyn.natigen.clang.native.CXType_Enum
import io.github.pyrlyn.natigen.clang.native.CXType_FunctionProto
import io.github.pyrlyn.natigen.clang.native.CXType_IncompleteArray
import io.github.pyrlyn.natigen.clang.native.CXType_LValueReference
import io.github.pyrlyn.natigen.clang.native.CXType_Pointer
import io.github.pyrlyn.natigen.clang.native.CXType_RValueReference
import io.github.pyrlyn.natigen.clang.native.CXType_Record
import io.github.pyrlyn.natigen.clang.native.CXType_Typedef
import io.github.pyrlyn.natigen.clang.native.CX_CXXAccessSpecifier
import io.github.pyrlyn.natigen.clang.native.ng_CXXMethod_isConst
import io.github.pyrlyn.natigen.clang.native.ng_CXXMethod_isStatic
import io.github.pyrlyn.natigen.clang.native.ng_CXXRecord_isAbstract
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getArgument
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_getNumArguments
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isAnonymous
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isBitField
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isInlineNamespace
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isNull
import io.github.pyrlyn.natigen.clang.native.ng_Cursor_isVariadic
import io.github.pyrlyn.natigen.clang.native.ng_EnumDecl_isScoped
import io.github.pyrlyn.natigen.clang.native.ng_Type_getModifiedType
import io.github.pyrlyn.natigen.clang.native.ng_Type_getNamedType
import io.github.pyrlyn.natigen.clang.native.ng_Type_getNumTemplateArguments
import io.github.pyrlyn.natigen.clang.native.ng_Type_getTemplateArgumentAsType
import io.github.pyrlyn.natigen.clang.native.ng_getArgType
import io.github.pyrlyn.natigen.clang.native.ng_getArrayElementType
import io.github.pyrlyn.natigen.clang.native.ng_getArraySize
import io.github.pyrlyn.natigen.clang.native.ng_getCXXAccessSpecifier
import io.github.pyrlyn.natigen.clang.native.ng_getCanonicalType
import io.github.pyrlyn.natigen.clang.native.ng_getCursorAvailability
import io.github.pyrlyn.natigen.clang.native.ng_getCursorDefinition
import io.github.pyrlyn.natigen.clang.native.ng_getCursorExceptionSpecificationType
import io.github.pyrlyn.natigen.clang.native.ng_getCursorResultType
import io.github.pyrlyn.natigen.clang.native.ng_getCursorSemanticParent
import io.github.pyrlyn.natigen.clang.native.ng_getCursorType
import io.github.pyrlyn.natigen.clang.native.ng_getCursorUSR
import io.github.pyrlyn.natigen.clang.native.ng_getEnumConstantDeclUnsignedValue
import io.github.pyrlyn.natigen.clang.native.ng_getEnumConstantDeclValue
import io.github.pyrlyn.natigen.clang.native.ng_getEnumDeclIntegerType
import io.github.pyrlyn.natigen.clang.native.ng_getNumArgTypes
import io.github.pyrlyn.natigen.clang.native.ng_getPointeeType
import io.github.pyrlyn.natigen.clang.native.ng_getResultType
import io.github.pyrlyn.natigen.clang.native.ng_getSpecializedCursorTemplate
import io.github.pyrlyn.natigen.clang.native.ng_getTypeDeclaration
import io.github.pyrlyn.natigen.clang.native.ng_getTypedefDeclUnderlyingType
import io.github.pyrlyn.natigen.clang.native.ng_isConstQualifiedType
import io.github.pyrlyn.natigen.clang.native.ng_isFunctionTypeVariadic
import io.github.pyrlyn.natigen.clang.native.ng_isPODType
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
import io.github.pyrlyn.natigen.model.EnumConstant
import io.github.pyrlyn.natigen.model.IntegerKind
import io.github.pyrlyn.natigen.model.NamedKind
import io.github.pyrlyn.natigen.model.SourceLocation
import io.github.pyrlyn.natigen.model.TypeRef

/**
 * Describes the C++ API of the project headers. Runs apart from [DeclarationCollector], which keeps
 * only what C can express: here a declaration has a scope, members and access.
 *
 * A class template has no members of its own to call, so it is bound where the headers name an
 * instantiation (`using IntBox = Box<int>;`): the members come from the template and
 * [Substitution] puts the arguments in place of its parameters.
 */
internal class CppCollector(
    private val types: TypeMapper,
    private val locate: (Cursor) -> SourceLocation?,
) {
    private val records = linkedMapOf<String, CppRecord>()
    private val enums = mutableListOf<CppEnum>()
    private val functions = mutableListOf<CppFunction>()
    private val variables = mutableListOf<CppVariable>()
    private val skipped = mutableListOf<Diagnostic>()

    /** C++ names of classes by canonical type, so that every spelling of a type finds its class. */
    private val names = mutableMapOf<String, CppName>()
    private val seen = mutableSetOf<String>()

    /** Work on members, which waits until every class and alias of the headers has its name. */
    private val members = mutableListOf<() -> Unit>()

    /** Settles which classes C can lay out itself, before any member asks. In source order, because a struct holds only complete ones. */
    private val layouts = mutableListOf<() -> Unit>()

    /** Template arguments by position, with the names of their parameters; empty outside a template. */
    private class Substitution(private val arguments: List<ClangType> = emptyList(), private val parameters: List<String> = emptyList()) {
        private fun argument(index: Int): String? = arguments.getOrNull(index)?.let { ng_getCanonicalType(it).spelling }

        /**
         * `Box<type-parameter-0-0>` as `Box<int>`, the way clang spells the canonical instantiation.
         * Inside its own template a class is spelled with the parameter's name: `Box<T>`.
         */
        fun apply(canonical: String): String {
            if (arguments.isEmpty() || '<' !in canonical) return canonical
            val list = canonical.substringAfter('<')
            return canonical.substringBefore('<') + "<" + WORD.replace(list) { word ->
                (PARAMETER.matchEntire(word.value)?.groupValues?.get(1)?.toInt() ?: parameters.indexOf(word.value)).let(::argument) ?: word.value
            }
        }

        fun parameter(canonical: String): ClangType? =
            PARAMETER.matchEntire(canonical.removePrefix("const "))?.let { arguments.getOrNull(it.groupValues[1].toInt()) }
    }

    fun collect(root: Cursor): CppApi {
        visit(root.children())
        layouts.forEach { it() }
        members.forEach { it() }
        return CppApi(records.values.toList(), enums, functions, variables, skipped)
    }

    private fun visit(cursors: List<Cursor>) {
        for (cursor in cursors) {
            when (cursor.kind) {
                CXCursor_LinkageSpec -> visit(cursor.children())
                CXCursor_Namespace -> if (ng_Cursor_isAnonymous(cursor) == 0u) visit(cursor.children())
                else -> locate(cursor)?.let { declaration(cursor, it) }
            }
        }
    }

    private fun declaration(cursor: Cursor, location: SourceLocation) {
        when (cursor.kind) {
            CXCursor_ClassDecl, CXCursor_StructDecl, CXCursor_UnionDecl -> addRecord(cursor)
            CXCursor_EnumDecl -> addEnum(cursor, location)
            CXCursor_TypedefDecl, CXCursor_TypeAliasDecl -> addInstantiation(cursor, location)
            CXCursor_FunctionDecl -> if (seen.add(ng_getCursorUSR(cursor).consume())) {
                members += { addFunction(cursor, location, if (cursor.hasCLinkage) CppFunctionKind.EXTERN_C else CppFunctionKind.FUNCTION, null, Substitution()) }
            }
            CXCursor_VarDecl -> if (seen.add(ng_getCursorUSR(cursor).consume())) members += { addVariable(cursor, location, null, static = true, Substitution()) }
            CXCursor_ClassTemplate -> skip("C++ class template '${name(cursor).qualified}'", "name the instantiations you need in a header, e.g. 'using Name = ${cursor.spelling}<int>;'", location)
            CXCursor_FunctionTemplate -> skip("C++ function template '${name(cursor).qualified}'", "C has no templates; add a function that calls it", location)
        }
    }

    private fun skip(subject: String, reason: String, location: SourceLocation) {
        skipped += CppBridge.notBridged(subject, reason, location)
    }

    // Names

    /** The namespaces and classes around [cursor], outermost first. */
    private fun scopes(cursor: Cursor): List<Cursor> = generateSequence(ng_getCursorSemanticParent(cursor)) { ng_getCursorSemanticParent(it) }
        .takeWhile { ng_Cursor_isNull(it) == 0u && it.kind != CXCursor_TranslationUnit }
        .filter { it.kind != CXCursor_LinkageSpec }
        .toList().reversed()

    private fun name(cursor: Cursor): CppName {
        val scopes = scopes(cursor)
        return CppName(
            qualified = (scopes.map { it.spelling } + cursor.spelling).joinToString("::"),
            path = scopes.filter { it.kind != CXCursor_Namespace || ng_Cursor_isInlineNamespace(it) == 0u }.map { it.spelling } + cursor.spelling,
        )
    }

    private fun isPublic(cursor: Cursor) = when (ng_getCXXAccessSpecifier(cursor)) {
        CX_CXXAccessSpecifier.CX_CXXPrivate, CX_CXXAccessSpecifier.CX_CXXProtected -> false
        else -> true
    }

    // Classes

    private fun addRecord(cursor: Cursor) {
        // The spelling of a struct without a name is a description of where it is.
        if (cursor.spelling.isEmpty() || '(' in cursor.spelling) return
        val type = ng_getCursorType(cursor)
        val key = ng_getCanonicalType(type).spelling
        if (key in names) return
        val name = name(cursor)
        names[key] = name
        val definition = ng_getCursorDefinition(cursor)
        if (ng_Cursor_isNull(definition) != 0u) {
            records[name.qualified] = opaque(cursor, name)
            return
        }
        // Reserves the place in source order; a struct may point to itself while it is being built.
        records[name.qualified] = opaque(cursor, name)
        for (child in definition.children().filter(::isPublic)) {
            when (child.kind) {
                CXCursor_ClassDecl, CXCursor_StructDecl, CXCursor_UnionDecl, CXCursor_EnumDecl, CXCursor_TypedefDecl, CXCursor_TypeAliasDecl ->
                    locate(child)?.let { declaration(child, it) }
            }
        }
        layouts += { decideLayout(definition, type, name) }
        members += { addMembers(definition, name, Substitution()) }
    }

    private fun opaque(cursor: Cursor, name: CppName) = CppRecord(
        name = name,
        keyword = if (cursor.kind == CXCursor_UnionDecl) "union" else "struct",
        isValue = false,
        complete = false,
        fields = emptyList(),
        bases = emptyList(),
        destructible = false,
        location = locate(cursor) ?: SourceLocation("", 0, 0),
    )

    /** Settles [CppRecord.isValue] of every class before any member asks for it. */
    private fun decideLayout(definition: Cursor, type: ClangType, name: CppName) {
        val record = checkNotNull(records[name.qualified])
        val value = ng_isPODType(type) != 0u && (name.isGlobal || isMirrorable(definition))
        records[name.qualified] = record.copy(isValue = value, complete = true)
    }

    /** Whether a C struct with the same fields has the same layout. */
    private fun isMirrorable(definition: Cursor): Boolean {
        val children = definition.children()
        val fields = children.filter { it.kind == CXCursor_FieldDecl }
        return fields.isNotEmpty() && children.none { it.kind in LAYOUT_CHANGES || (it.kind in RECORD_KINDS && ng_Cursor_isAnonymous(it) != 0u) } && fields.all { field ->
            isPublic(field) && ng_Cursor_isBitField(field) == 0u && isMirrorable(type(ng_getCursorType(field), Substitution()))
        }
    }

    private fun isMirrorable(type: CppType): Boolean = when (val base = type.base) {
        is CppBase.Plain, is CppBase.Enum -> type.passing != CppPassing.REFERENCE
        is CppBase.Record -> type.passing == CppPassing.POINTER || (type.passing == CppPassing.VALUE && records[base.name.qualified]?.let { it.isValue || it.name.isGlobal } == true)
        else -> false
    }

    /** `using IntBox = Box<int>;` binds the instantiation under the alias's name. */
    private fun addInstantiation(cursor: Cursor, location: SourceLocation) {
        val type = ng_getCanonicalType(ng_getTypedefDeclUnderlyingType(cursor))
        val count = ng_Type_getNumTemplateArguments(type)
        val key = type.spelling
        if (type.kind != CXType_Record || count <= 0 || key in names || TEXT.matches(key) || UNIQUE_POINTER.matches(key)) return
        val declaration = ng_getTypeDeclaration(type)
        val template = ng_getSpecializedCursorTemplate(declaration).takeIf { ng_Cursor_isNull(it) == 0u } ?: return
        // An explicit specialization has members of its own; an instantiation shows none.
        val source = declaration.takeIf { it.children().any { child -> child.kind in MEMBER_KINDS } } ?: template
        val name = name(cursor)
        names[key] = name
        records[name.qualified] = opaque(cursor, name).copy(complete = true, location = location)
        val substitution = Substitution(
            arguments = List(count) { ng_Type_getTemplateArgumentAsType(type, it.toUInt()) },
            parameters = template.children().filter { it.kind in PARAMETER_KINDS }.map { it.spelling },
        )
        members += { addMembers(source, name, substitution, location) }
    }

    /** [fallback] is the place of the alias for members of a template that lives in a system header. */
    private fun addMembers(definition: Cursor, name: CppName, substitution: Substitution, fallback: SourceLocation? = null) {
        val children = definition.children()
        val constructors = children.filter { it.kind == CXCursor_Constructor }
        val abstract = ng_CXXRecord_isAbstract(definition) != 0u
        val destructor = children.firstOrNull { it.kind == CXCursor_Destructor }
        val fields = mutableListOf<CppVariable>()
        val record = checkNotNull(records[name.qualified])
        if (!record.isValue && !abstract && constructors.isEmpty()) {
            functions += CppFunction(
                scope = name.path, name = "", qualified = "${name.qualified}::${name.path.last()}", kind = CppFunctionKind.CONSTRUCTOR, owner = name,
                result = VOID, parameters = emptyList(), implicit = true, location = record.location,
            )
        }
        for (child in children) {
            // Names that start with an underscore are the standard library's own.
            if (!isPublic(child) || isDeleted(child) || (fallback != null && locate(child) == null && child.spelling.startsWith("_"))) continue
            val location = locate(child) ?: fallback ?: continue
            when (child.kind) {
                CXCursor_CXXMethod -> addFunction(child, location, if (ng_CXXMethod_isStatic(child) != 0u) CppFunctionKind.STATIC_METHOD else CppFunctionKind.METHOD, name, substitution)
                CXCursor_Constructor -> if (!abstract) addFunction(child, location, CppFunctionKind.CONSTRUCTOR, name, substitution)
                CXCursor_ConversionFunction -> addFunction(child, location, CppFunctionKind.METHOD, name, substitution)
                CXCursor_FunctionTemplate -> if (locate(child) != null) skip("C++ method template '${name.qualified}::${child.spelling}'", "C has no templates; add a method that calls it", location)
                CXCursor_FieldDecl -> if (child.spelling.isNotEmpty()) fields += variable(child, location, name, static = false, substitution)
                CXCursor_VarDecl -> addVariable(child, location, name, static = true, substitution)
            }
        }
        records[name.qualified] = record.copy(
            fields = fields,
            bases = children.filter { it.kind == CXCursor_CXXBaseSpecifier && isPublic(it) }.mapNotNull { base ->
                (type(ng_getCursorType(base), substitution).base as? CppBase.Record)?.name
            },
            destructible = destructor == null || (isPublic(destructor) && !isDeleted(destructor)),
        )
    }

    private fun isDeleted(cursor: Cursor) = ng_getCursorAvailability(cursor) == CXAvailabilityKind.CXAvailability_NotAvailable

    // Functions, variables and enums

    private fun addFunction(cursor: Cursor, location: SourceLocation, kind: CppFunctionKind, owner: CppName?, substitution: Substitution) {
        val own = name(cursor)
        val qualified = if (owner == null) own.qualified else "${owner.qualified}::${cursor.spelling}"
        val inSystemTemplate = locate(cursor) == null
        if (OPERATOR.containsMatchIn(cursor.spelling)) {
            if (!inSystemTemplate) skip("C++ operator '$qualified'", "it has no C name; add a named function that calls it", location)
            return
        }
        val function = CppFunction(
            scope = owner?.path ?: own.path.dropLast(1),
            name = cursor.spelling,
            qualified = qualified,
            kind = kind,
            owner = owner,
            result = if (kind == CppFunctionKind.CONSTRUCTOR) VOID else type(ng_getCursorResultType(cursor), substitution),
            parameters = parameters(cursor).map { CppParameter(it.spelling, type(ng_getCursorType(it), substitution)) },
            constant = ng_CXXMethod_isConst(cursor) != 0u,
            variadic = ng_Cursor_isVariadic(cursor) != 0u,
            noexcept = ng_getCursorExceptionSpecificationType(cursor) == BASIC_NOEXCEPT,
            implicit = inSystemTemplate,
            location = location,
        )
        // Nobody asked for the parts of a system template that C cannot call.
        if (inSystemTemplate && (function.parameters.map { it.type } + function.result).any { it.base is CppBase.Unsupported }) return
        functions += function
    }

    private fun parameters(cursor: Cursor) = List(ng_Cursor_getNumArguments(cursor).coerceAtLeast(0)) { ng_Cursor_getArgument(cursor, it.toUInt()) }

    private fun addVariable(cursor: Cursor, location: SourceLocation, owner: CppName?, static: Boolean, substitution: Substitution) {
        if (locate(cursor) != null) variables += variable(cursor, location, owner, static, substitution)
    }

    private fun variable(cursor: Cursor, location: SourceLocation, owner: CppName?, static: Boolean, substitution: Substitution): CppVariable {
        val own = name(cursor)
        val type = type(ng_getCursorType(cursor), substitution)
        val qualified = if (owner == null) own.qualified else "${owner.qualified}::${cursor.spelling}"
        return CppVariable(owner?.path ?: own.path.dropLast(1), cursor.spelling, qualified, owner, static, type, location)
    }

    private fun addEnum(cursor: Cursor, location: SourceLocation) {
        if (!seen.add(ng_getCursorUSR(cursor).consume())) return
        val definition = ng_getCursorDefinition(cursor).takeIf { ng_Cursor_isNull(it) == 0u } ?: cursor
        val integerType = ng_getEnumDeclIntegerType(definition)
        val unsigned = ng_getCanonicalType(integerType).kind in DeclarationCollector.UNSIGNED_KINDS
        // The spelling of an enum without a name is a description of where it is.
        val name = name(cursor).takeUnless { cursor.spelling.isEmpty() || '(' in cursor.spelling }
        enums += CppEnum(
            name = name,
            scope = name?.path?.dropLast(1) ?: name(cursor).path.dropLast(1),
            scoped = ng_EnumDecl_isScoped(cursor) != 0u,
            integerType = plain(integerType, Substitution()) ?: TypeRef.Integer(IntegerKind.INT),
            constants = definition.children().filter { it.kind == CXCursor_EnumConstantDecl }.map {
                EnumConstant(it.spelling, if (unsigned) ng_getEnumConstantDeclUnsignedValue(it).toLong() else ng_getEnumConstantDeclValue(it), null)
            },
            location = location,
        )
    }

    // Types

    fun type(type: ClangType): CppType = type(type, Substitution())

    /** The class behind a [CppBase.Record], also one that turned up after [collect]. */
    fun record(name: CppName): CppRecord = checkNotNull(records[name.qualified])

    private fun type(type: ClangType, substitution: Substitution): CppType {
        val resolved = resolve(type, substitution)
        return when (resolved.kind) {
            CXType_LValueReference -> pointee(resolved, CppPassing.REFERENCE, substitution)
            // Only a value made for the call can be moved from; C has no such thing for its own objects.
            CXType_RValueReference -> pointee(resolved, CppPassing.VALUE, substitution).takeIf { it.base is CppBase.Text || it.base is CppBase.UniquePointer } ?: unsupported(type)
            CXType_Pointer -> {
                val target = pointee(resolved, CppPassing.POINTER, substitution)
                if (target.base is CppBase.Record || target.base is CppBase.Enum) target
                else plain(type, substitution)?.let { CppType(CppBase.Plain(it)) } ?: unsupported(type)
            }
            else -> CppType(base(type, substitution), constant = isConst(type) || isConst(resolved))
        }
    }

    private fun unsupported(type: ClangType) = CppType(CppBase.Unsupported(type.spelling))

    private fun pointee(type: ClangType, passing: CppPassing, substitution: Substitution): CppType {
        val pointee = ng_getPointeeType(type)
        val constant = isConst(pointee) || isConst(resolve(pointee, substitution))
        return CppType(base(pointee, substitution), passing, constant)
    }

    private fun isConst(type: ClangType) = ng_isConstQualifiedType(type) != 0u || ng_isConstQualifiedType(ng_getCanonicalType(type)) != 0u

    /** [type] without the sugar C cannot see: attributes, C++ aliases and template parameters. */
    private fun resolve(type: ClangType, substitution: Substitution): ClangType {
        substitution.parameter(ng_getCanonicalType(type).spelling)?.let { return resolve(it, Substitution()) }
        return when (type.kind) {
            CXType_Elaborated -> resolve(ng_Type_getNamedType(type), substitution)
            CXType_Attributed -> resolve(ng_Type_getModifiedType(type), substitution)
            CXType_Typedef -> resolve(ng_getTypedefDeclUnderlyingType(ng_getTypeDeclaration(type)), substitution)
            else -> type
        }
    }

    private fun base(type: ClangType, substitution: Substitution): CppBase {
        val resolved = resolve(type, substitution)
        val canonical = substitution.apply(ng_getCanonicalType(resolved).spelling).removePrefix("const ")
        TEXT.matchEntire(canonical)?.let { return CppBase.Text(view = it.groupValues.drop(1).any(String::isNotEmpty)) }
        if (UNIQUE_POINTER.matches(canonical) && DEFAULT_DELETE.containsMatchIn(canonical)) {
            val target = base(ng_Type_getTemplateArgumentAsType(ng_getCanonicalType(resolved), 0u), substitution)
            return (target as? CppBase.Record)?.let { CppBase.UniquePointer(it.name) } ?: CppBase.Unsupported(type.spelling)
        }
        val declaration = ng_getTypeDeclaration(resolved)
        // Inside a class template, libclang 18 spells the class itself without its namespaces.
        val inside = if ('<' in canonical) name(declaration).qualified.substringBeforeLast("::", "") + "::" + canonical else canonical
        (names[canonical] ?: names[inside])?.let { return CppBase.Record(it) }
        return when (resolved.kind) {
            CXType_Record -> foreignRecord(declaration, canonical)?.let { CppBase.Record(it) }
            CXType_Enum -> if (locate(declaration) != null && '(' !in declaration.spelling) CppBase.Enum(name(declaration)) else null
            else -> plain(type, substitution)?.let { CppBase.Plain(it) }
        } ?: CppBase.Unsupported(type.spelling)
    }

    /** A class from outside the project: an opaque handle, unless C can use it as it is. */
    private fun foreignRecord(declaration: Cursor, key: String): CppName? {
        if ('<' in key || '(' in key) return null
        val name = name(declaration)
        names[key] = name
        records[name.qualified] = opaque(declaration, name).copy(isValue = name.isGlobal && ng_isPODType(ng_getCursorType(declaration)) != 0u)
        return name
    }

    /** The C spelling of a type that means the same in C, or null. */
    private fun plain(type: ClangType, substitution: Substitution): TypeRef? {
        substitution.parameter(ng_getCanonicalType(type).spelling)?.let { return plain(it, Substitution()) }
        return when (type.kind) {
            CXType_Elaborated -> plain(ng_Type_getNamedType(type), substitution)
            CXType_Attributed -> plain(ng_Type_getModifiedType(type), substitution)
            CXType_Typedef -> {
                val declaration = ng_getTypeDeclaration(type)
                val underlying = plain(ng_getTypedefDeclUnderlyingType(declaration), substitution)
                when {
                    // In a standard container these depend on the allocator; the shim is compiled, so a wrong guess is caught.
                    underlying == null -> DEPENDENT_SIZES[declaration.spelling]?.let { TypeRef.Named(it, NamedKind.TYPEDEF) }
                    scopes(declaration).isEmpty() -> TypeRef.Named(declaration.spelling, NamedKind.TYPEDEF)
                    else -> underlying
                }
            }
            CXType_Pointer -> ng_getPointeeType(type).let { pointee -> plain(pointee, substitution)?.let { TypeRef.Pointer(it, isConst(pointee)) } }
            CXType_ConstantArray -> plain(ng_getArrayElementType(type), substitution)?.let { TypeRef.Array(it, ng_getArraySize(type)) }
            CXType_IncompleteArray -> plain(ng_getArrayElementType(type), substitution)?.let { TypeRef.Array(it, null) }
            CXType_FunctionProto -> {
                val result = plain(ng_getResultType(type), substitution) ?: return null
                val parameters = List(ng_getNumArgTypes(type)) { plain(ng_getArgType(type, it.toUInt()), substitution) ?: return null }
                TypeRef.Function(result, parameters, ng_isFunctionTypeVariadic(type) != 0u)
            }
            CXType_Record -> {
                val name = (base(type, substitution) as? CppBase.Record)?.name ?: return null
                TypeRef.Named(name.qualified, NamedKind.STRUCT).takeIf { name.isGlobal && records[name.qualified]?.isValue == true }
            }
            CXType_Enum -> ng_getTypeDeclaration(type).let { declaration ->
                TypeRef.Named(declaration.spelling, NamedKind.ENUM).takeIf { scopes(declaration).isEmpty() && ng_EnumDecl_isScoped(declaration) == 0u && '(' !in declaration.spelling }
            }
            else -> types.map(type).takeUnless { it is TypeRef.Unsupported }
        }
    }

    private companion object {
        val VOID = CppType(CppBase.Plain(TypeRef.Void))
        val PARAMETER = Regex("""type-parameter-0-(\d+)""")
        val WORD = Regex("""[\w-]+""")
        val PARAMETER_KINDS = setOf(CXCursor_TemplateTypeParameter, CXCursor_NonTypeTemplateParameter, CXCursor_TemplateTemplateParameter)
        val DEPENDENT_SIZES = mapOf("size_type" to "size_t", "difference_type" to "ptrdiff_t")

        /** Standard libraries put their names in an inline namespace: `std::__1::`, `std::__cxx11::`. */
        const val STD = """std::(?:__\w+::)?"""
        val TEXT = Regex("""${STD}(?:string|(string_view)|basic_string(_view)?<char(?:, ${STD}char_traits<char>\s*(?:, ${STD}allocator<char>\s*)?)?>)""")
        val UNIQUE_POINTER = Regex("""${STD}unique_ptr<.*>""")
        val DEFAULT_DELETE = Regex("""^[^,]*>$|, ${STD}default_delete<""")
        val OPERATOR = Regex("""^operator\W""")

        /** `CXCursor_ExceptionSpecificationKind_BasicNoexcept` */
        const val BASIC_NOEXCEPT = 4
        val RECORD_KINDS = setOf(CXCursor_ClassDecl, CXCursor_StructDecl, CXCursor_UnionDecl)
        val LAYOUT_CHANGES = setOf(CXCursor_PackedAttr, CXCursor_AlignedAttr, CXCursor_CXXBaseSpecifier)
        val MEMBER_KINDS = setOf(CXCursor_CXXMethod, CXCursor_Constructor, CXCursor_FieldDecl)
    }
}
