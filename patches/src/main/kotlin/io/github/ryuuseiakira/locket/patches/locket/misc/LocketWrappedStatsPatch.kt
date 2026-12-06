// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/misc/LocketWrappedStatsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Offline Locket Wrapped & activity analytics dashboard
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (LocketStatsDialog offline analytics & 1080x1080 Wrapped card concept)

package io.github.ryuuseiakira.locket.patches.locket.misc

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.privacy.localFriendMutePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.locket.share.bulkSaveMomentsPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_WIDGETS_SYSTEM
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication

/**
 * Attachment: Launches `LocketStatsDialog` from Locket Patches Settings (`LocketPatchesDialog`),
 * reusing `bulkSaveMomentsPatch`'s indexed moment stream and `localFriendMutePatch`'s cached
 * friend directory.
 * Mechanism: Computes 100% offline analytics (Top 10 Friends leaderboard, longest streak,
 * photo/video ratio, peak activity hour) and supports 1-tap export of a 1080x1080 dark-gold
 * Locket Wrapped PNG share card.
 * Constraint: Depends on `bulkSaveMomentsPatch` and `localFriendMutePatch`; live toggleable in
 * Locket Patches Settings (default ON).
 */
@Suppress("unused")
val locketWrappedStatsPatch = patch(
    name = "Locket Wrapped & activity analytics",
    description = "Adds an offline Locket Wrapped dashboard inside Locket Patches Settings (Top 10 Friends leaderboard, longest streak, photo/video ratio, peak hour) with 1-tap 1080x1080 Wrapped card export. [Toggle in Settings: Live]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_WIDGETS_SYSTEM)

    dependsOn(
        spoofSignaturePatch,
        locketSettingsMenuPatch,
        bulkSaveMomentsPatch,
        localFriendMutePatch,
    )

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.LOCKET_WRAPPED_STATS)
    }
}
