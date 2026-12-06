// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/ui/AppIconStudioPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / 35-icon App Icon Studio & anti-reset lock
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (ChangeIconModule anti-reset hook & 35-icon launcher picker concept)

package io.github.ryuuseiakira.locket.patches.locket.ui

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_GOLD_APPEARANCE
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_APP_ICON_MANAGER_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.localRegisterCount
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication

private val changeIconFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/Modules/ChangeIconModule;",
    name = "changeIcon",
    parameters = listOf("Ljava/lang/String;"),
    returnType = "Ljava/lang/String;",
)

/**
 * Attachment: `com.locket.Locket.Modules.ChangeIconModule.changeIcon(String)String`.
 * Mechanism: Exposes all 35 built-in `MainActivity*` launcher icon aliases inside Locket Patches
 * Settings' visual `LocketAppIconDialog` and prevents Locket's JS `ChangeAppIconSheet` from
 * silently resetting a user-locked custom icon back to `"Default"` on startup.
 * Constraint: Requires `>= 1` local register on `ChangeIconModule.changeIcon`; live toggleable
 * in Locket Patches Settings (default ON).
 */
@Suppress("unused")
val appIconStudioPatch = patch(
    name = "App icon studio (35 icons)",
    description = "Adds a visual 35-icon launcher picker (Gold, 3D Pastel, Neon, Waves, Flowers, Gems & Year of the Horse) inside Locket Patches Settings and prevents automatic icon resets. [Toggle in Settings: Live]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_GOLD_APPEARANCE)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.APP_ICON_STUDIO)

        val method = changeIconFingerprint.method
        if (method.localRegisterCount() < 1) {
            throw PatchException("ChangeIconModule.changeIcon needs >= 1 local register for anti-reset guard.")
        }
        method.addInstructions(
            0,
            """
                invoke-static/range {p1 .. p1}, $LOCKET_APP_ICON_MANAGER_CLASS->shouldBlockStockReset(Ljava/lang/String;)Z
                move-result v0
                if-eqz v0, :cond_allow_change_icon
                return-object p1
                :cond_allow_change_icon
            """.trimIndent(),
        )
    }
}
