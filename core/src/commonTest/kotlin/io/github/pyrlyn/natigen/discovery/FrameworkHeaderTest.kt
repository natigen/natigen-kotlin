package io.github.pyrlyn.natigen.discovery

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FrameworkHeaderTest {
    @Test
    fun namesHeadersOfShallowAndVersionedBundles() {
        assertEquals(FrameworkHeader("Kit/Kit.h", "Kit", "/work"), FrameworkHeader.parse("/work/Kit.framework/Headers/Kit.h"))
        assertEquals(FrameworkHeader("Kit/sub/A.h", "Kit", "/work"), FrameworkHeader.parse("/work/Kit.framework/Versions/A/Headers/sub/A.h"))
    }

    @Test
    fun nestedFrameworksAreIncludedByTheInnerNameAndLinkedByTheOuter() {
        val path = "/L/ApplicationServices.framework/Versions/A/Frameworks/HIServices.framework/Versions/A/Headers/AX.h"
        assertEquals(FrameworkHeader("HIServices/AX.h", "ApplicationServices", "/L"), FrameworkHeader.parse(path))
    }

    @Test
    fun otherPathsAreNotFrameworkHeaders() {
        assertNull(FrameworkHeader.parse("/work/include/Kit.h"))
        assertNull(FrameworkHeader.parse("/work/Kit.framework/Resources/Kit.h"))
    }
}
