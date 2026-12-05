// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/CameraGridOverlayPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Camera composition grid overlay patch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_GRID_DRAWABLE_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.smaliRegisterName

private const val PREVIEW_VIEW_MANAGER_CLASS =
    "Lcom/margelo/nitro/camera/views/HybridPreviewViewManager;"
private const val ANDROID_VIEW_TYPE = "Landroid/view/View;"

/**
 * Attachment: `HybridPreviewViewManager.createViewInstance(...)View` and
 * `HybridPreviewViewManager.onDropViewInstance(View)V` (`classes4.dex`).
 * Mechanism: Attaches `LocketGridDrawable` to `PreviewView.getOverlay()` so the composition guide
 * survives CameraX `removeAllViews()` re-inits, consumes zero touches, and never appears in
 * captured photos or `PixelCopy` / `getBitmap()` snapshots.
 * Constraint: Detaches cleanly on `onDropViewInstance`; live toggleable via `Locket Patches` Settings.
 */
@Suppress("unused")
val cameraGridOverlayPatch = patch(
    name = "Camera grid overlay",
    description = "Draws a live composition grid (Rule of Thirds, 4x4, Golden Ratio, or Crosshair) over the camera preview without appearing in captured photos. [Toggle in Settings: Live, default OFF]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val gridStyle by stringOption(
        key = "gridStyle",
        default = "thirds",
        values = mapOf(
            "Rule of thirds (3x3)" to "thirds",
            "4x4 grid" to "grid4",
            "Golden ratio (phi)" to "golden",
            "Center crosshair" to "crosshair",
        ),
        title = "Default grid layout",
        description = "Composition guide style drawn over the live camera preview (can be changed live in Locket Patches settings).",
        required = false,
    ) { value -> value in setOf("thirds", "grid4", "golden", "crosshair") }

    val gridOpacityPct by intOption(
        key = "gridOpacityPct",
        default = 40,
        title = "Default grid opacity (%)",
        description = "Initial grid line opacity over the camera preview (15-90%, live customizable in settings).",
        required = false,
    ) { value -> value in 15..90 }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.CAMERA_GRID_OVERLAY)

        val resolvedStyle = (gridStyle ?: "thirds").takeIf {
            it in setOf("thirds", "grid4", "golden", "crosshair")
        } ?: "thirds"
        val resolvedOpacity = (gridOpacityPct ?: 40).coerceIn(15, 90)
        applyPatchDefaultInMainApplication(PatchOptionId.GRID_STYLE, resolvedStyle)
        applyPatchDefaultInMainApplication(PatchOptionId.GRID_OPACITY_PCT, resolvedOpacity.toString())

        val managerClass = mutableClassDefBy(PREVIEW_VIEW_MANAGER_CLASS)

        val createMethod = managerClass.methods.firstOrNull { method ->
            method.name == "createViewInstance" &&
                method.returnType == ANDROID_VIEW_TYPE &&
                method.parameterTypes.size == 1 &&
                method.implementation != null
        } ?: throw PatchException(
            "Could not locate createViewInstance(...)View on $PREVIEW_VIEW_MANAGER_CLASS.",
        )

        val returnIndices = createMethod.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_OBJECT }
            .map { it.index }
            .reversed()
        if (returnIndices.isEmpty()) {
            throw PatchException("Expected return-object in $PREVIEW_VIEW_MANAGER_CLASS->createViewInstance.")
        }
        for (retIdx in returnIndices) {
            val reg = (createMethod.instructions[retIdx] as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("Unable to inspect return register in createViewInstance.")
            val regName = createMethod.smaliRegisterName(reg)
            createMethod.addInstructions(
                retIdx,
                "invoke-static {$regName}, $LOCKET_GRID_DRAWABLE_CLASS->attach($ANDROID_VIEW_TYPE)V",
            )
        }

        // Reverse path: detach grid overlay and layout listener when RN drops the PreviewView.
        val dropMethod = managerClass.methods.firstOrNull { method ->
            method.name == "onDropViewInstance" &&
                method.returnType == "V" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0].toString() == ANDROID_VIEW_TYPE &&
                method.implementation != null
        } ?: throw PatchException(
            "Could not locate onDropViewInstance(View)V on $PREVIEW_VIEW_MANAGER_CLASS.",
        )
        dropMethod.addInstructions(
            0,
            "invoke-static {p1}, $LOCKET_GRID_DRAWABLE_CLASS->detach($ANDROID_VIEW_TYPE)V",
        )
    }
}
