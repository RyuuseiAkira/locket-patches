// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/RetroDateStampPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Glowing 90s film-camera date stamp on photos
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (90s quartz LED film-camera date stamp pipeline on LocketPhotoProcessor)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.ensurePhotoPipelineHooked
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication

private val ALLOWED_STAMP_STYLES = setOf(
    "film_yy_mm_dd",
    "film_dd_mm_yy",
    "film_datetime",
    "minimal_white",
)

private val ALLOWED_STAMP_POSITIONS = setOf("bottom_right", "bottom_left", "top_right", "top_left")
private val ALLOWED_STAMP_COLORS = setOf("amber", "gold", "white", "red", "cyan")

/**
 * Attachment: Shares idempotent `ensurePhotoPipelineHooked()` (`LocketPhotoProcessor`) on Nitro
 * Image `saveToFile` and `expo-image-manipulator` crop hooks.
 * Mechanism: Imprints an authentic glowing amber-orange 90s film-camera date stamp (e.g. `'26 12 06`)
 * onto captured camera snapshots and gallery uploads inside Locket's native Bitmap pipeline, with
 * configurable format, corner position, and quartz LED glow color.
 * Constraint: Applied once per photo via temp-path deduplication; live toggleable in Locket Patches
 * Settings (default OFF).
 */
@Suppress("unused")
val retroDateStampPatch = patch(
    name = "Retro film date stamp",
    description = "Imprints a glowing 90s film-camera date stamp ('26 12 06) onto captured and uploaded Moment photos with 4 styles, 4 corners, and 5 LED glow colors. [Toggle in Settings: Live, default OFF]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val dateStampStyle by stringOption(
        key = "dateStampStyle",
        default = "film_yy_mm_dd",
        values = mapOf(
            "Retro '26 12 06 (Default)" to "film_yy_mm_dd",
            "Film 06.12.26" to "film_dd_mm_yy",
            "Full '26 12 06  20:30" to "film_datetime",
            "Minimal White 2026.12.06" to "minimal_white",
        ),
        title = "Default date stamp style",
        description = "Initial format for the film date imprint (can be changed live in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in ALLOWED_STAMP_STYLES }

    val dateStampPosition by stringOption(
        key = "dateStampPosition",
        default = "bottom_right",
        values = mapOf(
            "Bottom-right (Default)" to "bottom_right",
            "Bottom-left" to "bottom_left",
            "Top-right" to "top_right",
            "Top-left" to "top_left",
        ),
        title = "Default date stamp corner",
        description = "Corner position for the retro date imprint (can be changed live in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in ALLOWED_STAMP_POSITIONS }

    val dateStampColor by stringOption(
        key = "dateStampColor",
        default = "amber",
        values = mapOf(
            "Classic Amber Orange (Default)" to "amber",
            "Golden Yellow" to "gold",
            "Crisp White" to "white",
            "Vintage Red" to "red",
            "Neon Cyan" to "cyan",
        ),
        title = "Default LED glow color",
        description = "Quartz LED glow color for the date stamp (can be changed live in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in ALLOWED_STAMP_COLORS }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.RETRO_DATE_STAMP)

        val resolvedStyle = (dateStampStyle ?: "film_yy_mm_dd").takeIf { it in ALLOWED_STAMP_STYLES }
            ?: "film_yy_mm_dd"
        val resolvedPos = (dateStampPosition ?: "bottom_right").takeIf { it in ALLOWED_STAMP_POSITIONS }
            ?: "bottom_right"
        val resolvedColor = (dateStampColor ?: "amber").takeIf { it in ALLOWED_STAMP_COLORS }
            ?: "amber"
        applyPatchDefaultInMainApplication(PatchOptionId.DATE_STAMP_STYLE, resolvedStyle)
        applyPatchDefaultInMainApplication(PatchOptionId.DATE_STAMP_POSITION, resolvedPos)
        applyPatchDefaultInMainApplication(PatchOptionId.DATE_STAMP_COLOR, resolvedColor)

        ensurePhotoPipelineHooked()
    }
}
