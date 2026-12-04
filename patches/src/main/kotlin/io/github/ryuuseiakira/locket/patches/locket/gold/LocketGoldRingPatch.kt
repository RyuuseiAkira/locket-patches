// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/gold/LocketGoldRingPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Gold avatar ring & heart badge patch

package io.github.ryuuseiakira.locket.patches.locket.gold

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_GOLD_APPEARANCE
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

/**
 * Displays Locket's client-side Gold `#FFB800` avatar ring and Gold heart badge (`ic_gold_heart`)
 * locally on the device, with independent toggles in Locket Patches settings.
 *
 * Attachment: `assets/index.android.bundle` (`AvatarV2`'s `getDynamicStyles` and
 * `doesUserHaveGoldBadge`) and `MainApplication.onCreate`.
 * Mechanism: Injects a runtime check on `withBorderInGold` before the `DEFAULT_BORDER_COLOR` vs
 * `YELLOW` branch in `getDynamicStyles` (preserving explicit `borderCustomColor` overrides), and
 * guards `doesUserHaveGoldBadge` behind `gold_badge_enabled`.
 * Constraint: Purely client-side cosmetic effect; opt-in (`default = false`).
 */
@Suppress("unused")
val locketGoldRingPatch = patch(
    name = "Locket Gold ring & badge",
    description = "Shows the client-side Locket Gold avatar ring and Gold heart badge locally. [Toggle in Settings: Restart (separate ring & badge switches)]",
    default = false,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markGoldRingApplied")
        markPatchAppliedInMainApplication("markGoldBadgeApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.ForceGoldAvatarRing(
                configKey = "withBorderInGold",
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "doesUserHaveGoldBadge",
                configKey = "gold_badge_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_TRUE,
            ),
        )
    }
}
