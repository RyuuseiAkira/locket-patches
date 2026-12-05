// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/FullResAvatarSavePatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Full-resolution avatar viewer & gallery save patch

package io.github.ryuuseiakira.locket.patches.locket.ui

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
 * Attachment: `AvatarV2InnerCircle` inside `assets/index.android.bundle` (HBC v96), bridged to
 * `LocketAvatarDialog` via `LocketBridgeDispatcher`.
 * Mechanism: Wraps the `profile_picture_url` `FastImage` element in `<Pressable onLongPress=...>`
 * with no `onPress` prop so stock short-tap handlers stay intact while long-pressing any avatar
 * opens a full-resolution preview modal with one-tap Save to Gallery (`MediaStore`) and Copy URL.
 * Constraint: Live toggleable in `Locket Patches` Settings (`LocketBridgeDispatcher` gates live).
 */
@Suppress("unused")
val fullResAvatarSavePatch = patch(
    name = "Full-res avatar viewer & save",
    description = "Long-press any profile avatar in chats, headers, or friend lists to preview it in full resolution and save it to Pictures/Locket. [Toggle in Settings: Live]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.FULL_RES_AVATAR_SAVE)

        queueBundleMutations(
            "Full-res avatar viewer & save",
            HermesMutation.FullResAvatarSave,
        )
    }
}
