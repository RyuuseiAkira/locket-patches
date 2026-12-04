// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/FasterCameraShutterPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Faster camera shutter patch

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
 * Restores fast `takeSnapshot` shutter behavior on Android 14+ (API 34+) by disabling the
 * `isApiLevelInRange` gate around `take_photo_api_levels` when enabled in Locket Patches.
 *
 * Attachment: `assets/index.android.bundle` (`isApiLevelInRange` helper).
 * Mechanism: Prepends a runtime check against `nativeModuleProxy.RNFBConfigModule.take_photo_api_levels`
 * to return `false` when active, or falls through verbatim to the stock API range logic when off/paused.
 * Constraint: Preview-frame snapshots trade HDR, focus lock, and low-light multi-frame quality
 * for faster capture speed; toggleable in Locket Patches Settings.
 */
@Suppress("unused")
val fasterCameraShutterPatch = patch(
    name = "Faster camera shutter",
    description = "Uses fast preview snapshots on Android 14+ (API 34+) instead of full-capture takePhoto. Trades HDR/low-light quality for shutter speed. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markFastCameraApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "isApiLevelInRange",
                configKey = "take_photo_api_levels",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
            ),
        )
    }
}
