// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/NoCropGalleryFitPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / No-Crop Gaussian Blur Fit & Polaroid Frame for gallery photos
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (expo-image-manipulator square-crop interception & No-Crop Gaussian/Polaroid composer)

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

private val ALLOWED_FIT_STYLES = setOf(
    "blur_fit",
    "polaroid_white",
    "polaroid_black",
    "polaroid_date",
    "cinema_matte",
)

/**
 * Attachment: Shares idempotent `ensurePhotoPipelineHooked()` (`LocketPhotoProcessor`) on
 * `expo-image-manipulator` URI & `CropTransformer.transform(Bitmap)` hooks.
 * Mechanism: Intercepts `expo-image-manipulator`'s square center-crop on non-square portrait
 * (`9:16` / `3:4`) or landscape (`16:9` / `4:3`) gallery uploads and composes the full uncropped
 * photo inside a `1:1` square over a smooth Gaussian-blurred backdrop, classic white/black
 * Polaroid frame, Polaroid with date, or Cinema Matte frame.
 * Constraint: Only intercepts Moment gallery uploads (never Profile Pics, Group Photos, or
 * Rollcall); live toggleable in Locket Patches Settings (default OFF).
 */
@Suppress("unused")
val noCropGalleryFitPatch = patch(
    name = "No-Crop gallery blur fit & Polaroid",
    description = "Keeps full portrait/landscape gallery photos uncropped inside a 1:1 Gaussian-blurred background or white/black Polaroid frame instead of slicing them square. [Toggle in Settings: Live, default OFF]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val frameStyle by stringOption(
        key = "frameStyle",
        default = "blur_fit",
        values = mapOf(
            "Gaussian Blur Fit (Default)" to "blur_fit",
            "White Polaroid Frame" to "polaroid_white",
            "Black Darkroom Frame" to "polaroid_black",
            "Polaroid + Auto Date" to "polaroid_date",
            "Cinema Matte Frame" to "cinema_matte",
        ),
        title = "Default No-Crop frame style",
        description = "Background frame style for uncropped gallery photos (switchable live in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in ALLOWED_FIT_STYLES }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.NO_CROP_GALLERY_FIT)

        val resolvedStyle = (frameStyle ?: "blur_fit").takeIf { it in ALLOWED_FIT_STYLES } ?: "blur_fit"
        applyPatchDefaultInMainApplication(PatchOptionId.NO_CROP_FIT_STYLE, resolvedStyle)

        ensurePhotoPipelineHooked()
    }
}
