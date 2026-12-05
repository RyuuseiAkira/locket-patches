// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/CameraGridOverlayPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Camera composition grid & quick viewfinder toggle patch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_GRID_DRAWABLE_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.localRegisterCount
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.smaliRegisterName

private const val PREVIEW_VIEW_MANAGER_CLASS =
    "Lcom/margelo/nitro/camera/views/HybridPreviewViewManager;"
private const val MAIN_ACTIVITY_CLASS = "Lcom/locket/Locket/MainActivity;"
private const val ANDROID_VIEW_TYPE = "Landroid/view/View;"
private const val MOTION_EVENT_TYPE = "Landroid/view/MotionEvent;"

/**
 * Attachment: `HybridPreviewViewManager.createViewInstance(...)View`,
 * `HybridPreviewViewManager.onDropViewInstance(View)V`, and `MainActivity.dispatchTouchEvent(MotionEvent)Z`.
 * Mechanism: Attaches `LocketGridDrawable` to `PreviewView.getOverlay()` so the composition guide
 * and bottom-right quick-toggle button survive CameraX `removeAllViews()` re-inits, hide behind
 * post-capture/sheets, and never appear in captured photos or `PixelCopy`/`getBitmap()` snapshots.
 * `MainActivity.dispatchTouchEvent` intercepts taps/holds on the button before RNGH so toggling
 * never triggers tap-to-focus or double-tap flip.
 * Constraint: Detaches cleanly on `onDropViewInstance`; live toggleable via `Locket Patches` Settings.
 */
@Suppress("unused")
val cameraGridOverlayPatch = patch(
    name = "Camera grid overlay",
    description = "Draws a live composition grid (Rule of Thirds, 4x4, Golden Ratio, or Crosshair) and a quick toggle button on the viewfinder without appearing in captured photos. [Toggle in Settings: Live, default OFF]",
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

    val showQuickToggle by booleanOption(
        key = "showQuickToggle",
        default = true,
        title = "Show viewfinder quick toggle button",
        description = "Displays a compact grid toggle button in the bottom-right corner of the camera viewfinder (tap to toggle, hold to switch style).",
        required = false,
    )

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.CAMERA_GRID_OVERLAY)

        val resolvedStyle = (gridStyle ?: "thirds").takeIf {
            it in setOf("thirds", "grid4", "golden", "crosshair")
        } ?: "thirds"
        val resolvedOpacity = (gridOpacityPct ?: 40).coerceIn(15, 90)
        val resolvedQuickToggle = showQuickToggle ?: true
        applyPatchDefaultInMainApplication(PatchOptionId.GRID_STYLE, resolvedStyle)
        applyPatchDefaultInMainApplication(PatchOptionId.GRID_OPACITY_PCT, resolvedOpacity.toString())
        applyPatchDefaultInMainApplication(PatchOptionId.GRID_QUICK_TOGGLE, resolvedQuickToggle.toString())

        // 1. Attach & detach LocketGridDrawable on HybridPreviewViewManager.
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

        // 2. Intercept viewfinder quick-toggle button touches in MainActivity.dispatchTouchEvent
        //    before RNGestureHandlerRootView so taps never trigger tap-to-focus or double-tap flip.
        val mainActivity = mutableClassDefBy(MAIN_ACTIVITY_CLASS)
        val existingDispatch = mainActivity.methods.firstOrNull { method ->
            method.name == "dispatchTouchEvent" &&
                method.returnType == "Z" &&
                method.parameterTypes.size == 1 &&
                method.parameterTypes[0].toString() == MOTION_EVENT_TYPE &&
                method.implementation != null
        }
        if (existingDispatch != null) {
            if (existingDispatch.localRegisterCount() < 1) {
                throw PatchException("$MAIN_ACTIVITY_CLASS->dispatchTouchEvent needs >= 1 local register.")
            }
            existingDispatch.addInstructions(
                0,
                """
                    invoke-static {p0, p1}, $LOCKET_GRID_DRAWABLE_CLASS->dispatchActivityTouch(Landroid/app/Activity;$MOTION_EVENT_TYPE)Z
                    move-result v0
                    if-eqz v0, :cond_grid_touch_stock
                    const/4 v0, 0x1
                    return v0
                    :cond_grid_touch_stock
                """.trimIndent(),
            )
        } else {
            val superClass = mainActivity.superclass ?: "Landroid/app/Activity;"
            val overrideDispatch = ImmutableMethod(
                MAIN_ACTIVITY_CLASS,
                "dispatchTouchEvent",
                listOf(ImmutableMethodParameter(MOTION_EVENT_TYPE, null, null)),
                "Z",
                AccessFlags.PUBLIC.value,
                null,
                null,
                MutableMethodImplementation(3),
            ).toMutable()
            overrideDispatch.addInstructions(
                0,
                """
                    invoke-static {p0, p1}, $LOCKET_GRID_DRAWABLE_CLASS->dispatchActivityTouch(Landroid/app/Activity;$MOTION_EVENT_TYPE)Z
                    move-result v0
                    if-eqz v0, :cond_grid_touch_stock
                    const/4 v0, 0x1
                    return v0
                    :cond_grid_touch_stock
                    invoke-super {p0, p1}, $superClass->dispatchTouchEvent($MOTION_EVENT_TYPE)Z
                    move-result v0
                    return v0
                """.trimIndent(),
            )
            mainActivity.methods.add(overrideDispatch)
        }
    }
}
