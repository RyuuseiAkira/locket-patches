// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/HighRefreshRatePatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget High Refresh Rate (120Hz / Max Display Mode) patch
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (Display.Mode preferredDisplayModeId / refresh rate unlock concept)

package io.github.ryuuseiakira.locket.patches.locket.ui

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_GOLD_APPEARANCE
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication

internal val ALLOWED_HIGH_REFRESH_RATE_MODES = setOf("max", "120", "90", "system")

/**
 * Attachment: `LocketLifecycle.onActivityResumed` -> `LocketDisplayRefresh.applyTo(Activity)`.
 * Mechanism: Selects the matching physical-resolution `Display.Mode` (`preferredDisplayModeId` +
 * `preferredRefreshRate`) so Android OEM skins (HyperOS, MIUI, OneUI) keep Locket rendering at
 * the requested refresh rate (max available, 120 Hz, 90 Hz, or system default) instead of
 * throttling React Native surfaces to 60 Hz.
 * Constraint: Live toggleable and mode-switchable in Locket Patches Settings (default ON, `"max"`).
 */
@Suppress("unused")
val highRefreshRatePatch = patch(
    name = "High refresh rate (120Hz)",
    description = "Locks Locket's display window to your screen's highest supported refresh rate (Max available, 120 Hz, 90 Hz, or System default) to prevent OEM 60Hz throttling. [Toggle in Settings: Live]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val refreshMode by stringOption(
        key = "refreshMode",
        default = "max",
        values = mapOf(
            "Max available (Default)" to "max",
            "120 Hz" to "120",
            "90 Hz" to "90",
            "System default" to "system",
        ),
        title = "Default target refresh rate",
        description = "Preferred display refresh rate mode requested on MainActivity (live customizable in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in ALLOWED_HIGH_REFRESH_RATE_MODES }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.HIGH_REFRESH_RATE)
        val resolvedMode = (refreshMode ?: "max")
            .takeIf { it in ALLOWED_HIGH_REFRESH_RATE_MODES } ?: "max"
        applyPatchDefaultInMainApplication(PatchOptionId.HIGH_REFRESH_RATE_MODE, resolvedMode)
    }
}
