// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/settings/LocketSettingsMenuPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget in-app Settings UI patch

package io.github.ryuuseiakira.locket.patches.locket.settings

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_SETTINGS
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.HermesHbc96
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_PATCHES_ENTRY_CLASS
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_PATCHES_RUNTIME_CLASS
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_PATCHES_SETTINGS_CLASS
import io.github.ryuuseiakira.locket.patches.shared.indexAfterSuperCall
import io.github.ryuuseiakira.locket.patches.shared.mainActivityOnNewIntentFingerprint
import io.github.ryuuseiakira.locket.patches.shared.mainActivityOnResumeFingerprint
import io.github.ryuuseiakira.locket.patches.shared.mainApplicationOnCreateFingerprint
import io.github.ryuuseiakira.locket.patches.shared.patchLocketBundle
import io.github.ryuuseiakira.locket.patches.shared.rnfbConfigGetConstantsFingerprint

/**
 * Adds a "Locket Patches" entry to Locket's Support settings sheet (`AccountManagementSheet`)
 * that opens a native Android settings dialog to toggle runtime patches without repatching.
 *
 * Attachment: `MainApplication.onCreate`, `MainActivity.onResume` / `onNewIntent`,
 * `ReactNativeFirebaseConfigModule.getConstants()`, and `AccountManagementSheet` in HBC v96.
 * Mechanism: Exposes the Support beta section, injects a sibling `"Locket Patches"` cell calling
 * `Linking.openURL("com.locket.locket://x/extras")`, intercepts that URI natively before React
 * Native handles it, and publishes live toggle flags into `RNFBConfigModule` constants.
 * Constraint: Shares `extensions/extension.mpe` across toggleable patches; requires `spoofSignaturePatch`.
 */
@Suppress("unused")
val locketSettingsMenuPatch = patch(
    name = "Settings menu",
    description = "Adds a Locket-styled 'Locket Patches' bottom sheet inside Locket's Support settings to toggle patches live or on restart, plus a master Pause all patches switch.",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_SETTINGS)

    dependsOn(spoofSignaturePatch)

    extendWith("extensions/extension.mpe")

    execute {
        val onCreateMethod = mainApplicationOnCreateFingerprint.method
        onCreateMethod.addInstructions(
            onCreateMethod.indexAfterSuperCall("onCreate"),
            "invoke-static {p0}, $LOCKET_PATCHES_SETTINGS_CLASS->init(Landroid/content/Context;)V",
        )

        val onResumeMethod = mainActivityOnResumeFingerprint.method
        onResumeMethod.addInstructions(
            onResumeMethod.indexAfterSuperCall("onResume"),
            "invoke-static {p0}, $LOCKET_PATCHES_ENTRY_CLASS->install(Landroid/app/Activity;)V",
        )

        mainActivityOnNewIntentFingerprint.method.addInstructions(
            0,
            "invoke-static {p0, p1}, $LOCKET_PATCHES_ENTRY_CLASS->handleIntent(Landroid/app/Activity;Landroid/content/Intent;)V",
        )

        val getConstantsMethod = rnfbConfigGetConstantsFingerprint.method
        val returnIndex = getConstantsMethod.instructions.indexOfLast {
            it.opcode == Opcode.RETURN_OBJECT
        }
        if (returnIndex < 0) {
            throw PatchException("Expected return-object in ReactNativeFirebaseConfigModule.getConstants().")
        }
        val returnReg = (getConstantsMethod.instructions[returnIndex] as? OneRegisterInstruction)?.registerA
            ?: throw PatchException("Unable to inspect return register in ReactNativeFirebaseConfigModule.getConstants().")
        val regName = if (getConstantsMethod.implementation?.registerCount?.let { returnReg == it - 1 } == true) {
            "p0"
        } else {
            "v$returnReg"
        }
        getConstantsMethod.addInstructions(
            returnIndex,
            "invoke-static {$regName}, $LOCKET_PATCHES_RUNTIME_CLASS->addConfigConstants(Ljava/util/Map;)V",
        )

        patchLocketBundle(
            HermesHbc96.Mutation.RemoteConfigReturnConst(
                functionName = "betaFeaturesEnabled",
                getterMethodName = "getBoolean",
                configKey = "beta_features_enabled",
                returnOpcode = HermesHbc96.OP_LOAD_CONST_TRUE,
            ),
            HermesHbc96.Mutation.InjectSettingsRowInAccountManagementSheet(),
        )
    }
}
