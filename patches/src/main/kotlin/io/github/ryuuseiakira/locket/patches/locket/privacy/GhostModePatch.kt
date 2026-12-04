// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/privacy/GhostModePatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Ghost mode patch

package io.github.ryuuseiakira.locket.patches.locket.privacy

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_FEED_PRIVACY
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

/**
 * Prevents Locket's History reducer (`historyStateReducerV2`) from marking viewed moments as seen.
 *
 * Attachment: `assets/index.android.bundle` (`androidMarkMomentAsViewed`) and `MainApplication.onCreate`.
 * Mechanism: Guards `androidMarkMomentAsViewed` via `GuardWithRNFBConfig` returning `false` when
 * Ghost mode is enabled, or falling through to stock behavior when off/paused.
 * Constraint: Enabled at patch time (`default = true`); toggle defaults OFF in Locket Patches Settings.
 */
@Suppress("unused")
val ghostModePatch = patch(
    name = "Ghost mode",
    description = "Prevents Locket from marking viewed History moments as seen. [Toggle in Settings: Restart (defaults OFF)]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_FEED_PRIVACY)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markGhostModeApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidMarkMomentAsViewed",
                configKey = "android_mark_moment_as_viewed",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
            ),
        )
    }
}
