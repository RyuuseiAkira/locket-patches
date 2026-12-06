// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/VideoFiltersAndStampPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Media3 GPU Video Filters, Retro Date Stamp & No-Crop Video Fit
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (Media3 OpenGL uRgbMatrix filter, OverlayEffect date stamp & Presentation No-Crop hook concept)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.installVideoEffectsAndOverlayHooks
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication

/**
 * Attachment:
 * 1. `VideoTransformer.cropVideo` (layout arg to Media3 `Presentation` & `videoEffects` list to `Effects.<init>`).
 * 2. Media3 `DefaultShaderProgram.drawFrame` right before `GlProgram.setFloatsUniform("uRgbMatrix", float[16])`.
 * 3. Dynamically resolved Media3 `OverlayEffect` & `BitmapOverlay` classes registered in `MainApplication.onCreate`.
 * Mechanism: Runs all 15 GPU film color filters directly inside Media3's OpenGL ES `uRgbMatrix`
 * uniform with zero extra shader passes, attaches a GPU `OverlayEffect(BitmapOverlay)` for Retro
 * Date Stamps on videos, and switches `Presentation` layout to `LAYOUT_SCALE_TO_FIT (0)` when
 * Video No-Crop Fit is enabled.
 * Constraint: Resolves all obfuscated Media3 types dynamically; preserves audio tracks and live
 * toggles cleanly in Locket Patches Settings (default ON).
 */
@Suppress("unused")
val videoFiltersAndStampPatch = patch(
    name = "Video GPU filters, date stamp & no-crop",
    description = "Applies your active GPU film color filters, Retro Date Stamp, or No-Crop letterbox fit directly onto recorded and uploaded videos inside Media3 OpenGL. [Toggle in Settings: Live]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val syncVideoFilter by booleanOption(
        key = "syncVideoFilter",
        default = true,
        title = "Sync active camera filter to videos",
        description = "Applies your active GPU film filter to recorded and uploaded videos (live toggleable in Locket Patches Settings).",
        required = false,
    )

    val syncVideoDateStamp by booleanOption(
        key = "syncVideoDateStamp",
        default = true,
        title = "Imprint Retro Date Stamp on videos",
        description = "Overlays your Retro Film Date Stamp onto video frames when Retro Date Stamp is ON (live toggleable in Locket Patches Settings).",
        required = false,
    )

    val videoNoCropFit by booleanOption(
        key = "videoNoCropFit",
        default = false,
        title = "Default No-Crop video fit",
        description = "Fits portrait/landscape uploaded videos uncropped inside a 1:1 square instead of center-cropping (live toggleable in Locket Patches Settings).",
        required = false,
    )

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.VIDEO_FILTERS_AND_STAMP)
        applyPatchDefaultInMainApplication(PatchOptionId.VIDEO_FILTER_SYNC, (syncVideoFilter ?: true).toString())
        applyPatchDefaultInMainApplication(PatchOptionId.VIDEO_DATE_STAMP_SYNC, (syncVideoDateStamp ?: true).toString())
        applyPatchDefaultInMainApplication(PatchOptionId.VIDEO_NO_CROP_FIT, (videoNoCropFit ?: false).toString())

        installVideoEffectsAndOverlayHooks()
    }
}
