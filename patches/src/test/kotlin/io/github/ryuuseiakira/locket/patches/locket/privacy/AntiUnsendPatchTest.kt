// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/privacy/AntiUnsendPatchTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Anti-unsend patch metadata & real-bundle HBC verification

package io.github.ryuuseiakira.locket.patches.locket.privacy

import io.github.ryuuseiakira.locket.patches.shared.Constants
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesPatcher
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AntiUnsendPatchTest {

    @Test
    fun `patch declares metadata and showUnsentBadge option`() {
        assertEquals("Anti-unsend (keep retracted messages)", antiUnsendPatch.name)
        assertEquals(Constants.CATEGORY_FEED_PRIVACY, antiUnsendPatch.category)
        assertTrue(antiUnsendPatch.default)
        assertTrue("showUnsentBadge" in antiUnsendPatch.options)
    }

    @Test
    fun `AntiUnsend rewrites DM closures and Group SQLite paging and composes with ExactTimestamps`() {
        val bundle = HbcTestFixtures.readRealBundleIfAvailable() ?: return
        val result = HermesPatcher.patch(
            bundle,
            listOf(
                HermesMutation.ExactTimestamps(),
                HermesMutation.AntiUnsend(showBadge = true),
            ),
        )
        val antiSites = result.appliedSites.filter { it.label.startsWith("AntiUnsend") }
        assertEquals(4, antiSites.size, "Expected 4 AntiUnsend sites (2 DM closures + groupPageMessages + groupRowMapper).")
        assertTrue(antiSites.any { it.label.endsWith(":dmClosure#0") })
        assertTrue(antiSites.any { it.label.endsWith(":dmClosure#1") })
        assertTrue(antiSites.any { it.label.endsWith(":groupPageMessages") })
        assertTrue(antiSites.any { it.label.endsWith(":groupRowMapper") })
    }
}
