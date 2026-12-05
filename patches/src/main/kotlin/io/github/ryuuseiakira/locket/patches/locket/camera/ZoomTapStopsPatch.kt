// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/ZoomTapStopsPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Locket Widget Extended zoom tap stops + DEX range clamp patch

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import com.android.tools.smali.dexlib2.Opcode
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.LOCKET_PATCHES_SETTINGS_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.localRegisterCount
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

private val cameraControllerSetZoomFingerprint = Fingerprint(
    name = "setZoom",
    parameters = listOf("D"),
    returnType = "Lcom/margelo/nitro/core/Promise;",
    filters = listOf(opcode(Opcode.NEW_INSTANCE)),
)

/**
 * Attachment: `getNextZoomValue(neutralZoom, currentZoom, minZoom)` in HBC v96 and
 * `HybridCameraControllerSpec` subclass `setZoom(D)Promise` in DEX (`classes4.dex`).
 * Mechanism: Relocates `getNextZoomValue` to cycle `minZoom (<1 only) -> 1x -> 2x -> 3x -> (4x|5x) -> wrap`
 * up to `ZOOM_TAP_MAX`, while clamping `setZoom(D)` to `[this.getMinZoom(), this.getMaxZoom()]`
 * so tapping a higher stop on a lower-maxZoom lens never rejects with "`zoom` is out of range!".
 * Constraint: Toggleable via `Locket Patches` Settings (Restart for JS stops; Live for DEX clamp).
 */
@Suppress("unused")
val zoomTapStopsPatch = patch(
    name = "Extended zoom tap stops",
    description = "Cycles the camera zoom pill through 0.5x / 1x / 2x / 3x / 5x and safely clamps zoom to each lens's hardware range. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val maxZoomStop by intOption(
        key = "maxZoomStop",
        default = 3,
        title = "Highest zoom tap stop",
        description = "Highest zoom multiplier reached when tapping the zoom pill (2-5x; customizable in Locket Patches settings).",
        required = false,
    ) { value -> value in 2..5 }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.ZOOM_TAP_STOPS)

        val resolvedMax = (maxZoomStop ?: 3).coerceIn(2, 5)
        applyPatchDefaultInMainApplication(PatchOptionId.ZOOM_TAP_MAX, resolvedMax.toString())

        // 1. DEX safety clamp on HybridCameraController.setZoom(D) -> clamp p1..p2 to [minZoom, maxZoom].
        val setZoomMethod = cameraControllerSetZoomFingerprint.method
        val controllerClass = cameraControllerSetZoomFingerprint.classDef.type
        if (setZoomMethod.localRegisterCount() < 3) {
            throw PatchException(
                "$controllerClass->setZoom(D) requires >= 3 local registers for double range clamp " +
                    "(found ${setZoomMethod.localRegisterCount()}).",
            )
        }
        setZoomMethod.addInstructions(
            0,
            """
                const-string v2, "${PatchFeatureId.ZOOM_TAP_STOPS}"
                invoke-static {v2}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
                move-result v2
                if-eqz v2, :cond_stock_zoom
                invoke-virtual/range {p0 .. p0}, $controllerClass->getMinZoom()D
                move-result-wide v0
                cmpg-double v2, p1, v0
                if-gez v2, :cond_check_max_zoom
                move-wide/16 p1, v0
                goto :cond_stock_zoom
                :cond_check_max_zoom
                invoke-virtual/range {p0 .. p0}, $controllerClass->getMaxZoom()D
                move-result-wide v0
                cmpl-double v2, p1, v0
                if-lez v2, :cond_stock_zoom
                move-wide/16 p1, v0
                :cond_stock_zoom
            """.trimIndent(),
        )

        // 2. Hermes getNextZoomValue stop ladder.
        queueBundleMutations(
            "Extended zoom tap stops",
            HermesMutation.ZoomTapStops(
                configKey = "neutralZoom",
                maxZoomStop = resolvedMax,
                maxZoomValueKey = "maxZoom",
            ),
        )
    }
}
