// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/privacy/AntiUnsendPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Anti-unsend (keep retracted DM & Group messages) patch

package io.github.ryuuseiakira.locket.patches.locket.privacy

import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment: `conversationsStateReducer` `deletedMessageUids` splice closures and Group Chat
 * SQLite `pageMessages` + row mapper inside `assets/index.android.bundle` (HBC v96).
 * Mechanism: Keeps remotely unsent DM messages in place (your own local deletes in
 * `deleteMessage/start` remain unaffected) and omits `isNull(messages.deletedAt)` in Group Chat
 * SQLite paging, optionally prepending an `[unsent] ` prefix controlled by
 * `RNFBConfigModule["deletedAt"]`.
 * Constraint: Runtime toggleable via `Locket Patches` Settings (applies on restart).
 */
@Suppress("unused")
val antiUnsendPatch = patch(
    name = "Anti-unsend (keep retracted messages)",
    description = "Keeps DM and Group Chat messages visible when the other person unsends them (your own deletes stay normal), with an optional [unsent] badge. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val showUnsentBadge by booleanOption(
        key = "showUnsentBadge",
        default = true,
        title = "Mark kept messages as [unsent]",
        description = "Prepends an [unsent] prefix to text messages the other person retracted.",
        required = false,
    )

    execute {
        val badgeEnabled = showUnsentBadge ?: true
        markFeatureAppliedInMainApplication(PatchFeatureId.ANTI_UNSEND)
        applyPatchDefaultInMainApplication(PatchOptionId.ANTI_UNSEND_SHOW_BADGE, badgeEnabled.toString())

        queueBundleMutations(
            "Anti-unsend (keep retracted messages)",
            HermesMutation.AntiUnsend(
                configKey = "deletedMessageUids",
                showBadge = badgeEnabled,
                badgeValueKey = "deletedAt",
            ),
        )
    }
}
