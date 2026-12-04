// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ads/RemoveAdsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Remove ads patch

package io.github.ryuuseiakira.locket.patches.locket.ads

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.guardVoidEarly
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

private val nimbusAdsInitializeFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/Ads/NimbusAdsModule;",
    name = "initialize",
    parameters = emptyList(),
    returnType = "V",
)

/**
 * Disables History feed ads, ad impression/reporting flags, client-side ad eligibility, and
 * native Nimbus Ad SDK startup initialization.
 *
 * Attachment: `assets/index.android.bundle` (`androidHistoryAdsEnabled`,
 * `androidHistoryAdsReportingEnabled`, `isUserEligibleForAds`) and `NimbusAdsModule.initialize`
 * in DEX.
 * Mechanism: Guards `androidHistoryAdsEnabled` and `isUserEligibleForAds` behind `LocketPatchesRuntime`,
 * disables `androidHistoryAdsReportingEnabled`, and gates `NimbusAdsModule.initialize()V` via
 * `LocketPatchesSettings.shouldBlockAds()`.
 * Constraint: Native module hook preserves React module registration while preventing Nimbus SDK initialization.
 */
@Suppress("unused")
val removeAdsPatch = patch(
    name = "Remove ads",
    description = "Disables history feed ads, ad reporting, client-side ad eligibility gates, and Nimbus ad SDK startup. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markRemoveAdsApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidHistoryAdsEnabled",
                configKey = "android_history_ads_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidHistoryAdsReportingEnabled",
                configKey = "android_history_ads_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "isUserEligibleForAds",
                configKey = "android_history_ads_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
                requiredStrings = listOf("historyAdsEarliestLegalNoticeDate"),
            ),
        )

        nimbusAdsInitializeFingerprint.method.guardVoidEarly("shouldBlockAds")
    }
}
