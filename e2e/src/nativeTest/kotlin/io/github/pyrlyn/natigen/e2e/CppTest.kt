package io.github.pyrlyn.natigen.e2e

import cnames.structs.shapes_Shape
import e2e.shapes.*
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ByteVar
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pointed
import kotlinx.cinterop.ptr
import kotlinx.cinterop.toKString
import kotlinx.cinterop.value
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Calls C++ through the `.def` of the c driver, one test per language feature. */
class CppTest {
    /** A returned string is the caller's copy. */
    private fun CPointer<ByteVar>?.take(): String? = this?.toKString().also { natigen_free(this) }

    @Test
    fun classesAreCreatedCalledAndFreed() {
        val square = assertNotNull(shapes_Square_new_double(3.0))
        assertEquals(9.0, shapes_Square_area(square))
        shapes_Square_rename(square, "tile")
        assertEquals("tile", shapes_Square_name(square).take())
        shapes_Square_moveName(square, "moved")
        assertEquals("moved", shapes_Square_label(square).take())
        shapes_Square_set_title(square, "title")
        assertEquals("title", shapes_Square_get_title(square).take())
        assertEquals(shapes_Square_Kind.shapes_Square_Kind_Raised, shapes_Square_kind(square))
        shapes_Square_free(square)
    }

    @Test
    fun virtualCallsReachTheDerivedClass() {
        val square = shapes_Square_new_double(2.0)
        val shape: CPointer<shapes_Shape>? = shapes_Square_as_shapes_Shape(square)
        assertEquals(4.0, shapes_Shape_area(shape))
        assertEquals("square", shapes_Shape_name(shape).take())
        shapes_Shape_free(shape)
    }

    @Test
    fun exceptionsBecomeAnErrorThatIsReadOnce() {
        assertNull(shapes_Square_new_double(-1.0))
        assertEquals("negative side", natigen_last_error()?.toKString())
        assertNull(natigen_last_error())
        shapes_fail("boom")
        assertEquals("boom", natigen_last_error()?.toKString())
        shapes_fail("lost")
        assertEquals(4, shapes_scale_int(2))
        assertNull(natigen_last_error(), "a successful call clears the error")
    }

    @Test
    fun overloadsHaveNamesOfTheirOwn() {
        assertEquals(6, shapes_scale_int(3))
        assertEquals(15, shapes_scale_double(1.5))
        assertEquals(12, shapes_scale_int_int(3, 4))
        assertEquals(7, cpp_version())
    }

    @Test
    fun referencesPointAtTheMember() {
        val square = shapes_Square_new_double(3.0)
        assertNotNull(shapes_Square_side(square)).pointed.value = 5.0
        assertEquals(5.0, shapes_Square_side_const(square))
        shapes_Square_Corner_set_index(shapes_Square_get_corner(square), 4)
        assertEquals(4, shapes_Square_Corner_get_index(shapes_Square_get_corner(square)))
        shapes_Square_free(square)
    }

    @Test
    fun plainStructsAreKotlinStructs() = memScoped {
        val point = alloc<shapes_Point>().apply { x = 1.0; y = 2.0; mode = shapes_Mode.shapes_Mode_Slow }
        val moved = alloc<shapes_Point>()
        shapes_translate(point.ptr, 2.0, 2.0, moved.ptr)
        assertEquals(5.0, shapes_Point_length(moved.ptr))
        assertEquals(shapes_Mode.shapes_Mode_Slow, moved.mode)
        val plain = alloc<Plain>()
        cpp_shapes_plain_make(3, plain.ptr)
        assertEquals(3, shapes_plain(plain.ptr))
        assertEquals(1.5, plain.b)
    }

    @Test
    fun templatesAreBoundWhereAHeaderNamesThem() {
        val box = shapes_boxed(21)
        val twice = shapes_IntBox_twice(box)
        assertEquals(42, shapes_IntBox_get(twice))
        shapes_IntBox_free(twice)
        shapes_IntBox_free(box)
        val numbers = shapes_IntVector_new()
        shapes_IntVector_push_back(numbers, 2)
        shapes_IntVector_push_back(numbers, 3)
        assertEquals(2uL, shapes_IntVector_size(numbers))
        assertEquals(5, shapes_total(numbers))
        shapes_IntVector_free(numbers)
    }

    @Test
    fun uniquePointersMoveOwnership() {
        val shape = shapes_make(3.0)
        assertEquals(9.0, shapes_Shape_area(shape))
        assertEquals(9.0, shapes_consume(shape))
        val square = shapes_Square_new_double(2.0)
        val grown = shapes_grow(square)
        assertEquals(16.0, shapes_Square_area(grown))
        assertEquals(4.0, shapes_Square_area(square))
        shapes_Square_free(grown)
        shapes_Square_free(square)
    }

    @Test
    fun enumsVariablesAndMacros() {
        assertEquals(shapes_Mode.shapes_Mode_Slow, shapes_flip(shapes_Mode.shapes_Mode_Fast))
        assertEquals(11, shapes_Locked_value(shapes_Locked_instance()))
        shapes_set_counter(8)
        assertEquals(8, shapes_get_counter())
        assertTrue(SHAPES_LIMIT == 12 && SHAPES_NAME == "shapes" && SHAPES_B == 4)
    }
}
