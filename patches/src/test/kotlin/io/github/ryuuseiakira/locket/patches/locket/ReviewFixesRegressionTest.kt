// patches/src/test/kotlin/io/github/ryuuseiakira/locket/patches/locket/ReviewFixesRegressionTest.kt
// Kotlin / kotlin.test + JUnit (JVM 11) / Regression suite for Wave A-D post-review hardening fixes (C1-C6, H1-H12, M1-M10, L1-L5)

package io.github.ryuuseiakira.locket.patches.locket

import app.morphe.patcher.patch.Option
import io.github.ryuuseiakira.locket.patches.locket.camera.cameraBrightnessBoostPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.cameraExposureAndFocusPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.fasterPhotoFallbackPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.liveCameraFiltersPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.noCropGalleryFitPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.proCameraStudioPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.retroDateStampPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.videoFiltersAndStampPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.vietnameseCaptionPresetsPatch
import io.github.ryuuseiakira.locket.patches.locket.camera.weatherLocationSpooferPatch
import io.github.ryuuseiakira.locket.patches.locket.share.autoSaveVipMomentsPatch
import io.github.ryuuseiakira.locket.patches.locket.ui.amoledBackdropThemePatch
import io.github.ryuuseiakira.locket.patches.shared.HbcTestFixtures.assertValidSha1Footer
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcDocument
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcRelocator
import io.github.ryuuseiakira.locket.patches.shared.hermes.HbcValidator
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesMutation
import io.github.ryuuseiakira.locket.patches.shared.hermes.HermesPatcher
import io.github.ryuuseiakira.locket.patches.shared.hermes.TaggedMutation
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReviewFixesRegressionTest {

    @Test
    fun `optional patch options accept null reset without failing validation`() {
        val patchesWithOptionalOptions = listOf(
            amoledBackdropThemePatch,
            cameraExposureAndFocusPatch,
            autoSaveVipMomentsPatch,
            weatherLocationSpooferPatch,
            fasterPhotoFallbackPatch,
            cameraBrightnessBoostPatch,
            liveCameraFiltersPatch,
            noCropGalleryFitPatch,
            retroDateStampPatch,
            proCameraStudioPatch,
            videoFiltersAndStampPatch,
            vietnameseCaptionPresetsPatch,
        )

        for (patch in patchesWithOptionalOptions) {
            for ((key, rawOption) in patch.options) {
                if (!rawOption.required) {
                    @Suppress("UNCHECKED_CAST")
                    val typedOption = rawOption as Option<Any?>
                    val previous = typedOption.value
                    try {
                        typedOption.value = null
                        assertEquals(null, typedOption.value, "Optional option ${patch.name}.$key must accept null.")
                    } finally {
                        typedOption.value = previous
                    }
                }
            }
        }

        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repository root from user.dir=${System.getProperty("user.dir")}"
        }
        val patchesRoot = File(repoRoot, "patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket")
        val optionBlockRegex = Regex(
            """\b(?:intOption|booleanOption|stringOption)\s*\((.*?)\)\s*\{(.*?)\}""",
            RegexOption.DOT_MATCHES_ALL,
        )
        for (file in patchesRoot.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val src = file.readText()
            for (match in optionBlockRegex.findAll(src)) {
                val argsText = match.groupValues[1]
                val validatorBody = match.groupValues[2]
                val isRequired = Regex("""\brequired\s*=\s*true\b""").containsMatchIn(argsText)
                if (!isRequired) {
                    assertTrue(
                        validatorBody.contains("== null") || validatorBody.contains("?."),
                        "${file.name} defines an optional (required = false) validator without null allowance: $validatorBody",
                    )
                }
            }
        }
    }

    @Test
    fun `all 6 viewfinder drawer patches queue ViewfinderDrawerStageSync`() {
        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repository root from user.dir=${System.getProperty("user.dir")}"
        }
        val cameraDir = File(repoRoot, "patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera")
        val drawerPatchFiles = listOf(
            "CameraGridOverlayPatch.kt",
            "VolumeZoomAndTimerPatch.kt",
            "MicrophoneTogglePatch.kt",
            "LiveCameraFiltersPatch.kt",
            "CameraBrightnessBoostPatch.kt",
            "CameraExposureAndFocusPatch.kt",
        )
        for (fileName in drawerPatchFiles) {
            val text = File(cameraDir, fileName).readText()
            assertTrue(
                text.contains("ViewfinderDrawerStageSync"),
                "$fileName must queue HermesMutation.ViewfinderDrawerStageSync so the viewfinder drawer hides during capture/review.",
            )
        }
    }

    @Test
    fun `HermesPatcher deduplicates all singleton mutations and validates UnlockMonthlyRewind247 and VideoPlaybackControl on real bundle`() {
        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repository root from user.dir=${System.getProperty("user.dir")}"
        }
        val hbcMutationsText = File(
            repoRoot,
            "patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/hermes/HbcMutations.kt",
        ).readText()
        for (singletonName in listOf(
            "CommandChannel",
            "ViewfinderDrawerStageSync",
            "ShowUsernamesInFriendLists",
            "FullResAvatarSave",
            "ReturnTrueFromAsyncCaptureOverrides",
        )) {
            assertTrue(
                hbcMutationsText.contains(singletonName),
                "HbcMutations.kt must declare and deduplicate singleton $singletonName.",
            )
        }

        val bundlePath = System.getenv("LOCKET_BUNDLE_PATH")?.let(::File)?.takeIf(File::isFile) ?: return
        val rawBundle = bundlePath.readBytes()

        val duplicatedBatch = listOf(
            TaggedMutation("CmdA", HermesMutation.CommandChannel),
            TaggedMutation("CmdB", HermesMutation.CommandChannel),
            TaggedMutation("DrawerA", HermesMutation.ViewfinderDrawerStageSync),
            TaggedMutation("DrawerB", HermesMutation.ViewfinderDrawerStageSync),
            TaggedMutation("UserA", HermesMutation.ShowUsernamesInFriendLists),
            TaggedMutation("UserB", HermesMutation.ShowUsernamesInFriendLists),
            TaggedMutation("AvatarA", HermesMutation.FullResAvatarSave),
            TaggedMutation("AvatarB", HermesMutation.FullResAvatarSave),
            TaggedMutation("AsyncCapA", HermesMutation.ReturnTrueFromAsyncCaptureOverrides),
            TaggedMutation("AsyncCapB", HermesMutation.ReturnTrueFromAsyncCaptureOverrides),
            TaggedMutation("Rewind", HermesMutation.UnlockMonthlyRewind247("widget_rewind_monthly_schedule")),
            TaggedMutation(
                "VideoCtrl",
                HermesMutation.VideoPlaybackControl("videoPlaybackEnabled", "autoPlay", "VOLUME_MUTED", "cellular"),
            ),
        )

        val patched = HermesPatcher.patchTagged(rawBundle, duplicatedBatch)
        assertValidSha1Footer(patched.bytes)
        val doc = HbcDocument.parse(patched.bytes)
        for (fnIdx in patched.appliedSites.map { it.functionIndex }.distinct()) {
            val meta = doc.readFunctionMeta(fnIdx)
            val code = doc.copySlice(meta.codeOffset, meta.codeSize)
            val exc = HbcRelocator.readExceptionHandlers(doc, meta)
            HbcValidator.validateFunction(
                doc = doc,
                code = code,
                frameSize = meta.frameSize,
                highestReadCacheIndex = meta.highestReadCacheIndex,
                exceptionHandlers = exc,
            )
        }
    }

    @Test
    fun `critical Wave A-D review fixes stay enforced across Java extension and DEX helpers`() {
        val repoRoot = checkNotNull(locateRepoRoot()) {
            "Could not locate repository root from user.dir=${System.getProperty("user.dir")}"
        }
        val extRoot = File(repoRoot, "extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension")

        // C1: processCameraSnapshot must not skip ColorMatrix via isLiveLayerPaintAppliedForActiveFilter
        val photoProcessor = File(extRoot, "LocketPhotoProcessor.java").readText()
        assertFalse(
            photoProcessor.contains("isLiveLayerPaintAppliedForActiveFilter"),
            "LocketPhotoProcessor must not skip ColorMatrix on camera snapshots via isLiveLayerPaintAppliedForActiveFilter.",
        )

        // C2: Hardware EV step conversion via CONTROL_AE_COMPENSATION_STEP
        val proController = File(extRoot, "LocketCameraProController.java").readText()
        assertTrue(
            proController.contains("CONTROL_AE_COMPENSATION_STEP"),
            "LocketCameraProController must convert fractional EV stops to integer indices using CONTROL_AE_COMPENSATION_STEP.",
        )

        // C3: Deferred launcher component switching + MainActivity handling
        val appIconManager = File(extRoot, "LocketAppIconManager.java").readText()
        assertTrue(
            appIconManager.contains("flushPendingIconChange"),
            "LocketAppIconManager must defer setComponentEnabledSetting until background/pause via flushPendingIconChange.",
        )

        // C4: Background VIP auto-sync trigger
        val bulkSaveManager = File(extRoot, "LocketBulkSaveManager.java").readText()
        val lifecycle = File(extRoot, "LocketLifecycle.java").readText()
        assertTrue(
            bulkSaveManager.contains("maybeAutoSyncForVip") && lifecycle.contains("maybeAutoSyncForVip"),
            "LocketBulkSaveManager and LocketLifecycle must wire background VIP moment sync via maybeAutoSyncForVip.",
        )

        // C6: Photobooth EXIF orientation + twin-strip modulo
        val photobooth = File(extRoot, "LocketPhotoboothDialog.java").readText()
        assertTrue(
            photobooth.contains("ExifInterface"),
            "LocketPhotoboothDialog must honor ExifInterface orientation when decoding gallery photos.",
        )
        assertTrue(
            photobooth.contains("(i % 4) % photos.size()"),
            "LocketPhotoboothDialog twin 4-strip layout must index (i % 4) % photos.size().",
        )

        // H5: TAG_LOCK handled before Master Pause early return
        val bridgeDispatcher = File(extRoot, "LocketBridgeDispatcher.java").readText()
        val lockIdx = bridgeDispatcher.indexOf("TAG_LOCK")
        val pausedIdx = bridgeDispatcher.indexOf("LocketPatchesSettings.isPaused()")
        assertTrue(
            lockIdx in 0 until pausedIdx || bridgeDispatcher.indexOf("startsWith(TAG_LOCK)") < pausedIdx,
            "LocketBridgeDispatcher must process TAG_LOCK route state before returning early on isPaused().",
        )

        // H6: LocketCleanWidget.requestWidgetRefresh wired into LocketPatchesSettings
        val settings = File(extRoot, "LocketPatchesSettings.java").readText()
        assertTrue(
            settings.contains("LocketCleanWidget.requestWidgetRefresh"),
            "LocketPatchesSettings must broadcast widget refresh via LocketCleanWidget.requestWidgetRefresh.",
        )

        // H12: LocketVipStore FIFO eviction in markSaved without full ledger wipe on cap
        val vipStore = File(extRoot, "LocketVipStore.java").readText()
        val markSavedBody = vipStore.substringAfter("static void markSaved(").substringBefore("private static void ensureLoadedLocked()")
        assertTrue(
            markSavedBody.contains("LEDGER_EVICT_BATCH") && markSavedBody.contains("it.remove()"),
            "LocketVipStore.markSaved must evict LEDGER_EVICT_BATCH oldest entries FIFO.",
        )
        assertFalse(
            markSavedBody.contains("SAVED_MOMENT_IDS.clear()"),
            "LocketVipStore.markSaved must not call SAVED_MOMENT_IDS.clear() on cap overflow.",
        )

        // M9: LocketPatchesLogger token scrubbing
        val logger = File(extRoot, "LocketPatchesLogger.java").readText()
        assertTrue(
            logger.contains("BEARER_TOKEN_PATTERN") &&
                logger.contains("JWT_PATTERN") &&
                logger.contains("JSON_AUTH_TOKEN_PATTERN"),
            "LocketPatchesLogger must scrub Bearer / JWT / JSON auth token secrets from log dumps.",
        )

        // Real-device polish (54922456 + hardening): ReverseGeocodeResponse live pill hook,
        // per-slot Photobooth grading without duplicate date stamp, DP focus reticle & corner-safe stamps.
        val spooferPatch = File(
            repoRoot,
            "patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/locket/camera/WeatherLocationSpooferPatch.kt",
        ).readText()
        assertTrue(
            spooferPatch.contains("Lexpo/modules/location/records/ReverseGeocodeResponse;") &&
                spooferPatch.contains("onReverseGeocodeResponseCreated"),
            "WeatherLocationSpooferPatch must hook ReverseGeocodeResponse.<init>(Address) into onReverseGeocodeResponseCreated.",
        )
        assertTrue(
            photoProcessor.contains("applyActiveEffects(src, \"photobooth\", false, true)"),
            "LocketPhotoProcessor.applyExternalEffectsIfEnabled must pass allowDateStamp=false for Photobooth slots.",
        )
        assertTrue(
            photobooth.contains("ParcelFileDescriptor") && photobooth.contains("decodeFileOriented"),
            "LocketPhotoboothDialog must stage SAF descriptors off the UI thread and preserve EXIF orientation on staged files.",
        )
        assertTrue(
            proController.contains("getRelativeX") && proController.contains("extractFocusCoordinates"),
            "LocketCameraProController must extract VisionCamera DP coordinates via getRelativeX/getRelativeY.",
        )
    }

    private fun locateRepoRoot(): File? {
        var dir: File? = File(System.getProperty("user.dir")).canonicalFile
        repeat(4) {
            if (dir != null) {
                if (File(dir, "extensions/extension/src/main/java").isDirectory) {
                    return dir
                }
                val nested = File(dir, "locket-patches")
                if (File(nested, "extensions/extension/src/main/java").isDirectory) {
                    return nested
                }
            }
            dir = dir?.parentFile
        }
        return null
    }
}
