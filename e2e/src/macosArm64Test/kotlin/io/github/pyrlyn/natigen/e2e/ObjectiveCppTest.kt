package io.github.pyrlyn.natigen.e2e

import cnames.structs.demo_Engine
import e2e.garage.Box
import e2e.garage.Garage
import e2e.garage.GarageCount
import e2e.garage.GarageDelegateProtocol
import e2e.garage.GarageDoor
import e2e.garage.GarageLightsBack
import e2e.garage.GarageOpenedNotification
import e2e.garage.cleanWithLights
import e2e.garage.cpp.demo_Engine_boost
import e2e.garage.cpp.demo_Engine_free
import e2e.garage.cpp.demo_Engine_name
import e2e.garage.cpp.demo_Engine_new
import e2e.garage.cpp.demo_Engine_power
import e2e.garage.cpp.demo_Mode
import e2e.garage.cpp.natigen_free
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.pointed
import kotlinx.cinterop.toKString
import kotlinx.cinterop.useContents
import kotlinx.cinterop.value
import platform.darwin.NSObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** Calls Objective-C++ through its two `.def` files, which share the handles of C++ classes. */
class ObjectiveCppTest {
    private fun garage(power: Int): Garage {
        val engine = demo_Engine_new(power)
        return Garage(engine).also { demo_Engine_free(engine) }
    }

    @Test
    fun cppObjectsPassThroughObjectiveC() {
        val engine: CPointer<demo_Engine> = assertNotNull(garage(5).engine())
        demo_Engine_boost(engine, 2)
        assertEquals(7, demo_Engine_power(engine))
        val name = demo_Engine_name(engine)
        assertEquals("engine", name?.toKString())
        natigen_free(name)
    }

    @Test
    fun kotlinImplementsAProtocolWithCppParameters() {
        val garage = garage(3)
        var power = 0
        val delegate = object : NSObject(), GarageDelegateProtocol {
            override fun garage(garage: Garage, didStart: CPointer<demo_Engine>?) {
                power = demo_Engine_power(didStart)
            }
        }
        garage.delegate = delegate
        var handled: Pair<String?, Long>? = null
        garage.title = "north"
        garage.handler = { title, count -> handled = title to count }
        garage.setMode(demo_Mode.demo_Mode_Fast.value, animated = true)
        assertEquals(3, power)
        assertEquals("north" to 1L, handled)
        assertEquals(demo_Mode.demo_Mode_Fast.value, garage.mode)
    }

    @Test
    fun theObjectiveCPartKeepsItsTypes() {
        val garage = garage(1)
        assertEquals(6.0, garage.size().useContents { width * height })
        assertEquals(GarageDoor.GarageDoorClosed, garage.door())
        val seen = mutableListOf<String?>()
        garage.enumerate { name, stop ->
            seen += name
            stop?.pointed?.value = seen.size == 2
        }
        assertEquals(listOf<String?>("a", "b"), seen)
        assertEquals(2L, garage.cleanWithLights(GarageLightsBack))
        assertEquals("first", Box().first())
        assertEquals(2L, GarageCount())
        assertEquals("GarageOpened", GarageOpenedNotification)
    }
}
