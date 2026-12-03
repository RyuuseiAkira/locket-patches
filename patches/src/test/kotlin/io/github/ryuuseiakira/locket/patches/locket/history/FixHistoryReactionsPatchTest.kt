// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/history/FixHistoryReactionsPatchTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Unit tests for FixHistoryReactionsPatch

package io.github.ryuuseiakira.locket.patches.locket.history

import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FixHistoryReactionsPatchTest {
    @Test
    fun `patch metadata, compatibility, and spoof dependency are configured properly`() {
        assertEquals("Fix reactions in History", fixHistoryReactionsPatch.name)
        assertTrue(fixHistoryReactionsPatch.default)
        assertEquals(1, fixHistoryReactionsPatch.compatibility?.size)
        assertEquals("com.locket.Locket", fixHistoryReactionsPatch.compatibility?.single()?.packageName)
        assertTrue(spoofSignaturePatch in fixHistoryReactionsPatch.dependencies)
    }
}
