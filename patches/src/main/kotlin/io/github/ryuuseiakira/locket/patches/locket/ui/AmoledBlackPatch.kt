// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/AmoledBlackPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget AMOLED Pure Black theme patch

package io.github.ryuuseiakira.locket.patches.locket.ui

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_GOLD_APPEARANCE
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_AMOLED_HELPER_CLASS
import io.github.ryuuseiakira.locket.patches.shared.MAIN_ACTIVITY_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.indexAfterSuperCall
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

private const val COLOR_FILL_MANAGER_CLASS = "Lcom/locket/Locket/ColorFill/ColorFillViewManager;"
private const val CHROME_RAMP_MANAGER_CLASS = "Lcom/locket/Locket/ChromeRamp/ChromeRampViewManager;"
private const val INTEGER_TYPE = "Ljava/lang/Integer;"
private const val BUNDLE_TYPE = "Landroid/os/Bundle;"

/**
 * Attachment: Hermes `Colors` module factory (`fn#30271`), `ColorFillViewManager.setColor`,
 * `ChromeRampViewManager.setColor`, and `MainActivity.onCreate(Bundle)V`.
 * Mechanism: Rewrites Locket's dark-gray JS palette tokens (`BACKGROUND`, `BACKGROUND_50`,
 * `MODAL_BACKGROUND`, `BOTTOM_SHEET_BACKGROUND`, `BOTTOM_SHEET_SURFACE`, `NAV_BAR_BACKGROUND`,
 * plus chrome gradient ramp RGB `'6, 5, 5' -> '0,0,0'`) and native `ColorFill`/`ChromeRamp`
 * integers to true `#000000` when active, while optionally flattening card/pill surfaces under
 * `AMOLED_PITCH_BLACK_CARDS`. Also tints `MainActivity`'s window background and `LocketTheme`
 * dialogs to pure OLED black.
 * Constraint: Defaults OFF in Settings (`RESTART` for JS palette, live for native views/dialogs).
 */
@Suppress("unused")
val amoledBlackPatch = patch(
    name = "AMOLED Pure Black",
    description = "Replaces Locket's dark-gray backgrounds, bottom sheets, chrome gradient ramps, and patch dialogs with true #000000 AMOLED black, with an optional pitch-black cards toggle. [Toggle in Settings: Restart, default OFF]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val pitchBlackCards by booleanOption(
        key = "pitchBlackCards",
        default = false,
        title = "Pitch-black cards & pills",
        description = "Also flatten elevated cards, inputs, and calendar cells (DARK_GRAY / DISABLED) to pure #000000 instead of subtle elevated dark gray.",
        required = false,
    )

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.AMOLED_BLACK)

        val resolvedPitchBlackCards = pitchBlackCards ?: false
        applyPatchDefaultInMainApplication(
            PatchOptionId.AMOLED_PITCH_BLACK_CARDS,
            resolvedPitchBlackCards.toString(),
        )

        // 1. Hermes Colors module rewrite (guarded via RNFBConfigModule["BOTTOM_SHEET_SURFACE"]).
        queueBundleMutations(
            "AMOLED Pure Black",
            HermesMutation.AmoledBlack(
                configKey = "BOTTOM_SHEET_SURFACE",
                pitchBlackCardsDefault = resolvedPitchBlackCards,
                pitchBlackCardsValueKey = "DARK_GRAY",
            ),
        )

        // 2. Native ColorFillViewManager & ChromeRampViewManager setColor remaps (zero extra local regs).
        for (managerType in listOf(COLOR_FILL_MANAGER_CLASS, CHROME_RAMP_MANAGER_CLASS)) {
            val managerClass = mutableClassDefBy(managerType)
            val setColorMethod = managerClass.methods.firstOrNull { method ->
                method.name == "setColor" &&
                    method.returnType == "V" &&
                    method.parameterTypes.size == 2 &&
                    method.parameterTypes[1].toString() == INTEGER_TYPE &&
                    method.implementation != null
            } ?: throw PatchException("Could not locate setColor(..., Integer)V on $managerType.")

            setColorMethod.addInstructions(
                0,
                """
                    invoke-static {p2}, $LOCKET_AMOLED_HELPER_CLASS->remapColor($INTEGER_TYPE)$INTEGER_TYPE
                    move-result-object p2
                """.trimIndent(),
            )
        }

        // 3. MainActivity.onCreate: paint window decor background pure black to prevent gray launch flash.
        val mainActivity = mutableClassDefBy(MAIN_ACTIVITY_CLASS)
        val onCreate = mainActivity.methods.firstOrNull { method ->
            method.name == "onCreate" &&
                method.returnType == "V" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0].toString() == BUNDLE_TYPE &&
                method.implementation != null
        } ?: throw PatchException("Could not locate onCreate(Bundle)V on $MAIN_ACTIVITY_CLASS.")

        onCreate.addInstructions(
            onCreate.indexAfterSuperCall("onCreate"),
            "invoke-static {p0}, $LOCKET_AMOLED_HELPER_CLASS->applyWindowTheme(Landroid/app/Activity;)V",
        )
    }
}
