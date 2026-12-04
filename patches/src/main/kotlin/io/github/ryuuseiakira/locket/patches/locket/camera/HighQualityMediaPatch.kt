// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/HighQualityMediaPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget High-resolution media & crisp timeline patch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment: `androidUploadThumbnailImageQuality`, `androidUploadThumbnailImageSize`,
 * `androidUseThumbnailsInTimeline`, `getAndroidCameraVideoRecordingConfig`, and `takeSnapshot` temp saver.
 * Mechanism: Guards JPEG/WebP upload quality at 1.0, raises photo upload dimension & camera video
 * capture resolution/duration, disables timeline thumbnail downscaling, and removes lossy 85%
 * intermediate snapshot compression.
 * Constraint: Values bounded to valid camera/encoder ceilings; toggleable via `Locket Patches` Settings (Restart).
 */
@Suppress("unused")
val highQualityMediaPatch = patch(
    name = "High-quality media",
    description = "Uploads full-quality photos (100%, 1440px+), unlocks 1080p extended camera video recording, and loads full-res photos in History. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val imageUploadSizePx by intOption(
        key = "imageUploadSizePx",
        default = 1440,
        values = mapOf(
            "1020 px (Stock)" to 1020,
            "1440 px (Default)" to 1440,
            "1920 px (Full HD)" to 1920,
            "2160 px (4K)" to 2160,
        ),
        title = "Photo upload size (px)",
        description = "Square upload resolution for captured and gallery Moment photos (1020–2160 px).",
        required = true,
    ) { value -> value != null && value in 1020..2160 }

    val videoResolutionPx by intOption(
        key = "videoResolutionPx",
        default = 1080,
        values = mapOf(
            "720p (Stock)" to 720,
            "1080p (Default)" to 1080,
            "1440p (2K)" to 1440,
            "2160p (4K)" to 2160,
        ),
        title = "Camera video resolution (px)",
        description = "Target resolution for in-app camera video recording (720–2160 px).",
        required = true,
    ) { value -> value != null && value in 720..2160 }

    val maxRecordingSeconds by intOption(
        key = "maxRecordingSeconds",
        default = 15,
        values = mapOf(
            "10 s (Stock Gold)" to 10,
            "15 s (Default)" to 15,
            "30 s" to 30,
            "60 s" to 60,
        ),
        title = "Max camera video duration (s)",
        description = "Maximum camera video recording length in seconds (3–60 s).",
        required = true,
    ) { value -> value != null && value in 3..60 }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.HIGH_QUALITY_MEDIA)

        val imgPx = imageUploadSizePx ?: 1440
        val vidPx = videoResolutionPx ?: 1080
        val durSec = maxRecordingSeconds ?: 15
        if (imgPx !in 1020..2160) {
            throw PatchException("imageUploadSizePx must be in 1020..2160 (got $imgPx).")
        }
        if (vidPx !in 720..2160) {
            throw PatchException("videoResolutionPx must be in 720..2160 (got $vidPx).")
        }
        if (durSec !in 3..60) {
            throw PatchException("maxRecordingSeconds must be in 3..60 (got $durSec).")
        }

        queueBundleMutations(
            "High-quality media",
            HermesMutation.GuardDoubleWithRNFBConfig(
                functionName = "androidUploadThumbnailImageQuality",
                configKey = "android_use_thumbnails_in_timeline",
                doubleValue = 1.0,
            ),
            HermesMutation.GuardIntWithRNFBConfig(
                functionName = "androidUploadThumbnailImageSize",
                configKey = "android_use_thumbnails_in_timeline",
                intValue = imgPx,
            ),
            HermesMutation.GuardWithRNFBConfig(
                functionName = "androidUseThumbnailsInTimeline",
                configKey = "android_use_thumbnails_in_timeline",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_FALSE,
            ),
            HermesMutation.UpgradeCameraQualityAndVideoConfig(
                configKey = "android_use_thumbnails_in_timeline",
                videoResolutionPx = vidPx,
                maxDurationMs = durSec * 1000,
            ),
        )
    }
}
