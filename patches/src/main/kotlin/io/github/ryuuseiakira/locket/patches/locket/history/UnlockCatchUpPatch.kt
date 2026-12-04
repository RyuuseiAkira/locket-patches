// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/history/UnlockCatchUpPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Unlock Catch Up swipe deck patch

package io.github.ryuuseiakira.locket.patches.locket.history

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment: `androidCatchUpEnabled` and `androidCatchUpSkeletonDismissEnabled`.
 * Mechanism: Enables Locket's swipeable missed-moments Catch Up card stack (`CatchUpMomentCard`)
 * on widget launch and exposes the Catch Up preview trigger inside Support settings.
 * Constraint: Toggleable via `Locket Patches` Settings (Restart).
 */
@Suppress("unused")
val unlockCatchUpPatch = patch(
    name = "Unlock Catch Up deck",
    description = "Enables Locket's hidden swipeable Catch Up card stack for missed moments and its Settings preview row. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.UNLOCK_CATCH_UP)

        queueBundleMutations(
            "Unlock Catch Up deck",
            HermesMutation.GuardWithRNFBConfig(
                functionName = "androidCatchUpEnabled",
                configKey = "android_catch_up_enabled",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_TRUE,
            ),
            HermesMutation.GuardWithRNFBConfig(
                functionName = "androidCatchUpSkeletonDismissEnabled",
                configKey = "android_catch_up_enabled",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_TRUE,
            ),
        )
    }
}
