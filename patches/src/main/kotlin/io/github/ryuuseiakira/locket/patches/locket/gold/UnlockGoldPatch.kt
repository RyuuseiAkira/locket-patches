// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/gold/UnlockGoldPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Unlock Gold patch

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
 * Enables client-side Locket Gold gates by rewriting `androidGoldSubscriptionOverride` to read the
 * live toggle published via `LocketPatchesRuntime` (falling through to stock behavior if paused or off).
 *
 * Attachment: `assets/index.android.bundle` (`androidGoldSubscriptionOverride` helper) and
 * `MainApplication.onCreate`.
 * Mechanism: Relocates `androidGoldSubscriptionOverride` with a `GuardWithRNFBConfig` prefix
 * checking `nativeModuleProxy.RNFBConfigModule.android_gold_subscription_override`, plus
 * `spoofSignaturePatch` so Firebase Auth, Remote Config, and App Check accept re-signed APKs.
 * Constraint: Server-side entitlement validation and Play billing receipts remain server-enforced.
 */
@Suppress("unused")
val unlockGoldPatch = patch(
    name = "Unlock Gold",
    description = "Unlocks client-side Locket Gold features, preserves custom Gold app icons/widget frames/camera themes across launches, and unlocks the seasonal Year of the Horse app icon. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markUnlockGoldApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidGoldSubscriptionOverride",
                configKey = "android_gold_subscription_override",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_TRUE,
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "GoldSubscriptionWatcher",
                configKey = "android_gold_subscription_override",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_NULL,
            ),
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidYearOfTheHorseIconEnabled",
                configKey = "android_gold_subscription_override",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_TRUE,
            ),
        )
    }
}
