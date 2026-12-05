// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/AmoledBlackPatchTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Unit tests for AmoledBlackPatch

package io.github.ryuuseiakira.locket.patches.locket.ui

import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures.assertValidSha1Footer
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesPatcher
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AmoledBlackPatchTest {
    @Test
    fun `patch metadata, defaults, options, and dependencies are configured properly`() {
        assertEquals("AMOLED Pure Black", amoledBlackPatch.name)
        assertTrue(amoledBlackPatch.default)
        assertEquals("com.locket.Locket", amoledBlackPatch.compatibility?.single()?.packageName)
        assertTrue(spoofSignaturePatch in amoledBlackPatch.dependencies)
        assertTrue(locketSettingsMenuPatch in amoledBlackPatch.dependencies)
        assertEquals(false, amoledBlackPatch.options["pitchBlackCards"]?.default)
    }

    @Test
    fun `AmoledBlack relocates Colors module with chrome ramp and card palette overrides on real bundle`() {
        val bundlePath = System.getenv("LOCKET_BUNDLE_PATH")?.let(::File)?.takeIf(File::isFile) ?: return
        val rawBundle = bundlePath.readBytes()

        val result = HermesPatcher.patch(
            rawBundle,
            HermesMutation.AmoledBlack(
                configKey = "BOTTOM_SHEET_SURFACE",
                pitchBlackCardsDefault = true,
                pitchBlackCardsValueKey = "DARK_GRAY",
            ),
        )
        assertValidSha1Footer(result.bytes)
        val site = result.appliedSites.single()
        val patchedDoc = HbcDocument.parse(result.bytes)
        val meta = patchedDoc.readFunctionMeta(site.functionIndex)
        val code = patchedDoc.copySlice(meta.codeOffset, meta.codeSize)
        assertTrue(code.contains(HbcOpcodes.OP_PUT_BY_VAL), "Expected PutByVal overrides on Colors object.")
        assertTrue(code.contains(HbcOpcodes.OP_STORE_TO_ENVIRONMENT), "Expected StoreToEnvironment chrome ramp override.")
    }
}
