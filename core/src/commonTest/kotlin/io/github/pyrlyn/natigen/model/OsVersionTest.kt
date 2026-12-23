package io.github.pyrlyn.natigen.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OsVersionTest {
    @Test
    fun readsTheDeploymentTargetFromATriple() {
        assertEquals(OsVersion(12), OsVersion.ofTarget("arm64-apple-macosx12.0.0"))
        assertEquals(OsVersion(15, 4), OsVersion.ofTarget("arm64-apple-ios15.4-simulator"))
        assertNull(OsVersion.ofTarget("x86_64-unknown-linux-gnu"))
        assertNull(OsVersion.ofTarget("arm64-apple-macos"))
    }

    @Test
    fun comparesNumerically() {
        assertTrue(OsVersion(10, 9) < OsVersion(10, 15))
        assertTrue(OsVersion(10, 15) < OsVersion(11))
    }
}
