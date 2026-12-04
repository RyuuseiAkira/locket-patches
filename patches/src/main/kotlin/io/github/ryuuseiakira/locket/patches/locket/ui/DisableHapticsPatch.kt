// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/DisableHapticsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Disable haptic feedback patch

package io.github.ryuuseiakira.locket.patches.locket.ui

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_GOLD_APPEARANCE
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.markPatchAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle

/**
 * Disables vibration and haptic feedback across Locket's camera, tabs, reactions, and buttons.
 *
 * Attachment: `assets/index.android.bundle` (`androidHapticsEnabled`) and `MainApplication.onCreate`.
 * Mechanism: Guards `androidHapticsEnabled` via `GuardWithRNFBConfig` returning `false` when
 * enabled, or falling through to stock haptic behavior when off/paused.
 * Constraint: Enabled at patch time (`default = true`); toggle defaults OFF in Locket Patches Settings.
 */
@Suppress("unused")
val disableHapticsPatch = patch(
    name = "Disable haptic feedback",
    description = "Disables vibration and haptic feedback across camera, tabs, and buttons. [Toggle in Settings: Restart (defaults OFF)]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markDisableHapticsApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidHapticsEnabled",
                configKey = "android_haptics_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_FALSE,
            ),
        )
    }
}
