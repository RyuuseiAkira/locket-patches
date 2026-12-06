// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/CameraBrightnessBoostPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Live max screen brightness boost + viewfinder sun toggle
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (MainActivity brightness boost & viewfinder drawer toggle concept)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.MAIN_ACTIVITY_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PREVIEW_VIEW_MANAGER_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.ensureMainActivityTouchHooked
import io.github.ryuuseiakira.locket.patches.shared.ensurePreviewGridDrawableHooked
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment: `LocketLifecycle.applyBrightnessBoost(Activity)` + idempotent `LocketGridDrawable`
 * viewfinder overlay attachment on `HybridPreviewViewManager` and `MainActivity.dispatchTouchEvent`.
 * Mechanism: Adds a 1-tap max screen brightness boost (night selfie fill-light / QR scanner helper)
 * inside both Locket Patches Settings and the frosted camera viewfinder drawer (`^` -> Sun icon).
 * Constraint: Live toggleable in Locket Patches Settings (default OFF); restores system brightness
 * when toggled off or when `MainActivity` pauses.
 */
@Suppress("unused")
val cameraBrightnessBoostPatch = patch(
    name = "Camera brightness boost",
    description = "Adds a 1-tap max screen brightness boost (selfie fill-light / QR helper) in Locket Patches Settings and the camera viewfinder drawer. [Toggle in Settings: Live, default OFF]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.CAMERA_BRIGHTNESS_BOOST)

        ensurePreviewGridDrawableHooked(mutableClassDefBy(PREVIEW_VIEW_MANAGER_CLASS))
        ensureMainActivityTouchHooked(mutableClassDefBy(MAIN_ACTIVITY_CLASS))
        queueBundleMutations(
            "Camera brightness boost",
            HermesMutation.ViewfinderDrawerStageSync,
        )
    }
}
