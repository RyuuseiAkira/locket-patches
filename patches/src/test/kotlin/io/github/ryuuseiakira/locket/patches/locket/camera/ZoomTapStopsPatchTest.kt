// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/ZoomTapStopsPatchTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Unit tests for ZoomTapStopsPatch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ZoomTapStopsPatchTest {
    @Test
    fun `patch metadata, defaults, options, and dependencies are configured properly`() {
        assertEquals("Extended zoom tap stops", zoomTapStopsPatch.name)
        assertTrue(zoomTapStopsPatch.default)
        assertEquals("com.locket.Locket", zoomTapStopsPatch.compatibility?.single()?.packageName)
        assertTrue(spoofSignaturePatch in zoomTapStopsPatch.dependencies)
        assertTrue(locketSettingsMenuPatch in zoomTapStopsPatch.dependencies)
        assertEquals(3, zoomTapStopsPatch.options["maxZoomStop"]?.default)
    }
}
