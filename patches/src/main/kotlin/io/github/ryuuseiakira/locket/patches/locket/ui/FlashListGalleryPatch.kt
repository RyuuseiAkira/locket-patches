// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/FlashListGalleryPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Enable high-performance FlashList gallery recycler
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (androidGalleryFlashListEnabled Remote Config guard concept)

package io.github.ryuuseiakira.locket.patches.locket.ui

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_GOLD_APPEARANCE
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment: `androidGalleryFlashListEnabled` inside `assets/index.android.bundle` (HBC v96).
 * Mechanism: Forces `androidGalleryFlashListEnabled()` to return `true` behind `RNFBConfigModule`
 * flag `"android_gallery_flash_list_enabled"` so Locket's History / Gallery grid uses FlashList
 * view recycling for smoother high-refresh-rate scrolling across large photo archives.
 * Constraint: Restart-toggleable in Locket Patches Settings (default ON).
 */
@Suppress("unused")
val flashListGalleryPatch = patch(
    name = "FlashList fast gallery",
    description = "Enables Locket's high-performance FlashList gallery grid recycler for smoother 120Hz scrolling in History. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.FLASHLIST_GALLERY)

        queueBundleMutations(
            "FlashList fast gallery",
            HermesMutation.GuardWithRNFBConfig(
                functionName = "androidGalleryFlashListEnabled",
                configKey = "android_gallery_flash_list_enabled",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_TRUE,
            ),
        )
    }
}
