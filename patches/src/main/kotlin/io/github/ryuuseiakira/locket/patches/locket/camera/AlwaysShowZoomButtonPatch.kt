// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/AlwaysShowZoomButtonPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Always show camera zoom overlay button on every Android device
//
// Upstream concept & attribution (GPL-3.0):
// - toidicakhia/morphe-app-patches (Home minZoom < neutralZoom camera zoom pill visibility gate)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment: `Home`'s `minZoom < neutralZoom` zoom-overlay visibility gate inside HBC v96.
 * Mechanism: Guards the comparison result behind `RNFBConfigModule["minZoom"]` via an
 * end-of-function trampoline using dead local registers (zero `frameSize` expansion), so single-lens
 * devices without an ultra-wide camera still show the zoom pill alongside `Extended zoom tap stops`.
 * Constraint: Restart required after toggling in Akira Patches Settings.
 */
@Suppress("unused")
val alwaysShowZoomButtonPatch = patch(
    name = "Always show camera zoom button",
    description = "Shows Locket's camera zoom button on every Android device, even without an ultra-wide lens (pairs with Extended zoom tap stops). [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.ALWAYS_SHOW_ZOOM_BUTTON)

        queueBundleMutations(
            "Always show camera zoom button",
            HermesMutation.AlwaysShowZoomButton(
                configKey = "minZoom",
            ),
        )
    }
}
