// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/shared/ExtensionSyncTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Cross-check contract tests between Kotlin patches and Java extension

package io.github.ryuuseiakira.locket.patches.shared

import io.github.ryuuseiakira.locket.patches.locket.ads.removeAdsPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.defaultBackCameraPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.fasterCameraShutterPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.videoUploadPatch
import io.github.ryuuseiakira.locket.patches.locket.gold.locketGoldRingPatch
import io.github.ryuuseiakira.locket.patches.locket.gold.unlockGoldPatch
import io.github.ryuuseiakira.locket.patches.locket.history.fixHistoryReactionsPatch
import io.github.ryuuseiakira.locket.patches.locket.privacy.disableTrackingPatch
import io.github.ryuuseiakira.locket.patches.locket.privacy.ghostModePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.locket.share.removeShareWatermarksPatch
import io.github.ryuuseiakira.locket.patches.locket.ui.backgroundBlurPatch
import io.github.ryuuseiakira.locket.patches.locket.ui.disableHapticsPatch
import io.github.ryuuseiakira.locket.patches.locket.ui.hideUpgradePromptsPatch
import io.github.ryuuseiakira.locket.patches.locket.updates.bypassForcedUpdatesPatch
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ExtensionSyncTest {

    private val allPatches = listOf(
        locketSettingsMenuPatch,
        unlockGoldPatch,
        locketGoldRingPatch,
        backgroundBlurPatch,
        disableHapticsPatch,
        fasterCameraShutterPatch,
        removeShareWatermarksPatch,
        videoUploadPatch,
        defaultBackCameraPatch,
        ghostModePatch,
        removeAdsPatch,
        hideUpgradePromptsPatch,
        bypassForcedUpdatesPatch,
        disableTrackingPatch,
        fixHistoryReactionsPatch,
    )

    @Test
    fun `every patch declares a non-blank category and Locket compatibility`() {
        val allowedCategories = setOf(
            Constants.CATEGORY_SETTINGS,
            Constants.CATEGORY_GOLD_APPEARANCE,
            Constants.CATEGORY_CAMERA_MEDIA,
            Constants.CATEGORY_FEED_PRIVACY,
        )
        assertEquals(15, allPatches.size)
        for (patch in allPatches) {
            assertFalse(patch.name.isNullOrBlank(), "Patch name must not be blank.")
            assertFalse(patch.description.isNullOrBlank(), "Patch ${patch.name} missing description.")
            assertTrue(patch.default, "Patch ${patch.name} must be enabled by default.")
            assertTrue(
                patch.category in allowedCategories,
                "Patch ${patch.name} has unexpected category: ${patch.category}",
            )
            assertEquals(
                "com.locket.Locket",
                patch.compatibility?.singleOrNull()?.packageName,
                "Patch ${patch.name} compatibility mismatch.",
            )
        }
    }

    @Test
    fun `patch extension hooks match Java settings, dialog, and runtime bridge`() {
        val repoRoot = locateRepoRoot() ?: return
        val patchesRoot = File(repoRoot, "patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket")
        val extRoot = File(repoRoot, "extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension")

        val settingsJava = File(extRoot, "LocketPatchesSettings.java").readText()
        val runtimeJava = File(extRoot, "LocketPatchesRuntime.java").readText()
        val dialogJava = File(extRoot, "LocketPatchesDialog.java").readText()

        val patchSources = patchesRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .map { it.name to it.readText() }
            .toList()
        assertEquals(15, patchSources.size, "Expected 15 Kotlin patch files.")

        // 1. Every mark*Applied() called by Kotlin patches exists in LocketPatchesSettings.java.
        val markCallRegex = Regex("""markPatchAppliedInMainApplication\("([A-Za-z0-9_]+)"\)""")
        val calledMarkMethods = patchSources.flatMap { (_, text) ->
            markCallRegex.findAll(text).map { it.groupValues[1] }
        }.toSet()
        assertTrue(calledMarkMethods.isNotEmpty())
        for (markMethod in calledMarkMethods) {
            assertTrue(
                settingsJava.contains("public static void $markMethod()"),
                "LocketPatchesSettings.java is missing $markMethod()",
            )
        }

        // 2. Every is*Applied() checked by LocketPatchesDialog.java is wired by a Kotlin patch.
        val dialogAppliedRegex = Regex("""LocketPatchesSettings\.is([A-Za-z0-9_]+)Applied\(\)""")
        val dialogCheckedNames = dialogAppliedRegex.findAll(dialogJava).map { it.groupValues[1] }.toSet()
        assertTrue(dialogCheckedNames.isNotEmpty())
        for (name in dialogCheckedNames) {
            val expectedMark = "mark${name}Applied"
            assertTrue(
                expectedMark in calledMarkMethods,
                "LocketPatchesDialog checks is${name}Applied() but no patch calls $expectedMark()",
            )
        }

        // 3. Every configKey used in GuardWithRNFBConfig / ForceGoldAvatarRing / ForceSelfGoldBadge is published in LocketPatchesRuntime.java.
        val guardKeyRegex = Regex(
            """(?:GuardWithRNFBConfig|ForceGoldAvatarRing|ForceSelfGoldBadge)\([^)]*configKey\s*=\s*"([^"]+)"""",
            RegexOption.DOT_MATCHES_ALL,
        )
        val usedConfigKeys = patchSources.flatMap { (_, text) ->
            guardKeyRegex.findAll(text).map { it.groupValues[1] }
        }.toSet()
        assertTrue(usedConfigKeys.isNotEmpty())
        for (key in usedConfigKeys) {
            assertTrue(
                runtimeJava.contains("\"$key\""),
                "LocketPatchesRuntime.java does not publish configKey \"$key\"",
            )
        }

        // 4. Every guardVoidEarly("...") and direct LocketPatchesSettings->should*()Z call exists in LocketPatchesSettings.java.
        val guardVoidRegex = Regex("""guardVoidEarly\("([A-Za-z0-9_]+)"\)""")
        val directBoolRegex = Regex("""LOCKET_PATCHES_SETTINGS_CLASS->([A-Za-z0-9_]+)\(\)Z""")
        val usedGuards = patchSources.flatMap { (_, text) ->
            guardVoidRegex.findAll(text).map { it.groupValues[1] } +
                directBoolRegex.findAll(text).map { it.groupValues[1] }
        }.toSet()
        assertTrue(usedGuards.isNotEmpty())
        for (guard in usedGuards) {
            assertTrue(
                settingsJava.contains("public static boolean $guard()"),
                "LocketPatchesSettings.java is missing boolean guard $guard()",
            )
        }
    }

    private fun locateRepoRoot(): File? {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        repeat(4) {
            if (dir != null && File(dir, "extensions/extension/src/main/java").isDirectory) {
                return dir
            }
            dir = dir?.parentFile
        }
        return null
    }
}
