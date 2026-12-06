// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/Tier3PatchesTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Unit tests for all 6 Wave D Tier 3 patches, Studio Dialogs & Bilingual LocketI18n

package io.github.ryuuseiakira.locket.patches.locket

import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.camera.cameraExposureAndFocusPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.liveCameraFiltersPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.noCropGalleryFitPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.proCameraStudioPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.retroDateStampPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.videoFiltersAndStampPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.vietnameseCaptionPresetsPatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class Tier3PatchesTest {

    @Test
    fun `all 6 Wave D Tier 3 patches declare expected names, categories, defaults, compatibility, and dependencies`() {
        val specs = listOf(
            Triple(liveCameraFiltersPatch, "Live camera filters (iOS & Film)", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(noCropGalleryFitPatch, "No-Crop gallery blur fit & Polaroid", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(retroDateStampPatch, "Retro film date stamp", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(proCameraStudioPatch, "Pro-Mist glow, Leica frames & Photobooth studio", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(videoFiltersAndStampPatch, "Video GPU filters, date stamp & no-crop", Constants.CATEGORY_CAMERA_MEDIA),
            Triple(vietnameseCaptionPresetsPatch, "Vietnamese viral caption pack", Constants.CATEGORY_CAMERA_MEDIA),
        )
        assertEquals(6, specs.size)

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
    }

    @Test
    fun `Tier 3 patches and dual-lens CameraExposureAndFocusPatch declare exact option keys, defaults, and allowed sets`() {
        val expectedFilters = setOf(
            "none",
            "ios_vivid",
            "fuji_classic",
            "golden_hour",
            "cool_tokyo",
            "bw_noir",
            "pastel_dream",
            "kodak_90s",
            "moody_night",
            "peach_glow",
            "cpm35",
            "d_classic",
            "grd_r",
            "soft_pink",
            "cine_teal",
            "disposable",
        )

        // 1. Live camera filters (4 options)
        val filterOpt = checkNotNull(liveCameraFiltersPatch.options["defaultFilter"])
        assertEquals("none", filterOpt.default)
        assertEquals(expectedFilters, filterOpt.values?.values?.toSet())
        assertEquals(true, liveCameraFiltersPatch.options["showFilterQuickButton"]?.default)
        val intensityOpt = checkNotNull(liveCameraFiltersPatch.options["filterIntensityPct"])
        assertEquals(100, intensityOpt.default)
        assertEquals(setOf(25, 50, 75, 100), intensityOpt.values?.values?.toSet())
        val filmEffectOpt = checkNotNull(liveCameraFiltersPatch.options["filmEffect"])
        assertEquals("off", filmEffectOpt.default)
        assertEquals(setOf("off", "vignette", "grain", "analog"), filmEffectOpt.values?.values?.toSet())
        assertEquals(4, liveCameraFiltersPatch.options.size)

        // 2. Dual-lens CameraExposureAndFocusPatch (frontCameraFilterPreset 4th option)
        val frontOpt = checkNotNull(cameraExposureAndFocusPatch.options["frontCameraFilterPreset"])
        assertEquals("same", frontOpt.default)
        assertTrue(frontOpt.values?.values?.containsAll(setOf("same", "none", "peach_glow", "soft_pink", "ios_vivid")) == true)
        assertEquals(4, cameraExposureAndFocusPatch.options.size)

        // 3. No-Crop gallery blur fit & Polaroid (1 option)
        val fitOpt = checkNotNull(noCropGalleryFitPatch.options["frameStyle"])
        assertEquals("blur_fit", fitOpt.default)
        assertEquals(
            setOf("blur_fit", "polaroid_white", "polaroid_black", "polaroid_date", "cinema_matte"),
            fitOpt.values?.values?.toSet(),
        )
        assertEquals(1, noCropGalleryFitPatch.options.size)

        // 4. Retro film date stamp (3 options)
        val styleOpt = checkNotNull(retroDateStampPatch.options["dateStampStyle"])
        assertEquals("film_yy_mm_dd", styleOpt.default)
        assertEquals(
            setOf("film_yy_mm_dd", "film_dd_mm_yy", "film_datetime", "minimal_white"),
            styleOpt.values?.values?.toSet(),
        )
        val posOpt = checkNotNull(retroDateStampPatch.options["dateStampPosition"])
        assertEquals("bottom_right", posOpt.default)
        assertEquals(
            setOf("bottom_right", "bottom_left", "top_right", "top_left"),
            posOpt.values?.values?.toSet(),
        )
        val colorOpt = checkNotNull(retroDateStampPatch.options["dateStampColor"])
        assertEquals("amber", colorOpt.default)
        assertEquals(
            setOf("amber", "gold", "white", "red", "cyan"),
            colorOpt.values?.values?.toSet(),
        )
        assertEquals(3, retroDateStampPatch.options.size)

        // 5. Pro-Mist glow, Leica frames & Photobooth studio (2 options)
        val mistOpt = checkNotNull(proCameraStudioPatch.options["proMistBloom"])
        assertEquals("off", mistOpt.default)
        assertEquals(setOf("off", "mist_1_8", "mist_1_4", "mist_1_2"), mistOpt.values?.values?.toSet())
        val frameOpt = checkNotNull(proCameraStudioPatch.options["archivalCameraFrame"])
        assertEquals("off", frameOpt.default)
        assertEquals(setOf("off", "leica_white", "leica_black", "film_35mm"), frameOpt.values?.values?.toSet())
        assertEquals(2, proCameraStudioPatch.options.size)

        // 6. Video GPU filters, date stamp & no-crop (3 options)
        assertEquals(true, videoFiltersAndStampPatch.options["syncVideoFilter"]?.default)
        assertEquals(true, videoFiltersAndStampPatch.options["syncVideoDateStamp"]?.default)
        assertEquals(false, videoFiltersAndStampPatch.options["videoNoCropFit"]?.default)
        assertEquals(3, videoFiltersAndStampPatch.options.size)

        // 7. Vietnamese viral caption pack (1 patch-time option)
        assertEquals("", vietnameseCaptionPresetsPatch.options["customPresets"]?.default)
        assertEquals(1, vietnameseCaptionPresetsPatch.options.size)
    }

    @Test
    fun `Tier 3 feature IDs, option IDs, Studio dialogs, and bilingual LocketI18n stay synced with Java extension`() {
        // Kotlin PatchFeatureId parity
        assertEquals("live_camera_filters", PatchFeatureId.LIVE_CAMERA_FILTERS)
        assertEquals("no_crop_gallery_fit", PatchFeatureId.NO_CROP_GALLERY_FIT)
        assertEquals("retro_date_stamp", PatchFeatureId.RETRO_DATE_STAMP)
        assertEquals("pro_camera_studio", PatchFeatureId.PRO_CAMERA_STUDIO)
        assertEquals("video_filters_and_stamp", PatchFeatureId.VIDEO_FILTERS_AND_STAMP)
        assertEquals("vietnamese_caption_presets", PatchFeatureId.VIETNAMESE_CAPTION_PRESETS)

        // Kotlin PatchOptionId parity (all 14 new Wave D options)
        assertEquals("camera_filter_preset", PatchOptionId.CAMERA_FILTER_PRESET)
        assertEquals("filter_quick_toggle", PatchOptionId.FILTER_QUICK_TOGGLE)
        assertEquals("camera_filter_intensity_pct", PatchOptionId.CAMERA_FILTER_INTENSITY_PCT)
        assertEquals("camera_film_effect", PatchOptionId.CAMERA_FILM_EFFECT)
        assertEquals("front_camera_filter_preset", PatchOptionId.FRONT_CAMERA_FILTER_PRESET)
        assertEquals("no_crop_fit_style", PatchOptionId.NO_CROP_FIT_STYLE)
        assertEquals("date_stamp_style", PatchOptionId.DATE_STAMP_STYLE)
        assertEquals("date_stamp_position", PatchOptionId.DATE_STAMP_POSITION)
        assertEquals("date_stamp_color", PatchOptionId.DATE_STAMP_COLOR)
        assertEquals("pro_mist_bloom", PatchOptionId.PRO_MIST_BLOOM)
        assertEquals("archival_camera_frame", PatchOptionId.ARCHIVAL_CAMERA_FRAME)
        assertEquals("video_filter_sync", PatchOptionId.VIDEO_FILTER_SYNC)
        assertEquals("video_date_stamp_sync", PatchOptionId.VIDEO_DATE_STAMP_SYNC)
        assertEquals("video_no_crop_fit", PatchOptionId.VIDEO_NO_CROP_FIT)

        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repository root from user.dir=${System.getProperty("user.dir")}"
        }
        val extRoot = File(repoRoot, "extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension")

        val requiredHelpers = listOf(
            "LocketPhotoProcessor.java",
            "LocketPhotoboothDialog.java",
            "LocketCaptionPresets.java",
            "LocketCustomCaptionsDialog.java",
            "LocketI18n.java",
        )
        for (name in requiredHelpers) {
            assertTrue(File(extRoot, name).isFile, "Expected $name to exist in Java extension.")
        }

        // Photobooth & Custom Captions Studio Dialog wiring + LocketI18n wiring
        val dialogJava = File(extRoot, "LocketPatchesDialog.java").readText()
        assertTrue(dialogJava.contains("LocketPhotoboothDialog.show("), "LocketPatchesDialog must open LocketPhotoboothDialog.show.")
        assertTrue(dialogJava.contains("LocketCustomCaptionsDialog.show("), "LocketPatchesDialog must open LocketCustomCaptionsDialog.show.")
        assertTrue(dialogJava.contains("LocketI18n."), "LocketPatchesDialog must wire LocketI18n for bilingual UI & search.")

        val settingsJava = File(extRoot, "LocketPatchesSettings.java").readText()
        assertTrue(
            settingsJava.contains("public static void setPatchCustomPresets(String"),
            "LocketPatchesSettings must expose setPatchCustomPresets(String).",
        )

        val runtimeJava = File(extRoot, "LocketPatchesRuntime.java").readText()
        assertTrue(
            runtimeJava.contains("LocketCaptionPresets.buildOverlayItemsJson("),
            "LocketPatchesRuntime must publish dynamic JSON via LocketCaptionPresets.buildOverlayItemsJson().",
        )

        // Verify LocketI18n covers ALL 87 LocketPatchFeature constants and ALL 76 LocketPatchOption constants.
        val featureJava = File(extRoot, "LocketPatchFeature.java").readText()
        val optionJava = File(extRoot, "LocketPatchOption.java").readText()
        val i18nJava = File(extRoot, "LocketI18n.java").readText()

        val featureConsts = Regex(
            """([A-Z0-9_]+)\(\s*"[^"]+",\s*"[^"]+",\s*(?:"[^"]+"|null),\s*(?:"[^"]+"|null),\s*(?:true|false)""",
            RegexOption.DOT_MATCHES_ALL,
        ).findAll(featureJava).map { it.groupValues[1] }.toList()
        assertEquals(87, featureConsts.size, "Expected 87 enum constants in LocketPatchFeature.java.")

        val optionConsts = Regex(
            """([A-Z0-9_]+)\(\s*"[^"]+",\s*LocketPatchFeature\.[A-Z0-9_]+,\s*"[^"]+",\s*(?:"[^"]+"|null)""",
            RegexOption.DOT_MATCHES_ALL,
        ).findAll(optionJava).map { it.groupValues[1] }.toList()
        assertEquals(76, optionConsts.size, "Expected 76 enum constants in LocketPatchOption.java.")

        val featTitleBody = checkNotNull(
            extractJavaMethodBody(i18nJava, Regex("""\bString\s+vietnameseFeatureTitle\s*\([^)]*\)\s*\{""")),
        ) { "Could not locate vietnameseFeatureTitle(...) in LocketI18n.java" }
        val featSubtitleBody = checkNotNull(
            extractJavaMethodBody(i18nJava, Regex("""\bString\s+vietnameseFeatureSubtitle\s*\([^)]*\)\s*\{""")),
        ) { "Could not locate vietnameseFeatureSubtitle(...) in LocketI18n.java" }
        val optTitleBody = checkNotNull(
            extractJavaMethodBody(i18nJava, Regex("""\bString\s+vietnameseOptionTitle\s*\([^)]*\)\s*\{""")),
        ) { "Could not locate vietnameseOptionTitle(...) in LocketI18n.java" }
        val optSubtitleBody = checkNotNull(
            extractJavaMethodBody(i18nJava, Regex("""\bString\s+vietnameseOptionSubtitle\s*\([^)]*\)\s*\{""")),
        ) { "Could not locate vietnameseOptionSubtitle(...) in LocketI18n.java" }

        val missingFeatTitles = featureConsts.filterNot { Regex("""\bcase\s+$it\b""").containsMatchIn(featTitleBody) }
        assertTrue(missingFeatTitles.isEmpty(), "vietnameseFeatureTitle missing: $missingFeatTitles")
        val missingFeatSubtitles = featureConsts.filterNot { Regex("""\bcase\s+$it\b""").containsMatchIn(featSubtitleBody) }
        assertTrue(missingFeatSubtitles.isEmpty(), "vietnameseFeatureSubtitle missing: $missingFeatSubtitles")

        val missingOptTitles = optionConsts.filterNot { Regex("""\bcase\s+$it\b""").containsMatchIn(optTitleBody) }
        assertTrue(missingOptTitles.isEmpty(), "vietnameseOptionTitle missing: $missingOptTitles")
        val missingOptSubtitles = optionConsts.filterNot { Regex("""\bcase\s+$it\b""").containsMatchIn(optSubtitleBody) }
        assertTrue(missingOptSubtitles.isEmpty(), "vietnameseOptionSubtitle missing: $missingOptSubtitles")

        assertTrue(i18nJava.contains("normalizeForSearch("), "LocketI18n must expose normalizeForSearch(String).")
        assertTrue(i18nJava.contains("isVietnamese("), "LocketI18n must expose isVietnamese().")
        assertTrue(i18nJava.contains("setLanguage("), "LocketI18n must expose setLanguage(Context, String).")

        val optionPickerJava = File(extRoot, "LocketOptionPickerDialog.java").readText()
        assertTrue(
            optionPickerJava.contains("TYPE_NUMBER_FLAG_SIGNED"),
            "LocketOptionPickerDialog must allow signed integer entry (TYPE_NUMBER_FLAG_SIGNED) for negative minValue options.",
        )
        assertTrue(
            optionPickerJava.contains("LocketI18n.presetLabel("),
            "LocketOptionPickerDialog must localize presets via LocketI18n.presetLabel(...).",
        )

        val sheetComponentsJava = File(extRoot, "LocketSheetComponents.java").readText()
        assertTrue(
            sheetComponentsJava.contains("LocketI18n."),
            "LocketSheetComponents must localize badges and buttons via LocketI18n.",
        )
        assertTrue(
            settingsJava.contains("LocketI18n."),
            "LocketPatchesSettings must localize option value formatting via LocketI18n.",
        )
        assertTrue(
            dialogJava.contains("vietnameseFeatureTitle("),
            "LocketPatchesDialog must index vietnameseFeatureTitle(...) unconditionally for bilingual search in EN mode.",
        )
    }

    private fun extractJavaMethodBody(source: String, signatureRegex: Regex): String? {
        val match = signatureRegex.find(source) ?: return null
        val openBrace = match.range.last
        var depth = 0
        var i = openBrace
        var inLineComment = false
        var inBlockComment = false
        var inString = false
        var inChar = false

        while (i < source.length) {
            val c = source[i]
            val next = if (i + 1 < source.length) source[i + 1] else '\u0000'
            when {
                inLineComment -> if (c == '\n') inLineComment = false
                inBlockComment -> if (c == '*' && next == '/') {
                    inBlockComment = false
                    i++
                }
                inString -> if (c == '\\') i++ else if (c == '"') inString = false
                inChar -> if (c == '\\') i++ else if (c == '\'') inChar = false
                c == '/' && next == '/' -> {
                    inLineComment = true
                    i++
                }
                c == '/' && next == '*' -> {
                    inBlockComment = true
                    i++
                }
                c == '"' -> inString = true
                c == '\'' -> inChar = true
                c == '{' -> depth++
                c == '}' -> {
                    depth--
                    if (depth == 0) {
                        return source.substring(openBrace, i + 1)
                    }
                }
            }
            i++
        }
        return null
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
