// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/Tier2PatchesTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Unit tests for all 15 Wave C Tier 2 patches & 4 Studio Dialogs

package io.github.ryuuseiakira.locket.patches.locket

import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.camera.cameraBrightnessBoostPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.cameraExposureAndFocusPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.cameraOrientationRotationPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.cameraRollHomePreviewPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.capCameraPhotoResolutionPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.fasterPhotoFallbackPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.fixWeatherLocationOverlaysPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.forceJpegUploadsPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.weatherLocationSpooferPatch
import io.github.ryuuseiakira.locket.patches.locket.history.hideHistoryFriendCardPatch
import io.github.ryuuseiakira.locket.patches.locket.misc.locketWrappedStatsPatch
import io.github.ryuuseiakira.locket.patches.locket.privacy.localFriendMutePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.locket.share.autoSaveVipMomentsPatch
import io.github.ryuuseiakira.locket.patches.locket.share.bulkSaveMomentsPatch
import io.github.ryuuseiakira.locket.patches.locket.ui.amoledBackdropThemePatch
import io.github.ryuuseiakira.locket.patches.locket.ui.appIconStudioPatch
import io.github.ryuuseiakira.locket.patches.locket.ui.flashListGalleryPatch
import io.github.ryuuseiakira.locket.patches.locket.ui.hideRollcallBannersPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Tier2PatchesTest {

    @Test
    fun `all 15 Wave C Tier 2 patches declare expected names, categories, defaults, compatibility, and dependencies`() {
        val specs = listOf(
            Triple(amoledBackdropThemePatch, "AMOLED black & custom backdrop theme", Constants.CATEGORY_GOLD_APPEARANCE),
            Triple(appIconStudioPatch, "App icon studio (35 icons)", Constants.CATEGORY_GOLD_APPEARANCE),
            Triple(cameraExposureAndFocusPatch, "Pro exposure (EV), focus ring & dual-lens filters", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(locketWrappedStatsPatch, "Locket Wrapped & activity analytics", Constants.CATEGORY_SYSTEM_TOOLS),
            Triple(autoSaveVipMomentsPatch, "VIP friends incoming auto-save", Constants.CATEGORY_FEED_PRIVACY),
            Triple(weatherLocationSpooferPatch, "Weather & location overlay spoofer", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(capCameraPhotoResolutionPatch, "Cap camera photo resolution", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(fasterPhotoFallbackPatch, "Faster photo fallback", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(forceJpegUploadsPatch, "Force crisp JPEG uploads", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(cameraBrightnessBoostPatch, "Camera brightness boost", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(cameraOrientationRotationPatch, "Camera orientation rotation", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(cameraRollHomePreviewPatch, "Camera roll home preview", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(hideRollcallBannersPatch, "Hide Rollcall banners", Constants.CATEGORY_FEED_PRIVACY),
            Triple(hideHistoryFriendCardPatch, "Hide History friend suggestions", Constants.CATEGORY_FEED_PRIVACY),
            Triple(flashListGalleryPatch, "FlashList fast gallery", Constants.CATEGORY_GOLD_APPEARANCE),
        )
        assertEquals(15, specs.size)

        for ((patch, expectedName, expectedCategory) in specs) {
            assertEquals(expectedName, patch.name)
            assertFalse(patch.description.isNullOrBlank(), "Patch $expectedName missing description.")
            assertTrue(patch.default, "Patch $expectedName must default to enabled at patch time.")
            assertEquals(expectedCategory, patch.category, "Patch $expectedName category mismatch.")

            val compat = patch.compatibility?.singleOrNull()
            assertEquals("com.locket.Locket", compat?.packageName, "Patch $expectedName package mismatch.")
            assertTrue(compat?.targets?.any { it.version == "1.247.3" } == true, "Missing 1.247.3 target on $expectedName.")
            assertTrue(compat?.targets?.any { it.version == "1.247.1" } == true, "Missing 1.247.1 target on $expectedName.")

            assertTrue(spoofSignaturePatch in patch.dependencies, "Patch $expectedName must depend on spoofSignaturePatch.")
            assertTrue(locketSettingsMenuPatch in patch.dependencies, "Patch $expectedName must depend on locketSettingsMenuPatch.")
        }

        // Extra cross-patch dependencies
        assertTrue(fixWeatherLocationOverlaysPatch in weatherLocationSpooferPatch.dependencies)
        assertTrue(bulkSaveMomentsPatch in locketWrappedStatsPatch.dependencies)
        assertTrue(localFriendMutePatch in locketWrappedStatsPatch.dependencies)
        assertTrue(bulkSaveMomentsPatch in autoSaveVipMomentsPatch.dependencies)
        assertTrue(localFriendMutePatch in autoSaveVipMomentsPatch.dependencies)
    }

    @Test
    fun `option-bearing Tier 2 patches declare exact keys, defaults, and allowed value sets`() {
        // 1. AMOLED backdrop theme (1 option)
        val themeOpt = checkNotNull(amoledBackdropThemePatch.options["backdropThemePreset"])
        assertEquals("amoled_black", themeOpt.default)
        assertEquals(
            setOf(
                "amoled_black",
                "midnight_navy",
                "obsidian_gray",
                "rose_noir",
                "emerald_night",
                "warm_espresso",
                "royal_indigo",
            ),
            themeOpt.values?.values?.toSet(),
        )
        assertEquals(1, amoledBackdropThemePatch.options.size)

        // 2. Pro exposure (EV), focus ring & dual-lens filters (3 Wave C options + Wave D frontCameraFilterPreset)
        assertEquals(0, cameraExposureAndFocusPatch.options["defaultExposureEvTenths"]?.default)
        assertEquals(true, cameraExposureAndFocusPatch.options["showExposureButton"]?.default)
        assertEquals(true, cameraExposureAndFocusPatch.options["showFocusRingHud"]?.default)
        assertEquals("same", cameraExposureAndFocusPatch.options["frontCameraFilterPreset"]?.default)
        assertEquals(4, cameraExposureAndFocusPatch.options.size)

        // 3. VIP friends incoming auto-save (1 option)
        assertEquals(true, autoSaveVipMomentsPatch.options["vipSubfolder"]?.default)
        assertEquals(1, autoSaveVipMomentsPatch.options.size)

        // 4. Weather & location overlay spoofer (5 options)
        assertEquals(true, weatherLocationSpooferPatch.options["spoofWeatherEnabled"]?.default)
        assertEquals(22, weatherLocationSpooferPatch.options["spoofWeatherTempC"]?.default)
        val condOpt = checkNotNull(weatherLocationSpooferPatch.options["spoofWeatherCondition"])
        assertEquals("clear", condOpt.default)
        assertEquals(
            setOf("clear", "partly_cloudy", "cloudy", "rain", "heavy_rain", "thunderstorm", "snow", "fog"),
            condOpt.values?.values?.toSet(),
        )
        assertEquals(true, weatherLocationSpooferPatch.options["spoofWeatherDaylight"]?.default)
        assertEquals(false, weatherLocationSpooferPatch.options["spoofLocationEnabled"]?.default)
        assertEquals(5, weatherLocationSpooferPatch.options.size)

        // 5. Faster photo fallback (1 option)
        val jpegOpt = checkNotNull(fasterPhotoFallbackPatch.options["defaultCameraJpegQuality"])
        assertEquals(85, jpegOpt.default)
        assertEquals(setOf(75, 85, 92, 100), jpegOpt.values?.values?.toSet())
        assertEquals(1, fasterPhotoFallbackPatch.options.size)

        // Option-less Tier 2 patches (10 patches)
        assertTrue(appIconStudioPatch.options.isEmpty())
        assertTrue(locketWrappedStatsPatch.options.isEmpty())
        assertTrue(capCameraPhotoResolutionPatch.options.isEmpty())
        assertTrue(forceJpegUploadsPatch.options.isEmpty())
        assertTrue(cameraBrightnessBoostPatch.options.isEmpty())
        assertTrue(cameraOrientationRotationPatch.options.isEmpty())
        assertTrue(cameraRollHomePreviewPatch.options.isEmpty())
        assertTrue(hideRollcallBannersPatch.options.isEmpty())
        assertTrue(hideHistoryFriendCardPatch.options.isEmpty())
        assertTrue(flashListGalleryPatch.options.isEmpty())
    }

    @Test
    fun `Tier 2 feature IDs, option IDs, and 4 Studio Dialog wirings stay synced with Java extension`() {
        assertEquals("amoled_backdrop_theme", PatchFeatureId.AMOLED_BACKDROP_THEME)
        assertEquals("app_icon_studio", PatchFeatureId.APP_ICON_STUDIO)
        assertEquals("camera_exposure_focus", PatchFeatureId.CAMERA_EXPOSURE_FOCUS)
        assertEquals("locket_wrapped_stats", PatchFeatureId.LOCKET_WRAPPED_STATS)
        assertEquals("auto_save_vip_moments", PatchFeatureId.AUTO_SAVE_VIP_MOMENTS)
        assertEquals("weather_location_spoofer", PatchFeatureId.WEATHER_LOCATION_SPOOFER)
        assertEquals("cap_camera_photo_resolution", PatchFeatureId.CAP_CAMERA_PHOTO_RESOLUTION)
        assertEquals("faster_photo_fallback", PatchFeatureId.FASTER_PHOTO_FALLBACK)
        assertEquals("force_jpeg_uploads", PatchFeatureId.FORCE_JPEG_UPLOADS)
        assertEquals("camera_brightness_boost", PatchFeatureId.CAMERA_BRIGHTNESS_BOOST)
        assertEquals("camera_orientation_rotation", PatchFeatureId.CAMERA_ORIENTATION_ROTATION)
        assertEquals("camera_roll_home_preview", PatchFeatureId.CAMERA_ROLL_HOME_PREVIEW)
        assertEquals("hide_rollcall_banners", PatchFeatureId.HIDE_ROLLCALL_BANNERS)
        assertEquals("hide_history_friend_card", PatchFeatureId.HIDE_HISTORY_FRIEND_CARD)
        assertEquals("flashlist_gallery", PatchFeatureId.FLASHLIST_GALLERY)

        assertEquals("backdrop_theme_preset", PatchOptionId.BACKDROP_THEME_PRESET)
        assertEquals("camera_exposure_ev_tenths", PatchOptionId.CAMERA_EXPOSURE_EV_TENTHS)
        assertEquals("exposure_quick_toggle", PatchOptionId.EXPOSURE_QUICK_TOGGLE)
        assertEquals("focus_ring_hud", PatchOptionId.FOCUS_RING_HUD)
        assertEquals("vip_auto_save_subfolder", PatchOptionId.VIP_AUTO_SAVE_SUBFOLDER)
        assertEquals("spoof_weather_enabled", PatchOptionId.SPOOF_WEATHER_ENABLED)
        assertEquals("spoof_weather_temp_c", PatchOptionId.SPOOF_WEATHER_TEMP_C)
        assertEquals("spoof_weather_condition", PatchOptionId.SPOOF_WEATHER_CONDITION)
        assertEquals("spoof_weather_daylight", PatchOptionId.SPOOF_WEATHER_DAYLIGHT)
        assertEquals("spoof_location_enabled", PatchOptionId.SPOOF_LOCATION_ENABLED)
        assertEquals("camera_jpeg_quality_pct", PatchOptionId.CAMERA_JPEG_QUALITY_PCT)

        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repository root from user.dir=${System.getProperty("user.dir")}"
        }
        val extRoot = File(repoRoot, "extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension")
        val requiredHelpers = listOf(
            "LocketBackdropTheme.java",
            "LocketAppIconManager.java",
            "LocketAppIconDialog.java",
            "LocketCameraProController.java",
            "LocketStatsDialog.java",
            "LocketVipStore.java",
            "LocketVipDialog.java",
            "LocketOverlaySpooferDialog.java",
        )
        for (name in requiredHelpers) {
            assertTrue(File(extRoot, name).isFile, "Expected $name to exist in Java extension.")
        }

        val dialogJava = File(extRoot, "LocketPatchesDialog.java").readText()
        assertTrue(dialogJava.contains("LocketAppIconDialog.show("), "LocketPatchesDialog must open LocketAppIconDialog.show.")
        assertTrue(dialogJava.contains("LocketStatsDialog.show("), "LocketPatchesDialog must open LocketStatsDialog.show.")
        assertTrue(dialogJava.contains("LocketVipDialog.show("), "LocketPatchesDialog must open LocketVipDialog.show.")
        assertTrue(dialogJava.contains("LocketOverlaySpooferDialog.show("), "LocketPatchesDialog must open LocketOverlaySpooferDialog.show.")

        val settingsJava = File(extRoot, "LocketPatchesSettings.java").readText()
        assertTrue(
            settingsJava.contains("isCameraFallbackJpegQualityOverridden()"),
            "LocketPatchesSettings must expose isCameraFallbackJpegQualityOverridden().",
        )
        assertTrue(
            settingsJava.contains("getCameraFallbackJpegQuality()"),
            "LocketPatchesSettings must expose getCameraFallbackJpegQuality().",
        )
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
