// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/DefaultBackCameraPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Default back camera patch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

/**
 * Switches Locket's initial `Home` camera `useState('front')` state to `'back'` while preserving
 * the camera flip toggle, Dual Camera mode, and QR scanner.
 */
@Suppress("unused")
val defaultBackCameraPatch = patch(
    name = "Default back camera",
    description = "Starts the main camera on the back lens instead of the front selfie camera. [Patch-time only]",
    default = false,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markDefaultBackCameraApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.ReplaceCallStringConst(
                functionName = "Home",
                calleeName = "useState",
                fromValue = "front",
                toValue = "back",
                requiredStrings = listOf(
                    "useCameraDevice",
                    "cameraPosition",
                    "front",
                    "back",
                ),
            ),
        )
    }
}
