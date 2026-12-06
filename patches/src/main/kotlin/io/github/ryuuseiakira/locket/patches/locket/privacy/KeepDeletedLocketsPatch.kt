// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/privacy/KeepDeletedLocketsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Keep deleted Lockets cached in History
//
// Upstream concept & attribution (GPL-3.0):
// - toidicakhia/morphe-app-patches (commit 79ee42de: Keep deleted Lockets History reducer discovery)

package io.github.ryuuseiakira.locket.patches.locket.privacy

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment: The two `deletedMoments` reducer mutator closures (`setDeletedMoments` and
 * `addDeletedMoments`) structurally discovered inside the History reducer in
 * `assets/index.android.bundle` (HBC v96).
 * Mechanism: Wraps both mutators with an `RNFBConfigModule["deletedMoments"]` guard so when
 * enabled, cached Moments stay visible in History after friends delete them while your own manual
 * `deleteMoment` actions continue working normally.
 * Constraint: Restart required after toggling in Locket Patches Settings (default ON). Media not
 * previously cached on-device may no longer load once deleted from Firebase Storage.
 */
@Suppress("unused")
val keepDeletedLocketsPatch = patch(
    name = "Keep deleted Lockets",
    description = "Keeps Moments that are already cached in History visible after friends delete them, while your own deletes continue working. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.KEEP_DELETED_LOCKETS)

        queueBundleMutations(
            "Keep deleted Lockets",
            HermesMutation.KeepDeletedLockets(configKey = "deletedMoments"),
        )
    }
}
