// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/MusicCaptionSpooferPatch.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Now Playing Music Caption Spoofer & Custom Song Studio
//
// Upstream concept & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (MusicCaptionOverlayWritePath NowPlayingButton spoof concept)

package io.github.ryuuseiakira.locket.patches.locket.camera

import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.stringOption
import app.morphe.patches.all.misc.fix.spoofsignature.spoofSignaturePatch
import io.github.ryuuseiakira.locket.patches.locket.settings.locketSettingsMenuPatch
import io.github.ryuuseiakira.locket.patches.shared.Constants.CATEGORY_CAPTIONS
import io.github.ryuuseiakira.locket.patches.shared.Constants.COMPATIBILITY_LOCKET
import io.github.ryuuseiakira.locket.patches.shared.PatchFeatureId
import io.github.ryuuseiakira.locket.patches.shared.PatchOptionId
import io.github.ryuuseiakira.locket.patches.shared.applyPatchDefaultInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.markFeatureAppliedInMainApplication
import io.github.ryuuseiakira.locket.patches.shared.queueBundleMutations

private val ALLOWED_MUSIC_PROVIDERS = setOf("spotify", "apple_music", "youtube_music")

/**
 * Attachment: `MusicCaptionOverlayWritePath` -> `NowPlayingButton.onPress` closure in HBC v96.
 * Mechanism: When enabled and a spoofed track is saved in Akira Patches Settings, tapping "Now
 * Playing" injects the configured JSON payload directly into Locket's real `setMusicCaptionData`
 * closure without requiring Spotify or Apple Music login.
 * Constraint: Restart required after changing the spoofed track or provider; falls back cleanly
 * to stock Now Playing when no custom track title is set.
 */
@Suppress("unused")
val musicCaptionSpooferPatch = patch(
    name = "Now Playing Music spoofer",
    description = "Spoofs Locket's native Now Playing caption card with any custom song title, artist, album art URL, and Spotify / Apple Music / YouTube Music badge via Akira Patches Settings. [Toggle in Settings: Restart]",
    default = true,
) {
    compatibleWith(COMPATIBILITY_LOCKET)
    category(CATEGORY_CAPTIONS)

    dependsOn(spoofSignaturePatch, locketSettingsMenuPatch, unlockOverlaysPatch)

    val musicSpoofProvider by stringOption(
        key = "musicSpoofProvider",
        default = "spotify",
        values = mapOf(
            "Spotify (Default)" to "spotify",
            "Apple Music" to "apple_music",
            "YouTube Music" to "youtube_music",
        ),
        title = "Spoofed music platform",
        description = "Default streaming service badge shown in spoofed Now Playing music cards.",
        required = false,
    ) { value -> value == null || value in ALLOWED_MUSIC_PROVIDERS }

    execute {
        markFeatureAppliedInMainApplication(PatchFeatureId.MUSIC_CAPTION_SPOOFER)

        val resolvedProvider = (musicSpoofProvider ?: "spotify")
            .takeIf { it in ALLOWED_MUSIC_PROVIDERS } ?: "spotify"
        applyPatchDefaultInMainApplication(PatchOptionId.MUSIC_SPOOF_PROVIDER, resolvedProvider)

        queueBundleMutations(
            "Now Playing Music spoofer",
            HermesMutation.SpoofMusicCaption(
                configKey = "musicCaptionData",
                payloadValueKey = "musicCaptionOverlayProps",
            ),
        )
    }
}
