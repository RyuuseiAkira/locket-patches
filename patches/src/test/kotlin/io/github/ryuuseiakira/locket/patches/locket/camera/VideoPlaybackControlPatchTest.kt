// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/VideoPlaybackControlPatchTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Unit tests for VideoPlaybackControlPatch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.Option
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures.assertValidSha1Footer
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcValidator
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesPatcher
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class VideoPlaybackControlPatchTest {

    @Test
    @Suppress("UNCHECKED_CAST")
    fun `patch metadata, category, dependencies, and options are configured properly`() {
        assertEquals("Video autoplay & data saver", videoPlaybackControlPatch.name)
        assertEquals(Constants.CATEGORY_CAMERA_MEDIA, videoPlaybackControlPatch.category)
        assertTrue(videoPlaybackControlPatch.default)
        assertEquals("com.locket.Locket", videoPlaybackControlPatch.compatibility?.single()?.packageName)
        assertTrue(spoofSignaturePatch in videoPlaybackControlPatch.dependencies)
        assertTrue(locketSettingsMenuPatch in videoPlaybackControlPatch.dependencies)

        assertEquals(setOf("autoplayMode", "startMuted"), videoPlaybackControlPatch.options.keys)

        val autoplayOpt = videoPlaybackControlPatch.options["autoplayMode"] as Option<String>
        assertEquals("always", autoplayOpt.default)
        assertEquals(setOf("always", "wifi_only", "off"), autoplayOpt.values?.values?.toSet())
        assertTrue(autoplayOpt.validator(autoplayOpt, "always"))
        assertTrue(autoplayOpt.validator(autoplayOpt, "wifi_only"))
        assertTrue(autoplayOpt.validator(autoplayOpt, "off"))
        assertFalse(autoplayOpt.validator(autoplayOpt, "cellular"))
        assertFalse(autoplayOpt.validator(autoplayOpt, ""))

        val startMutedOpt = videoPlaybackControlPatch.options["startMuted"] as Option<Boolean>
        assertEquals(false, startMutedOpt.default)
    }

    @Test
    fun `Kotlin shared IDs stay in parity with Java LocketPatchFeature and LocketPatchOption registry`() {
        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repository root from user.dir=${System.getProperty("user.dir")}"
        }
        val extRoot = File(repoRoot, "extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension")
        val featureJava = File(extRoot, "LocketPatchFeature.java").readText()
        val optionJava = File(extRoot, "LocketPatchOption.java").readText()

        assertEquals("video_playback_control", PatchFeatureId.VIDEO_PLAYBACK_CONTROL)
        assertEquals("video_autoplay_mode", PatchOptionId.VIDEO_AUTOPLAY_MODE)
        assertEquals("video_start_muted", PatchOptionId.VIDEO_START_MUTED)

        assertTrue(featureJava.contains("VIDEO_PLAYBACK_CONTROL("))
        assertTrue(featureJava.contains("\"video_playback_control\""))
        assertTrue(featureJava.contains("\"lp_video_playback_control\""))
        assertTrue(featureJava.contains("\"videoPlaybackEnabled\""))
        assertTrue(featureJava.contains("\"Video autoplay & data saver\""))

        assertTrue(optionJava.contains("VIDEO_AUTOPLAY_MODE("))
        assertTrue(optionJava.contains("\"video_autoplay_mode\""))
        assertTrue(optionJava.contains("\"lp_opt_video_autoplay_mode\""))
        assertTrue(optionJava.contains("\"autoPlay\""))

        assertTrue(optionJava.contains("VIDEO_START_MUTED("))
        assertTrue(optionJava.contains("\"video_start_muted\""))
        assertTrue(optionJava.contains("\"lp_opt_video_start_muted\""))
        assertTrue(optionJava.contains("\"VOLUME_MUTED\""))
    }

    @Test
    fun `VideoPlaybackControl relocates VideoMoment, cacheVideoAsync, and CatchUp prefetch on real bundle`() {
        val bundlePath = System.getenv("LOCKET_BUNDLE_PATH")?.let(::File)?.takeIf(File::isFile) ?: return
        val rawBundle = bundlePath.readBytes()

        val result = HermesPatcher.patch(
            rawBundle,
            listOf(
                HermesMutation.CommandChannel,
                HermesMutation.VideoPlaybackControl(
                    configKey = "videoPlaybackEnabled",
                    autoplayModeValueKey = "autoPlay",
                    startMutedValueKey = "VOLUME_MUTED",
                    cellularValueKey = "cellular",
                ),
            ),
        )
        assertValidSha1Footer(result.bytes)
        assertTrue(
            result.appliedSites.size >= 8,
            "Expected CommandChannel (2) + VideoPlaybackControl (6) Hermes sites (got ${result.appliedSites.size}).",
        )
        assertTrue(
            result.appliedSites.any { it.label.endsWith(":RewindVideoCard") },
            "Expected VideoPlaybackControl to patch RewindVideoCard.",
        )

        val patchedDoc = HbcDocument.parse(result.bytes)
        for (site in result.appliedSites.distinctBy { it.functionIndex }) {
            val meta = patchedDoc.readFunctionMeta(site.functionIndex)
            val code = patchedDoc.copySlice(meta.codeOffset, meta.codeSize)
            HbcValidator.validateFunction(patchedDoc, code, meta.frameSize, meta.highestReadCacheIndex)
        }
    }

    private fun locateRepoRoot(): File? {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        repeat(4) {
            if (dir != null) {
                if (File(dir, "extensions/extension/src/main/java").isDirectory) {
                    return dir
                }
                val nested = File(dir, "locket-patches")
                if (File(nested, "extensions/extension/src/main/java").isDirectory) {
                    return nested
                }
            }
            dir = dir?.parentFile
        }
        return null
    }
}
