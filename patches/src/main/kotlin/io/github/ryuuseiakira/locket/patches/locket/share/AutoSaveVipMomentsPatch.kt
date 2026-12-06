// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/share/AutoSaveVipMomentsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Automatic incoming Moment archiver for starred VIP friends
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (LocketVipStore & LocketVipDialog automatic VIP moment archiver concept)

package io.github.ryuuseiakira.locket.patches.locket.share

import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.privacy.localFriendMutePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication

/**
 * Attachment: Reuses `bulkSaveMomentsPatch` moment-index stream (`LocketBridgeDispatcher` /
 * `LocketBulkSaveManager`) and `localFriendMutePatch` friend directory (`LocketFriendMuteStore`).
 * Mechanism: Whenever new Moments from user-selected VIP friend UIDs are indexed, `LocketVipStore`
 * automatically archives full-resolution photos & videos to `DCIM/Locket/VIP` (deduplicated via
 * a persistent ledger so each moment is downloaded once).
 * Constraint: Depends on `bulkSaveMomentsPatch` and `localFriendMutePatch`; live toggleable in
 * Locket Patches Settings (default OFF).
 */
@Suppress("unused")
val autoSaveVipMomentsPatch = patch(
    name = "VIP friends incoming auto-save",
    description = "Star chosen VIP friends in Locket Patches Settings to automatically archive their incoming photos & videos in full resolution to DCIM/Locket/VIP with deduplication. [Toggle in Settings: Live, default OFF]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(
        spoofSignaturePatch,
        locketSettingsMenuPatch,
        bulkSaveMomentsPatch,
        localFriendMutePatch,
    )

    val vipSubfolder by booleanOption(
        key = "vipSubfolder",
        default = true,
        title = "Save into DCIM/Locket/VIP subfolder",
        description = "Keeps VIP friends' auto-saved moments in a dedicated VIP album folder.",
        required = false,
    ) { value -> value == null || value == true || value == false }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.AUTO_SAVE_VIP_MOMENTS)
        applyPatchDefaultInMainApplication(
            PatchOptionId.VIP_AUTO_SAVE_SUBFOLDER,
            (vipSubfolder ?: true).toString(),
        )
    }
}
