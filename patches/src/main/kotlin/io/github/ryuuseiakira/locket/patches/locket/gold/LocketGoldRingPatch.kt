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
 * Displays Locket's client-side Gold `#FFB800` avatar ring and self-only Gold heart badge
 * (`ic_gold_heart`) locally on the device, with independent toggles in Locket Patches settings.
 *
 * Attachment: `assets/index.android.bundle` (`AvatarV2`'s `getDynamicStyles` and
 * `CurrentUserProvider`'s `useMemo` factory) and `MainApplication.onCreate`.
 * Mechanism: Injects a runtime check on `withBorderInGold` before the `DEFAULT_BORDER_COLOR` vs
 * `YELLOW` branch in `getDynamicStyles` (preserving explicit `borderCustomColor` overrides), and
 * clones `currentUser` with `badge = "locket_gold"` in `CurrentUserProvider` when
 * `gold_badge_enabled` is active so only the signed-in user's own Lockets & profile show the
 * Gold heart badge while friends retain their real badge status.
 * Constraint: Purely client-side cosmetic effect; enabled at patch time (`default = true`), with
 * the Gold heart badge switch defaulting OFF in Locket Patches Settings.
 */
@Suppress("unused")
val locketGoldRingPatch = patch(
    name = "Locket Gold ring & badge",
    description = "Shows the client-side Locket Gold avatar ring and self-only Gold heart badge locally. [Toggle in Settings: Restart (badge defaults OFF)]",
    default = true,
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
            HermesHbc96.Mutation.ForceSelfGoldBadge(
                configKey = "gold_badge_enabled",
            ),
        )
    }
}
