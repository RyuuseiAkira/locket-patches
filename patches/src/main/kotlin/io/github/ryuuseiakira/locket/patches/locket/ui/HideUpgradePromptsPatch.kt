// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/HideUpgradePromptsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Hide upgrade and invite prompts patch

package io.github.ryuuseiakira.locket.patches.locket.ui

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

/**
 * Hides client-side subscription upsell buttons, feature discovery popups, settings upsells, and
 * rewarded referral banners/popups.
 *
 * Attachment: `assets/index.android.bundle` (`androidSubscribeGoldButtonEnabled`,
 * `getFeatureDiscoveryPopupConfig`, `settingsUpsellFeatures`, `rewardedReferralsConfig`,
 * `linkReferralsEnabled`, and `isEligibleForRewardedReferralsPopup`).
 * Mechanism: Sets prompt/gate flags to `false` or `null` and `settingsUpsellFeatures` to `{}` so
 * callers take their built-in empty/disabled branches without null-dereference errors, with
 * `androidSubscribeGoldButtonEnabled` guarded by `LocketPatchesRuntime`.
 * Constraint: Toggleable in Locket Patches Settings for users who want to restore Settings Gold
 * management or referral UI.
 */
@Suppress("unused")
val hideUpgradePromptsPatch = patch(
    name = "Hide upgrade and invite prompts",
    description = "Hides Gold subscription banners, feature discovery popups, settings upsells, and rewarded referral prompts. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markHideUpsellsApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidSubscribeGoldButtonEnabled",
                configKey = "android_subscribe_gold_button_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "getFeatureDiscoveryPopupConfig",
                configKey = "android_subscribe_gold_button_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_NULL,
                requiredStrings = listOf("feature_discovery_popup_config"),
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "settingsUpsellFeatures",
                configKey = "android_subscribe_gold_button_enabled",
                stubReturnOpcode = HermesHbc96.OP_NEW_OBJECT,
                requiredStrings = listOf("android_upsell_features"),
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "rewardedReferralsConfig",
                configKey = "android_subscribe_gold_button_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_NULL,
                requiredStrings = listOf("rewarded_referrals_popup_config"),
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "linkReferralsEnabled",
                configKey = "android_subscribe_gold_button_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
                requiredStrings = listOf("rewardedReferralsConfig", "gold"),
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "isEligibleForRewardedReferralsPopup",
                configKey = "android_subscribe_gold_button_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
                requiredStrings = listOf("linkReferralsEnabled", "isPaidGoldSubscriber"),
            ),
        )
    }
}
