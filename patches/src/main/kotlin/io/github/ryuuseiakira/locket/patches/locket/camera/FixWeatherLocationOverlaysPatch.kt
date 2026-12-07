// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/FixWeatherLocationOverlaysPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Restore Weather & Location overlays broken by Play Integrity / App Check
//
// Upstream inspiration & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (ReactNativeFirebaseFunctionsModule fallback & reCAPTCHA guard concept)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.patch
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAPTIONS
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcOpcodes
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.installOverlayFallbackCallableHook
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

/**
 * Attachment:
 * - `ReactNativeFirebaseFunctionsModule.httpsCallable` & `httpsCallableFromUrl` (native DEX hook).
 * - `androidLocationCaptionRecaptchaEnabled` inside Hermes HBC v96.
 * Mechanism:
 * On re-signed APKs, Play Integrity / Firebase App Check rejects `getMomentOverlayData` requests,
 * leaving the Weather caption stuck at `--` and breaking Location search. Intercepts
 * `getMomentOverlayData` (`weather`, `search_locations`, `location_by_id`) via
 * `LocketOverlayFallback.tryHandleCallable(String, Object, Object)Z` and resolves live weather via
 * a keyless failover cascade (Open-Meteo -> MET Norway -> wttr.in with stale-while-revalidate) and
 * places via OpenStreetMap (Photon -> Nominatim), while guarding `androidLocationCaptionRecaptchaEnabled`
 * to return `false`.
 * Constraint: Requires `>= 3` local registers on `httpsCallable` / `httpsCallableFromUrl`; live
 * toggleable in Locket Patches Settings (default ON).
 */
@Suppress("unused")
val fixWeatherLocationOverlaysPatch = patch(
    name = "Fix Weather & Location overlays",
    description = "Restores live Weather (Open-Meteo / MET Norway / wttr.in failover with instant cache) and Location search (OpenStreetMap Photon / Nominatim) overlays broken by App Check on re-signed APKs. [Toggle in Settings: Live]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAPTIONS)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch)

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.FIX_WEATHER_LOCATION_OVERLAYS)

        installOverlayFallbackCallableHook()

        queueBundleMutations(
            "Fix Weather & Location overlays",
            HermesMutation.GuardWithRNFBConfig(
                functionName = "androidLocationCaptionRecaptchaEnabled",
                configKey = "android_location_caption_recaptcha_enabled",
                stubReturnOpcode = HbcOpcodes.OP_LOAD_CONST_FALSE,
            ),
        )
    }
}
