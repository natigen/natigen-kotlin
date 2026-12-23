package io.github.pyrlyn.natigen.e2e

import e2e.kit.KitDelegateProtocol
import e2e.kit.KitEngine
import e2e.kit.KitNextState
import e2e.kit.KitOptionsFast
import e2e.kit.KitOptionsQuiet
import e2e.kit.KitState
import e2e.kit.KitSum
import e2e.kit.kitReversed
import kotlinx.cinterop.autoreleasepool
import platform.Foundation.NSError
import platform.Foundation.NSString
import platform.darwin.NSObject
import kotlin.native.runtime.GC
import kotlin.native.runtime.NativeRuntimeApi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Calls Objective-C through the `.def` of the objc driver, one test per language feature. */
class ObjectiveCTest {
    @Test
    fun blocksAreKotlinFunctions() {
        assertEquals(42, KitEngine("a").apply({ it * 2 }, to = 21))
        assertEquals(6, KitSum(4) { it })
    }

    @Test
    fun kotlinImplementsAProtocolAndMayLeaveOutOptionalMethods() {
        val finished = mutableListOf<String>()
        val delegate = object : NSObject(), KitDelegateProtocol {
            override fun engine(engine: KitEngine, didFinish: String) {
                finished += didFinish
            }
        }
        val engine = KitEngine("motor")
        engine.delegate = delegate
        var result: String? = null
        engine.run { value, _ -> result = value }
        assertEquals("motor", result)
        assertEquals(listOf("motor"), finished)
    }

    @Test
    fun optionalMethodsAreFoundWhenImplemented() {
        val delegate = object : NSObject(), KitDelegateProtocol {
            override fun engine(engine: KitEngine, didFinish: String) = error("stopped engines do not finish")

            override fun engineShouldStop(engine: KitEngine): Boolean = true
        }
        val engine = KitEngine("motor")
        engine.delegate = delegate
        var error: NSError? = null
        engine.run { _, failure -> error = failure }
        assertEquals(7, error?.code)
    }

    @Test
    fun nullabilityFollowsTheHeader() {
        val engine = KitEngine("motor")
        val name: String = engine.name
        assertEquals("motor", name)
        assertNull(engine.find(null))
        assertEquals("motor", engine.find("motor"))
    }

    @OptIn(NativeRuntimeApi::class)
    @Test
    fun objectsAreReleased() {
        val before = KitEngine.liveCount
        autoreleasepool { createAndLabel() }
        // Releasing happens on a finalizer thread, so one collection may not be enough.
        repeat(100) {
            GC.collect()
            if (KitEngine.liveCount <= before) return
            platform.posix.usleep(10_000u)
        }
        assertTrue(KitEngine.liveCount <= before, "KitEngine leaked")
    }

    private fun createAndLabel() = repeat(10) { assertEquals("motor!", KitEngine("motor").newLabel()) }

    @Test
    fun enumsFollowTheirMacros() {
        assertEquals(KitState.KitStateBusy, KitNextState(KitState.KitStateIdle))
        assertEquals(3uL, KitOptionsFast or KitOptionsQuiet)
    }

    @Suppress("CAST_NEVER_SUCCEEDS")
    @Test
    fun categoriesAreExtensions() {
        assertEquals("tiK", ("Kit" as NSString).kitReversed())
    }
}
