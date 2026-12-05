// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/SelfieScreenFlashPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget selfie screen-flash peak brightness & tone patch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

internal val VALID_SELFIE_FLASH_TONES = setOf("white", "warm", "rose", "gold")

/**
 * Attachment:
 * - HBC (`HomeFauxFlash` `fn#54282` + `Home` flash triggers `fn#52301` / `fn#52304`): replaces
 *   `styles.fauxFlash.backgroundColor` with the configured tone hex string and emits
 *   `locket:flash:1` / `locket:flash:0` around front-camera faux-flash capture.
 * - Extension (`LocketScreenFlash` + `LocketLifecycle` + `LocketGridDrawable.detach`): boosts
 *   window `screenBrightness` to `1.0f` during capture with guaranteed restore on `:0`,
 *   `onActivityPaused`, preview detach, and a 2.5 s watchdog timer.
 * Constraint: Peak brightness boost toggles live; tone tint reads the startup `RNFBConfigModule` snapshot.
 */
@Suppress("unused")
val selfieScreenFlashPatch = patch(
    name = "Selfie screen-flash boost",
    description = "Boosts display brightness to 100% during front-camera flash (with guaranteed restore) and lets you customize the softbox flash color tone. [Toggle in Settings: Live (peak brightness) / Restart (tone)]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val defaultTone by stringOption(
        key = "defaultTone",
        default = "white",
        values = mapOf(
            "Pure white (#FFFFFF)" to "white",
            "Warm softbox (#FFF3DC)" to "warm",
            "Rose tint (#FFE6EE)" to "rose",
            "Golden hour (#FFE0B2)" to "gold",
        ),
        title = "Default screen-flash color tone",
        description = "Softbox tint applied to Locket's front-camera screen flash.",
        required = true,
    ) { value -> value in VALID_SELFIE_FLASH_TONES }

    val peakBrightness by booleanOption(
        key = "peakBrightness",
        default = true,
        title = "Boost screen brightness to 100%",
        description = "Temporarily sets window screenBrightness to 1.0 during front-camera faux flash and restores immediately afterward.",
        required = false,
    )

    execute {
        val resolvedTone = defaultTone ?: "white"
        if (resolvedTone !in VALID_SELFIE_FLASH_TONES) {
            throw PatchException("defaultTone must be one of $VALID_SELFIE_FLASH_TONES (got '$resolvedTone').")
        }
        val resolvedBoost = peakBrightness ?: true

        markFeatureAppliedInMainApplication(PatchFeatureId.SELFIE_SCREEN_FLASH)
        applyPatchDefaultInMainApplication(PatchOptionId.SELFIE_FLASH_TONE, resolvedTone)
        applyPatchDefaultInMainApplication(PatchOptionId.SELFIE_FLASH_PEAK_BRIGHTNESS, resolvedBoost.toString())

        queueBundleMutations(
            "Selfie screen-flash boost",
            HermesMutation.SelfieScreenFlash(
                configKey = "HomeFauxFlash",
                toneValueKey = "fauxFlash",
            ),
        )
    }
}
