// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/LiveCameraFiltersPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Real-time iOS & Film GPU Camera Filters patch
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (CameraX COMPATIBLE RenderEffect GPU viewfinder filters & LocketPhotoProcessor pipeline)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.booleanOption
import app.morphe.patcher.patch.intOption
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAMERA_MEDIA
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.MAIN_ACTIVITY_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PREVIEW_VIEW_MANAGER_CLASS
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.ensureCompatiblePreviewModeHooked
import io.github.ryuuseiakira.locket.patches.shared.ensureMainActivityTouchHooked
import io.github.ryuuseiakira.locket.patches.shared.ensurePhotoPipelineHooked
import io.github.ryuuseiakira.locket.patches.shared.ensurePlayerViewTextureModeHooked
import io.github.ryuuseiakira.locket.patches.shared.ensurePreviewGridDrawableHooked
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

private val ALLOWED_FILTERS = setOf(
    "none",
    "ios_vivid",
    "fuji_classic",
    "golden_hour",
    "cool_tokyo",
    "bw_noir",
    "pastel_dream",
    "kodak_90s",
    "moody_night",
    "peach_glow",
    "cpm35",
    "d_classic",
    "grd_r",
    "soft_pink",
    "cine_teal",
    "disposable",
)

private val ALLOWED_FILM_EFFECTS = setOf("off", "vignette", "grain", "analog")

/**
 * Attachment:
 * 1. CameraX `PreviewView` (`COMPATIBLE` TextureView mode) + Media3 `PlayerView` in-window `TextureView` mode.
 * 2. Idempotent `LocketGridDrawable` viewfinder overlay + `MainActivity.dispatchTouchEvent` +
 *    Hermes `ViewfinderDrawerStageSync` so the 3-ring filter quick-toggle works standalone.
 * 3. Shared `ensurePhotoPipelineHooked()` (`LocketPhotoProcessor`) on Nitro Image `saveToFile` and
 *    `expo-image-manipulator` URI/crop hooks.
 * Mechanism: Adds 15 curated real-time GPU camera filters (iOS Vivid, Fuji Classic, Golden Hour,
 * Cool Tokyo, B&W Noir, Pastel Dream, Kodak 90s, Moody Night, Peach Glow, CPM35 Film, D Classic,
 * GRD R, Soft Pink, CineTeal, Disposable 98, plus Original) rendered live on `PreviewView`'s
 * `TextureView` via Android 12+ `RenderEffect` and baked identically into captured snapshots and
 * gallery uploads.
 * Constraint: Resolves all obfuscated CameraX/Media3/ImageManipulator targets dynamically without
 * hardcoded R8 names; live toggleable in Locket Patches Settings (default OFF).
 */
@Suppress("unused")
val liveCameraFiltersPatch = patch(
    name = "Live camera filters (iOS & Film)",
    description = "Adds 15 real-time GPU viewfinder & capture filters (iOS Vivid, CPM35, D Classic, GRD R, Fuji Classic, Kodak 90s, B&W Noir, Soft Pink, CineTeal...) switchable live from the camera drawer and Locket Patches Settings. [Toggle in Settings: Live, default OFF]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAMERA_MEDIA)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    val defaultFilter by stringOption(
        key = "defaultFilter",
        default = "none",
        values = mapOf(
            "Original (Off)" to "none",
            "iOS Vivid" to "ios_vivid",
            "Fuji Classic" to "fuji_classic",
            "Golden Hour" to "golden_hour",
            "Cool Tokyo" to "cool_tokyo",
            "B&W Noir" to "bw_noir",
            "Pastel Dream" to "pastel_dream",
            "Kodak 90s" to "kodak_90s",
            "Moody Night" to "moody_night",
            "Peach Glow" to "peach_glow",
            "CPM35 Film" to "cpm35",
            "D Classic" to "d_classic",
            "GRD R" to "grd_r",
            "Soft Pink" to "soft_pink",
            "CineTeal" to "cine_teal",
            "Disposable 98" to "disposable",
        ),
        title = "Default camera filter",
        description = "Initial color filter preset applied on camera preview and photos (switchable live anytime in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in ALLOWED_FILTERS }

    val showFilterQuickButton by booleanOption(
        key = "showFilterQuickButton",
        default = true,
        title = "Show viewfinder filter button",
        description = "Adds a 3-ring filter button inside the frosted camera drawer (tap to cycle filters, hold to reset to Original).",
        required = false,
    ) { value -> value == null || value == true || value == false }

    val filterIntensityPct by intOption(
        key = "filterIntensityPct",
        default = 100,
        values = mapOf(
            "25% (Subtle)" to 25,
            "50% (Balanced)" to 50,
            "75% (Strong)" to 75,
            "100% (Full — Default)" to 100,
        ),
        title = "Default filter intensity (%)",
        description = "Blend strength of the active GPU filter on preview and photos (20-100%, live adjustable in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in 20..100 }

    val filmEffect by stringOption(
        key = "filmEffect",
        default = "off",
        values = mapOf(
            "Off (Default)" to "off",
            "Soft darkroom vignette" to "vignette",
            "35mm film grain" to "grain",
            "Full analog (Grain + Vignette)" to "analog",
        ),
        title = "Analog film grain & vignette",
        description = "Optional darkroom vignette and/or 35mm film grain applied to captured & gallery photos (live configurable in Locket Patches Settings).",
        required = false,
    ) { value -> value == null || value in ALLOWED_FILM_EFFECTS }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.LIVE_CAMERA_FILTERS)

        val resolvedFilter = (defaultFilter ?: "none").takeIf { it in ALLOWED_FILTERS } ?: "none"
        val resolvedQuick = showFilterQuickButton ?: true
        val resolvedIntensity = (filterIntensityPct ?: 100).coerceIn(20, 100)
        val resolvedFilmEffect = (filmEffect ?: "off").takeIf { it in ALLOWED_FILM_EFFECTS } ?: "off"
        applyPatchDefaultInMainApplication(PatchOptionId.CAMERA_FILTER_PRESET, resolvedFilter)
        applyPatchDefaultInMainApplication(PatchOptionId.FILTER_QUICK_TOGGLE, resolvedQuick.toString())
        applyPatchDefaultInMainApplication(PatchOptionId.CAMERA_FILTER_INTENSITY_PCT, resolvedIntensity.toString())
        applyPatchDefaultInMainApplication(PatchOptionId.CAMERA_FILM_EFFECT, resolvedFilmEffect)

        // 1. Switch PreviewView to TextureView (COMPATIBLE) mode on API 31+ for instant GPU RenderEffect,
        //    and route Media3 PlayerView to in-window TextureView so video review is never occluded.
        ensureCompatiblePreviewModeHooked()
        ensurePlayerViewTextureModeHooked()

        // 2. Attach viewfinder overlay drawer, touch interceptor, and Home captureStage sync (idempotent).
        ensurePreviewGridDrawableHooked(mutableClassDefBy(PREVIEW_VIEW_MANAGER_CLASS))
        ensureMainActivityTouchHooked(mutableClassDefBy(MAIN_ACTIVITY_CLASS))
        queueBundleMutations(
            "Live camera filters (iOS & Film)",
            HermesMutation.ViewfinderDrawerStageSync,
        )

        // 3. Hook Nitro Image saveToFile & ImageManipulator pipeline to bake filters once per photo.
        ensurePhotoPipelineHooked()
    }
}
