package io.github.pyrlyn.natigen.bridge

import io.github.pyrlyn.natigen.model.ApiModel
import io.github.pyrlyn.natigen.model.CppApi
import io.github.pyrlyn.natigen.model.CppBase
import io.github.pyrlyn.natigen.model.CppDeclaration
import io.github.pyrlyn.natigen.model.CppFunction
import io.github.pyrlyn.natigen.model.CppFunctionKind
import io.github.pyrlyn.natigen.model.CppKind
import io.github.pyrlyn.natigen.model.CppName
import io.github.pyrlyn.natigen.model.CppParameter
import io.github.pyrlyn.natigen.model.CppPassing
import io.github.pyrlyn.natigen.model.CppRecord
import io.github.pyrlyn.natigen.model.CppType
import io.github.pyrlyn.natigen.model.IntegerKind
import io.github.pyrlyn.natigen.model.Language
import io.github.pyrlyn.natigen.model.SourceLocation
import io.github.pyrlyn.natigen.model.TypeRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class BridgeTest {
    private val here = SourceLocation("/lib/a.hpp", 1, 1)
    private val int = TypeRef.Integer(IntegerKind.INT)
    private val widget = CppName("ui::Widget", listOf("ui", "Widget"))

    private fun model(vararg functions: CppFunction) = ApiModel(
        target = "arm64-apple-macosx",
        language = Language.CPP,
        headers = emptyList(),
        compilerOptions = emptyList(),
        functions = emptyList(),
        records = emptyList(),
        enums = emptyList(),
        typedefs = emptyList(),
        macros = emptyList(),
        cppDeclarations = listOf(CppDeclaration("ui::Widget", CppKind.CLASS, here)),
        cppApi = CppApi(
            records = listOf(CppRecord(widget, "class", isValue = false, complete = true, fields = emptyList(), bases = emptyList(), destructible = true, location = here)),
            enums = emptyList(),
            functions = functions.toList(),
            variables = emptyList(),
            skipped = emptyList(),
        ),
    )

    private fun function(name: String, result: CppType, vararg parameters: CppType, scope: List<String> = listOf("ui")) = CppFunction(
        scope = scope,
        name = name,
        qualified = (scope + name).joinToString("::"),
        kind = CppFunctionKind.FUNCTION,
        owner = null,
        result = result,
        parameters = parameters.mapIndexed { index, type -> CppParameter("p$index", type) },
        location = here,
    )

    private fun pointer(pointee: TypeRef, constant: Boolean = false) = TypeRef.Pointer(pointee, constant)

    private fun plain(type: TypeRef) = CppType(CppBase.Plain(type))

    @Test
    fun declaratorsFollowC() {
        val callback = pointer(TypeRef.Function(int, listOf(int, pointer(TypeRef.Void)), variadic = false))
        assertEquals("int (*f)(int, void *)", CDeclarator.declare(callback, "f"))
        assertEquals("int *a[4]", CDeclarator.declare(TypeRef.Array(pointer(int), 4), "a"))
        assertEquals("int (*a)[4]", CDeclarator.declare(pointer(TypeRef.Array(int, 4)), "a"))
        assertEquals("const int *p", CDeclarator.declare(pointer(int, constant = true), "p"))
        assertEquals("int *const *p", CDeclarator.declare(pointer(pointer(int), constant = true), "p"))
        assertNull(CDeclarator.declare(TypeRef.Unsupported("std::ostream"), "x"))
    }

    @Test
    fun onlyOverloadsAreNamedAfterTheirTypes() {
        val body = CppBridge.of(model(function("once", plain(int)), function("twice", plain(int), plain(int)), function("twice", plain(int))))!!.render()
        assertTrue("static int ui_once(void)" in body, body)
        assertTrue("static int ui_twice_int(int p0)" in body, body)
    }

    @Test
    fun classesAreHandlesAndObjectsReturnedByValueAreNew() {
        val body = CppBridge.of(model(function("make", CppType(CppBase.Record(widget)), CppType(CppBase.Record(widget), CppPassing.REFERENCE, constant = true))))!!.render()
        assertTrue("static ui_Widget *ui_make(const ui_Widget *p0)" in body && "new ui::Widget(::ui::make(" in body, body)
        assertTrue("static void ui_Widget_free(ui_Widget *self)" in body, body)
    }

    @Test
    fun whatHasNoCFormIsNamedInADiagnostic() {
        val bridge = CppBridge.of(model(function("print", plain(TypeRef.Void), CppType(CppBase.Unsupported("std::ostream"), CppPassing.REFERENCE))))!!
        assertFalse("ui_print" in bridge.render())
        assertTrue("'ui::print' is not bridged: type 'std::ostream'" in bridge.diagnostics.single().message, bridge.diagnostics.toString())
    }

    @Test
    fun aBlockGoesWithItsFirstLine() {
        val open = BridgeItem("@interface A", "class 'A'", here, block = "A", opensBlock = true)
        val member = BridgeItem("- (B)b;", "member 'b'", here, block = "A")
        val end = BridgeItem("@end", null, here, block = "A")
        val other = BridgeItem("int c(void);", "function 'c'", here)
        val bridge = Bridge(emptyList(), listOf(open, member, end, other), emptyList(), emptyList(), emptyList())
        val withoutMember = bridge.without(mapOf(member to "unknown type"))
        assertEquals("@interface A\n@end\nint c(void);\n", withoutMember.render())
        assertTrue("'b' is not bridged: unknown type" in withoutMember.diagnostics.single().message)
        val withoutClass = bridge.without(mapOf(open to "unknown superclass", member to "unknown type"))
        assertEquals("int c(void);\n", withoutClass.render())
        assertEquals(1, withoutClass.diagnostics.size)
    }
}
