// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/VietnameseCaptionPresetsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Vietnamese Gen Z Viral Caption Pack + custom gradient cards
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (Vietnamese viral gradient caption pack & custom caption presets injection concept)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations
import io.github.ryuuseiakira.locket.patches.shared.setPatchCustomPresetsInMainApplication

/**
 * Attachment: Hermes HBC v96 `overlay_items` Remote Config getter via
 * `HermesMutation.InjectVietnameseCaptionPresets` + `MainApplication.onCreate` custom preset seed.
 * Mechanism: Adds a dedicated `Trend VN` section with 12 Vietnamese Gen Z gradient caption cards
 * plus optional user-configured gradient cards managed from Locket Patches Settings via
 * `LocketPatchesRuntime` and `LocketCaptionPresets`.
 * Constraint: Restart-required toggle in Locket Patches Settings (default ON); cleanly falls back
 * to stock `overlay_items` when disabled or paused.
 */
@Suppress("unused")
val vietnameseCaptionPresetsPatch = patch(
    name = "Vietnamese viral caption pack",
    description = "Adds 12 Vietnamese Gen Z gradient caption cards (🇻🇳 Trend VN) and optional custom gradient caption cards to Locket's caption picker, customizable in Locket Patches Settings. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val customPresets by stringOption(
        key = "customPresets",
        default = "",
        title = "Custom gradient captions (optional)",
        description = "Semicolon-separated custom cards using 'emoji|Text|#fromHex|#toHex' (e.g. '🚀|Bay cao|#0F2027|#2C5364;🧋|Trà đào'). Leave blank for default Trend VN pack.",
        required = false,
    ) { value -> value == null || value.length <= 2048 }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.VIETNAMESE_CAPTION_PRESETS)

        val custom = customPresets?.trim().orEmpty()
        if (custom.isNotEmpty()) {
            setPatchCustomPresetsInMainApplication(custom)
        }

        queueBundleMutations(
            "Vietnamese viral caption pack",
            HermesMutation.InjectVietnameseCaptionPresets(
                configKey = "overlay_items",
            ),
        )
    }
}
