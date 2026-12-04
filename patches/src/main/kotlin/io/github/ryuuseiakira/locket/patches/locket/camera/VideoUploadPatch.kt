// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/VideoUploadPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget gallery video upload patch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.gold.unlockGoldPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

/**
 * Enables picking videos from Android's gallery/photo picker and routing them into Locket's
 * Media3 `VideoTransformer` square-crop, preview, thumbnail, and upload pipeline.
 *
 * Attachment: `assets/index.android.bundle` (`useCameraRoll` module initializer, `openCameraRoll`
 * generator, and `Home`'s `useCameraRoll` `onSuccess` closure).
 * Mechanism: Expands picker `MediaTypeOptions.Images` to `MediaTypeOptions.All`, raises the
 * pre-transcode file size ceiling to the configured MiB limit (default 512 MiB), attaches
 * `fileType: asset.type` in-place onto the callback payload, and relocates `Home`'s `onSuccess`
 * closure before the SHA-1 footer so picked videos enter `onRecordingFinished` while picked
 * images keep `HomeImageCrop` unchanged.
 * Constraint: Depends on `unlockGoldPatch` and `spoofSignaturePatch` so the `'camera_roll'`
 * subscriber gate is enabled on the Home screen.
 */
@Suppress("unused")
val videoUploadPatch = patch(
    name = "Upload videos from camera roll",
    description = "Allows selecting and uploading videos from the device gallery alongside photos. [Patch-time only; requires Unlock Gold]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(
        spoofSignaturePatch,
        unlockGoldPatch,
    )

    val maxVideoSizeMiB by intOption(
        key = "maxVideoSizeMiB",
        default = 512,
        values = mapOf(
            "100 MiB (Stock)" to 100,
            "256 MiB" to 256,
            "512 MiB (Default)" to 512,
            "1024 MiB (1 GiB)" to 1024,
        ),
        title = "Max video file size (MiB)",
        description = "Pre-transcode file-size limit for videos picked from the gallery (16–2047 MiB).",
        required = true,
    ) { value -> value != null && value in 16..2047 }

    execute {
        markPatchAppliedInMainApplication("markVideoUploadApplied")

        val limitBytes = (maxVideoSizeMiB ?: 512) * 1024 * 1024
        patchLocketBundle(
            HermesHbc96.Mutation.EnableCameraRollVideoUpload(
                maxFileSizeBytes = limitBytes,
            ),
        )
    }
}
