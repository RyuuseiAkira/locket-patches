// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/history/FixHistoryReactionsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Fix reactions in History patch

package io.github.ryuuseiakira.locket.patches.locket.history

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

/**
 * Fixes reactions sent from Locket's History screen (`ReactionSelectorWithEmojiPicker`) so they
 * carry `from_memory: true` in the `reactToMoment` payload and register on Locket's servers.
 *
 * Attachment: `assets/index.android.bundle` (`reactToMoment` generator with `LoadParam rX, 3` -> `intensity`).
 * Mechanism: Repurposes a non-overlapping 11-byte identifier slot to `from_memory`, updates the
 * HBC v96 identifier hash table, replaces `LoadParam rX, 3` with `LoadConstTrue rX`, and points
 * `PutNewOwnById` from `intensity` to `from_memory`.
 * Constraint: Leaves live catch-up/poll/chat reactions untouched.
 */
@Suppress("unused")
val fixHistoryReactionsPatch = patch(
    name = "Fix reactions in History",
    description = "Includes from_memory: true in History reaction requests so reactions register on the server. [Patch-time only]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markFixHistoryReactionsApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.FixHistoryReactionPayload(),
        )
    }
}
