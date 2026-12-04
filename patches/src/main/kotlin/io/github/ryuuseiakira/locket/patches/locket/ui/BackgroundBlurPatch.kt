// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/BackgroundBlurPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Frosted background blur patch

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
 * Enables Locket's frosted glass background blur across navigation bars, reply bars, conversations,
 * and modal sheets on Android.
 *
 * Attachment: `assets/index.android.bundle` (`androidBackgroundBlurEnabled`) and `MainApplication.onCreate`.
 * Mechanism: Guards `androidBackgroundBlurEnabled` via `GuardWithRNFBConfig` returning `true` when
 * enabled, or falling through to stock Remote Config when off/paused.
 * Constraint: Opt-in (`default = false`) as GPU blur surfaces can add rendering overhead on older devices.
 */
@Suppress("unused")
val backgroundBlurPatch = patch(
    name = "Frosted background blur",
    description = "Enables Locket's frosted glass background blur across navigation bars, reply bars, and sheets. [Toggle in Settings: Restart]",
    default = false,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markPatchAppliedInMainApplication("markBackgroundBlurApplied")

        patchLocketBundle(
            HermesHbc96.Mutation.GuardWithRNFBConfig(
                functionName = "androidBackgroundBlurEnabled",
                configKey = "android_background_blur_enabled",
                stubReturnOpcode = HermesHbc96.OP_LOAD_CONST_TRUE,
            ),
        )
    }
}
