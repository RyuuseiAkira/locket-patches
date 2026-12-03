// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/ExtensionHooks.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Patches extension DEX hook helpers

package io.github.ryuuseiakira.locket.patches.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.returnEarly
import com.android.tools.smali.dexlib2.AccessFlags

internal const val LOCKET_PATCHES_SETTINGS_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketPatchesSettings;"
internal const val LOCKET_PATCHES_ENTRY_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketPatchesEntry;"
internal const val LOCKET_PATCHES_RUNTIME_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketPatchesRuntime;"

internal val mainApplicationOnCreateFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/MainApplication;",
    name = "onCreate",
    parameters = emptyList(),
    returnType = "V",
)

internal val mainActivityOnResumeFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/MainActivity;",
    name = "onResume",
    parameters = emptyList(),
    returnType = "V",
)

internal val mainActivityOnNewIntentFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/MainActivity;",
    name = "onNewIntent",
    parameters = listOf("Landroid/content/Intent;"),
    returnType = "V",
)

internal val rnfbConfigGetConstantsFingerprint = Fingerprint(
    definingClass = "Lio/invertase/firebase/config/ReactNativeFirebaseConfigModule;",
    name = "getConstants",
    parameters = emptyList(),
    returnType = "Ljava/util/Map;",
)

internal fun MutableMethod.localRegisterCount(): Int {
    val impl = implementation ?: return 0
    val thisSlot = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    val paramWords = parameterTypes.sumOf { p ->
        val s = p.toString()
        if (s == "J" || s == "D") 2 else 1
    }
    return (impl.registerCount - thisSlot - paramWords).coerceAtLeast(0)
}

internal fun markPatchAppliedInMainApplication(markMethodName: String) {
    mainApplicationOnCreateFingerprint.method.addInstructions(
        1,
        "invoke-static {}, $LOCKET_PATCHES_SETTINGS_CLASS->$markMethodName()V",
    )
}

/**
 * Guards a void Dalvik method behind `LocketPatchesSettings.<conditionMethodName>()` when a
 * spare local register `v0` is available, falling back to unconditional early return otherwise.
 */
internal fun MutableMethod.guardVoidEarly(conditionMethodName: String) {
    if (localRegisterCount() < 1) {
        returnEarly()
        return
    }
    addInstructions(
        0,
        """
            invoke-static {}, $LOCKET_PATCHES_SETTINGS_CLASS->$conditionMethodName()Z
            move-result v0
            if-eqz v0, :cond_allow
            return-void
            :cond_allow
        """.trimIndent(),
    )
}
