// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketVideoHelper.java
// Java / Android API 26+ / Lossless video passthrough, audio-aware adaptive bitrate & Media3 GPU video effects

package io.github.ryuuseiakira.locket.extension;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.SystemClock;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Runtime helper invoked by DEX hooks in {@code VideoTransformer.cropVideo}, Media3's
 * {@code DefaultEncoderFactory.<init>}, {@code DefaultShaderProgram.drawFrame},
 * {@code PlayerView.<init>}/{@code setPlayer}, and {@code VideoTransformer}'s completion listener.
 *
 * <ol>
 *   <li><b>Lossless square video passthrough</b> ({@link LocketPatchFeature#VIDEO_PASSTHROUGH}):
 *       when a video (silent or with audio) already matches the target square dimensions
 *       (accounting for 90/270-degree display rotation), has no active GPU video effects, and stays
 *       under Locket's safe upload ceiling ({@code <= 10.0 MB}), stream-copies the file directly to
 *       {@code outputFile} and resolves the React Native {@code Promise} without re-encoding.</li>
 *   <li><b>Audio-aware adaptive video bitrate</b> ({@link LocketPatchFeature#HIGH_QUALITY_MEDIA}
 *       or {@link LocketPatchFeature#VIDEO_UPLOAD}):
 *       probes audio track bitrate, video bitrate, and frame rate via API-16 {@link MediaExtractor}
 *       + {@link MediaMetadataRetriever}, reserves audio + MP4 container overhead out of a
 *       {@code 9.2 MB} total budget, and stages a clamped video bitrate ({@code 300 kbps..8 Mbps})
 *       only when Media3's uncapped rate or source file size would risk exceeding the {@code 10 MiB}
 *       upload ceiling — keeping short/small clips lean with zero bitrate bloat.</li>
 *   <li><b>Media3 GPU Video Filters, Retro Date Stamp &amp; No-Crop Fit</b>
 *       ({@link LocketPatchFeature#VIDEO_FILTERS_AND_STAMP}):
 *       injects the active 4x4 RGBA {@code uRgbMatrix} uniform on Media3's GL thread, attaches a
 *       GPU {@code OverlayEffect(BitmapOverlay)} for Retro Date Stamps, switches {@code Presentation}
 *       to {@code LAYOUT_SCALE_TO_FIT (0)} when No-Crop Video Fit is enabled, and routes
 *       {@code PlayerView} to in-window {@code TextureView} with wrapper alpha promotion.</li>
 *   <li><b>Completion size telemetry</b> ({@link #onTranscodeCompleted(File)}):
 *       logs the actual Media3 output size and warns if it exceeds the {@code 10.0 MB} ceiling.</li>
 * </ol>
 *
 * <p>The {@code 10.0 MB} passthrough ceiling and {@code 9.2 MB} adaptive budget reflect the
 * empirical {@code 10 MiB} Firebase Storage video upload size-limit testing contributed by
 * {@code toidicakhia/morphe-app-patches}. Media3 GPU video filter, overlay, and TextureView
 * preview helpers adapted from {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
@SuppressWarnings("unused")
public final class LocketVideoHelper {

    private static final long PASSTHROUGH_MAX_BYTES = 10_000_000L;
    private static final long ADAPTIVE_TOTAL_BUDGET_BYTES = 9_200_000L;
    private static final long CONTAINER_OVERHEAD_BYTES = 80_000L;
    private static final long AUDIO_OVERHEAD_NUMERATOR = 105L;
    private static final long AUDIO_OVERHEAD_DENOMINATOR = 100L;
    private static final long DEFAULT_AUDIO_BITRATE_BPS = 256_000L;
    private static final long MIN_AUDIO_BITRATE_BPS = 64_000L;
    private static final long MAX_AUDIO_BITRATE_BPS = 512_000L;
    private static final long MIN_BITRATE_BPS = 300_000L;
    private static final long MAX_BITRATE_BPS = 8_000_000L;
    private static final float DEFAULT_FPS = 30.0f;
    private static final float MIN_FPS = 15.0f;
    private static final float MAX_FPS = 120.0f;
    private static final long MAX_SAFE_DURATION_MS = 86_400_000L;
    private static final int COPY_BUFFER_BYTES = 64 * 1024;
    private static final String FILE_URI_PREFIX = "file://";
    private static final long VIDEO_EFFECT_SESSION_TTL_MS = 45_000L;
    private static final int MAX_OVERLAY_STAMP_EDGE_PX = 1920;

    private static final ThreadLocal<Integer> PENDING_BITRATE_BPS = new ThreadLocal<>();
    private static final ThreadLocal<int[]> PENDING_TARGET_DIMS = new ThreadLocal<>();
    private static final WeakHashMap<android.view.View, Runnable> PENDING_REVEAL_RUNNABLES = new WeakHashMap<>();
    private static final Object OVERLAY_BITMAP_LOCK = new Object();

    // Shared across JS thread -> Media3 Effect:GlThread during active VideoTransformer.cropVideo transcodes.
    private static volatile float[] activeVideoRgbMatrix;
    private static volatile long activeVideoRgbMatrixUntilMs;
    private static volatile boolean loggedActiveVideoRgbApply;
    private static volatile Bitmap activeOverlayStampBitmap;

    // Dynamically discovered Media3 OverlayEffect & BitmapOverlay class names (zero hardcoded R8 names).
    private static volatile String media3OverlayEffectClassName;
    private static volatile String media3BitmapOverlayClassName;
    private static volatile String media3BitmapOverlayFactoryName;

    private static volatile Method createMapMethod;
    private static volatile Method putStringMethod;
    private static volatile Method putDoubleMethod;
    private static volatile Method resolveMethod;

    private static final class TrackProbe {
        final boolean hasAudio;
        final long audioBitrateBps;
        final long videoBitrateBps;
        final float videoFps;

        TrackProbe(boolean hasAudio, long audioBitrateBps, long videoBitrateBps, float videoFps) {
            this.hasAudio = hasAudio;
            this.audioBitrateBps = audioBitrateBps;
            this.videoBitrateBps = videoBitrateBps;
            this.videoFps = videoFps;
        }
    }

    private LocketVideoHelper() {
    }

    /** Registers dynamically resolved Media3 OverlayEffect &amp; BitmapOverlay symbols from MainApplication.onCreate. */
    public static void registerMedia3OverlayClasses(
            String overlayEffectJavaName,
            String bitmapOverlayJavaName,
            String bitmapOverlayFactoryMethod
    ) {
        media3OverlayEffectClassName = overlayEffectJavaName;
        media3BitmapOverlayClassName = bitmapOverlayJavaName;
        media3BitmapOverlayFactoryName = bitmapOverlayFactoryMethod;
    }

    /** Single-register bridge taking {@code "overlayJavaName|bitmapOverlayJavaName|factoryMethod"}. */
    public static void registerMedia3OverlaySpec(String spec) {
        if (spec == null || spec.isEmpty()) {
            return;
        }
        String[] parts = spec.split("\\|");
        if (parts.length == 3 && !parts[0].isEmpty() && !parts[1].isEmpty() && !parts[2].isEmpty()) {
            registerMedia3OverlayClasses(parts[0], parts[1], parts[2]);
            LocketPatchesLogger.debug("Video", "Registered Media3 overlay classes: " + parts[0] + " / " + parts[1] + "." + parts[2]);
        }
    }

    /** Returns {@code true} when any Media3 GPU video effect requires transcoding rather than raw passthrough. */
    static boolean hasActiveVideoEffects() {
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP)
                || !LocketPatchesSettings.isActive(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP)) {
            return false;
        }
        if (LocketPatchesSettings.getOptionBoolean(LocketPatchOption.VIDEO_NO_CROP_FIT)) {
            return true;
        }
        if (LocketPatchesSettings.getOptionBoolean(LocketPatchOption.VIDEO_FILTER_SYNC)
                && !LocketPhotoProcessor.FILTER_NONE.equals(LocketPhotoProcessor.getActiveFilterPreset())) {
            return true;
        }
        return LocketPatchesSettings.getOptionBoolean(LocketPatchOption.VIDEO_DATE_STAMP_SYNC)
                && LocketPatchesSettings.isApplied(LocketPatchFeature.RETRO_DATE_STAMP)
                && LocketPatchesSettings.isActive(LocketPatchFeature.RETRO_DATE_STAMP);
    }

    /**
     * Hooked inside Media3 {@code PlayerView.<init>} right before its {@code surface_type} branch.
     * Switches {@code SURFACE_TYPE_SURFACE_VIEW (1)} to {@code SURFACE_TYPE_TEXTURE_VIEW (2)}
     * when live camera or video GPU filters are active so video previews composite cleanly in-window
     * at {@code z=0} above CameraX {@code TextureView} and AMOLED backdrops with crisp rounded corners.
     */
    public static int resolvePlayerSurfaceType(int stockSurfaceType) {
        if (stockSurfaceType == 1
                && (LocketPhotoProcessor.shouldUseCompatiblePreviewMode()
                || hasActiveVideoEffects())) {
            return 2;
        }
        return stockSurfaceType;
    }

    /**
     * Hooked at {@code PlayerView.setPlayer(Player)} return.
     *
     * <p>Locket's React Native post-capture video review wrapper mounts with {@code alpha = 0f} —
     * which stock {@code SurfaceView} ignores because its hardware layer composites outside the
     * window tree, whereas an in-window {@code TextureView} obeys parent alpha and becomes
     * invisible. Strictly scoped to Camera post-capture review ({@code STAGE_MEDIA_SELECTED} with
     * a live {@code PreviewView} in the same root and {@code Player.STATE_READY}) so Feed
     * {@code VideoMoment}, History, Catch-Up, and Rewind players are never touched.
     */
    public static void onPlayerViewSetPlayer(final android.view.View playerView, final Object player) {
        if (playerView == null) {
            return;
        }
        Runnable prev;
        synchronized (PENDING_REVEAL_RUNNABLES) {
            prev = PENDING_REVEAL_RUNNABLES.remove(playerView);
        }
        if (prev != null) {
            playerView.removeCallbacks(prev);
        }
        if (player == null
                || resolvePlayerSurfaceType(1) != 2
                || !LocketGridDrawable.hasLivePreviewInRoot(playerView)
                || LocketGridDrawable.getCaptureStage() != LocketGridDrawable.STAGE_MEDIA_SELECTED) {
            return;
        }
        final android.view.TextureView tv = findFirstTextureView(playerView);
        if (tv == null) {
            return;
        }
        final Runnable reveal = () -> revealTextureVideoWrapperIfHidden(playerView, tv, player);
        synchronized (PENDING_REVEAL_RUNNABLES) {
            PENDING_REVEAL_RUNNABLES.put(playerView, reveal);
        }
        playerView.post(reveal);
        playerView.postDelayed(reveal, 180L);
        playerView.postDelayed(reveal, 500L);
        playerView.postDelayed(reveal, 1100L);
    }

    private static void revealTextureVideoWrapperIfHidden(
            android.view.View playerView,
            android.view.TextureView tv,
            Object player
    ) {
        try {
            if (!playerView.isAttachedToWindow()
                    || playerView.getVisibility() != android.view.View.VISIBLE
                    || !tv.isAvailable()
                    || LocketGridDrawable.getCaptureStage() != LocketGridDrawable.STAGE_MEDIA_SELECTED
                    || !LocketGridDrawable.hasLivePreviewInRoot(playerView)
                    || !isPlayerReadyWithFrames(player)) {
                return;
            }
            android.view.ViewParent p1 = playerView.getParent();
            android.view.ViewParent p2 = (p1 != null) ? p1.getParent() : null;
            android.view.ViewParent p3 = (p2 != null) ? p2.getParent() : null;
            if (!(p2 instanceof android.view.View) || !(p3 instanceof android.view.ViewGroup)) {
                return;
            }
            android.view.View reactVideo = (android.view.View) p2;
            android.view.ViewGroup wrapper = (android.view.ViewGroup) p3;
            if (wrapper.getVisibility() == android.view.View.VISIBLE
                    && wrapper.getChildCount() == 1
                    && wrapper.getChildAt(0) == reactVideo
                    && wrapper.getAlpha() < 0.05f) {
                wrapper.setAlpha(1.0f);
                wrapper.invalidate();
                if (LocketPatchesLogger.isDetailed()) {
                    LocketPatchesLogger.debug("Video", "Promoted hidden TextureView video wrapper alpha 0.0 -> 1.0");
                }
            }
        } catch (Throwable ignored) {
            // Never disrupt video playback on unexpected OEM ViewGroup layouts.
        }
    }

    private static boolean isPlayerReadyWithFrames(Object player) {
        if (player == null) {
            return false;
        }
        Method m;
        try {
            m = player.getClass().getMethod("getPlaybackState");
        } catch (NoSuchMethodException ignored) {
            // Method obfuscated/absent on this Media3 build: allow fallback.
            return true;
        } catch (Throwable ignored) {
            return false;
        }
        try {
            Object state = m.invoke(player);
            return state instanceof Integer && ((Integer) state).intValue() == 3;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static android.view.TextureView findFirstTextureView(android.view.View v) {
        if (v instanceof android.view.TextureView) {
            return (android.view.TextureView) v;
        }
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                android.view.TextureView found = findFirstTextureView(vg.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Hooked right before Media3 {@code Presentation.createForWidthAndHeight(w, h, layout)} in
     * {@code VideoTransformer.cropVideo}. Switches layout from {@code 1}
     * ({@code LAYOUT_SCALE_TO_FIT_WITH_CROP}) to {@code 0} ({@code LAYOUT_SCALE_TO_FIT}) when
     * No-Crop Video Fit is enabled.
     */
    public static int resolveVideoLayout(int stockLayout) {
        if (LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP)
                && LocketPatchesSettings.isActive(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP)
                && LocketPatchesSettings.getOptionBoolean(LocketPatchOption.VIDEO_NO_CROP_FIT)) {
            LocketPatchesLogger.info("Video", "Applied No-Crop video layout (LAYOUT_SCALE_TO_FIT)");
            return 0;
        }
        return stockLayout;
    }

    /**
     * Hooked right before {@code GlProgram.setFloatsUniform("uRgbMatrix", float[16])} inside Media3's
     * {@code DefaultShaderProgram}. Applies the active GPU film filter 4x4 RGBA color matrix at native
     * OpenGL ES speed with zero extra render pass.
     */
    public static float[] resolveVideoRgbMatrix(float[] stockMatrix) {
        float[] override = activeVideoRgbMatrix;
        if (override == null || override.length != 16) {
            return stockMatrix;
        }
        long now = safeUptimeMillis();
        if (now > activeVideoRgbMatrixUntilMs) {
            activeVideoRgbMatrix = null;
            activeVideoRgbMatrixUntilMs = 0L;
            return stockMatrix;
        }
        activeVideoRgbMatrixUntilMs = now + VIDEO_EFFECT_SESSION_TTL_MS;
        if (!loggedActiveVideoRgbApply) {
            loggedActiveVideoRgbApply = true;
            if (LocketPatchesLogger.isDetailed()) {
                LocketPatchesLogger.debug("Video", "Applied GPU uRgbMatrix on GlThread: diag=("
                        + override[0] + "," + override[5] + "," + override[10]
                        + ") off=(" + override[12] + "," + override[13] + "," + override[14] + ")");
            }
        }
        return override;
    }

    /**
     * Hooked right before {@code new Effects(audioProcessors, videoEffects)} inside
     * {@code VideoTransformer.cropVideo}. Appends a GPU {@code OverlayEffect(BitmapOverlay)}
     * rendering the user's Retro Film Date Stamp onto video frames when active.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static List enhanceVideoEffects(List stockVideoEffects) {
        int[] dims = PENDING_TARGET_DIMS.get();
        PENDING_TARGET_DIMS.remove();
        if (stockVideoEffects == null) {
            return null;
        }
        boolean featureOn = LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP)
                && LocketPatchesSettings.isActive(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP);
        if (!featureOn) {
            return stockVideoEffects;
        }
        boolean wantStamp = LocketPatchesSettings.getOptionBoolean(LocketPatchOption.VIDEO_DATE_STAMP_SYNC)
                && LocketPatchesSettings.isApplied(LocketPatchFeature.RETRO_DATE_STAMP)
                && LocketPatchesSettings.isActive(LocketPatchFeature.RETRO_DATE_STAMP);
        if (!wantStamp) {
            return stockVideoEffects;
        }
        String overlayClsName = media3OverlayEffectClassName;
        String bmpOverlayClsName = media3BitmapOverlayClassName;
        String factoryMethod = media3BitmapOverlayFactoryName;
        if (overlayClsName == null || bmpOverlayClsName == null || factoryMethod == null) {
            return stockVideoEffects;
        }
        int rawW = (dims != null && dims.length >= 2 && dims[0] > 0) ? dims[0] : 1080;
        int rawH = (dims != null && dims.length >= 2 && dims[1] > 0) ? dims[1] : 1080;
        int targetW = Math.min(MAX_OVERLAY_STAMP_EDGE_PX, rawW);
        int targetH = Math.min(MAX_OVERLAY_STAMP_EDGE_PX, rawH);
        Bitmap stampBmp = null;
        try {
            stampBmp = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(stampBmp);
            String stampStyle = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_STYLE);
            String stampPos = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_POSITION);
            String stampColor = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_COLOR);
            LocketPhotoProcessor.drawRetroDateStamp(
                    canvas, targetW, targetH, stampStyle, stampPos, stampColor, System.currentTimeMillis()
            );

            ClassLoader cl = stockVideoEffects.isEmpty()
                    ? LocketVideoHelper.class.getClassLoader()
                    : stockVideoEffects.get(0).getClass().getClassLoader();
            Class<?> bmpOverlayCls = Class.forName(bmpOverlayClsName, false, cl);
            Method createStatic = findAccessibleMethod(bmpOverlayCls, factoryMethod, Bitmap.class);
            Object bitmapOverlay = createStatic.invoke(null, stampBmp);

            Class<?> overlayEffectCls = Class.forName(overlayClsName, false, cl);
            Constructor<?> ctor = findAccessibleConstructor(overlayEffectCls, List.class);
            Object overlayEffect = ctor.newInstance(Collections.singletonList(bitmapOverlay));

            replaceActiveOverlayStampBitmap(stampBmp);
            List enhanced = new ArrayList(stockVideoEffects);
            enhanced.add(overlayEffect);
            LocketPatchesLogger.info("Video", "Attached GPU Retro Date Stamp OverlayEffect (" + targetW + "x" + targetH + ")");
            return enhanced;
        } catch (Throwable t) {
            if (stampBmp != null && !stampBmp.isRecycled()) {
                try {
                    stampBmp.recycle();
                } catch (Throwable ignored) {
                }
            }
            LocketPatchesLogger.warn("Video", "Video date-stamp overlay skipped: " + t.getMessage());
            return stockVideoEffects;
        }
    }

    private static Method findAccessibleMethod(Class<?> cls, String name, Class<?>... paramTypes)
            throws NoSuchMethodException {
        try {
            Method m = cls.getMethod(name, paramTypes);
            m.setAccessible(true);
            return m;
        } catch (NoSuchMethodException ignored) {
            Method m = cls.getDeclaredMethod(name, paramTypes);
            m.setAccessible(true);
            return m;
        }
    }

    private static Constructor<?> findAccessibleConstructor(Class<?> cls, Class<?>... paramTypes)
            throws NoSuchMethodException {
        try {
            Constructor<?> c = cls.getConstructor(paramTypes);
            c.setAccessible(true);
            return c;
        } catch (NoSuchMethodException ignored) {
            Constructor<?> c = cls.getDeclaredConstructor(paramTypes);
            c.setAccessible(true);
            return c;
        }
    }

    private static void replaceActiveOverlayStampBitmap(Bitmap next) {
        Bitmap prev;
        synchronized (OVERLAY_BITMAP_LOCK) {
            prev = activeOverlayStampBitmap;
            activeOverlayStampBitmap = next;
        }
        if (prev != null && prev != next && !prev.isRecycled()) {
            try {
                prev.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void cleanupActiveTranscodeEffects() {
        activeVideoRgbMatrix = null;
        activeVideoRgbMatrixUntilMs = 0L;
        replaceActiveOverlayStampBitmap(null);
        clearTargetVideoBitrate();
    }

    private static void stageActiveVideoRgbMatrixIfEnabled() {
        boolean featureOn = LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP)
                && LocketPatchesSettings.isActive(LocketPatchFeature.VIDEO_FILTERS_AND_STAMP);
        if (!featureOn || !LocketPatchesSettings.getOptionBoolean(LocketPatchOption.VIDEO_FILTER_SYNC)) {
            activeVideoRgbMatrix = null;
            activeVideoRgbMatrixUntilMs = 0L;
            return;
        }
        String preset = LocketPhotoProcessor.getActiveFilterPreset();
        float[] cm = LocketPhotoProcessor.getFilterColorMatrix(preset);
        if (cm == null) {
            activeVideoRgbMatrix = null;
            activeVideoRgbMatrixUntilMs = 0L;
            return;
        }
        int intensity = LocketPatchesSettings.getOptionInt(LocketPatchOption.CAMERA_FILTER_INTENSITY_PCT);
        float[] blended = LocketPhotoProcessor.blendColorMatrix(cm, intensity);
        activeVideoRgbMatrix = LocketPhotoProcessor.toOpenGlRgbMatrix4x4(blended);
        activeVideoRgbMatrixUntilMs = safeUptimeMillis() + VIDEO_EFFECT_SESSION_TTL_MS;
        loggedActiveVideoRgbApply = false;
        LocketPatchesLogger.info("Video", "Staged GPU uRgbMatrix video filter: " + preset + "@" + intensity + "%");
    }

    private static long safeUptimeMillis() {
        try {
            return SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
            return System.currentTimeMillis();
        }
    }

    /**
     * Inspects the source video, performs a lossless stream-copy passthrough when eligible and
     * enabled, or stages an audio-aware adaptive target bitrate for the upcoming Media3
     * {@code Transformer} build on the current thread.
     *
     * @return {@code true} if the video was copied and {@code promise} was already resolved (caller
     *         must return early); {@code false} to proceed with Media3 transcoding.
     */
    public static boolean tryPassthroughOrPrepareTranscode(
            String uriString,
            File outputFile,
            int targetW,
            int targetH,
            Object promise
    ) {
        clearTargetVideoBitrate();
        activeVideoRgbMatrix = null;
        activeVideoRgbMatrixUntilMs = 0L;
        PENDING_TARGET_DIMS.set(new int[]{targetW, targetH});

        boolean videoEffectsActive = hasActiveVideoEffects();
        boolean passthroughActive = !videoEffectsActive
                && LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_PASSTHROUGH)
                && LocketPatchesSettings.isActive(LocketPatchFeature.VIDEO_PASSTHROUGH);
        boolean adaptiveActive = (LocketPatchesSettings.isApplied(LocketPatchFeature.HIGH_QUALITY_MEDIA)
                && LocketPatchesSettings.isActive(LocketPatchFeature.HIGH_QUALITY_MEDIA))
                || LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_UPLOAD);
        if (!passthroughActive && !adaptiveActive) {
            stageActiveVideoRgbMatrixIfEnabled();
            return false;
        }

        File sourceFile = resolveReadableLocalFile(uriString);
        if (sourceFile == null) {
            stageActiveVideoRgbMatrixIfEnabled();
            return false;
        }

        long sourceBytes = sourceFile.length();
        int displayedW = 0;
        int displayedH = 0;
        long durationMs = 0L;
        TrackProbe trackProbe;

        MediaMetadataRetriever retriever = null;
        try {
            retriever = new MediaMetadataRetriever();
            retriever.setDataSource(sourceFile.getAbsolutePath());
            int rawW = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH));
            int rawH = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT));
            int rotation = parseIntSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION));
            durationMs = parseLongSafe(retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION));
            if (rotation == 90 || rotation == 270) {
                displayedW = rawH;
                displayedH = rawW;
            } else {
                displayedW = rawW;
                displayedH = rawH;
            }
            trackProbe = probeMediaTracks(sourceFile, retriever);
            if (LocketPatchesLogger.isDetailed()) {
                LocketPatchesLogger.debug("Video", "Probed " + sourceFile.getName()
                        + ": raw=" + rawW + "x" + rawH + " rot=" + rotation
                        + " displayed=" + displayedW + "x" + displayedH
                        + " target=" + targetW + "x" + targetH
                        + " duration=" + durationMs + "ms size=" + (sourceBytes / 1024L) + "KB"
                        + " audio=" + (trackProbe.hasAudio ? (trackProbe.audioBitrateBps / 1000L) + "kbps" : "none")
                        + " videoBps=" + (trackProbe.videoBitrateBps > 0L ? (trackProbe.videoBitrateBps / 1000L) + "kbps" : "auto")
                        + " fps=" + Math.round(trackProbe.videoFps)
                        + " passthrough=" + passthroughActive + " adaptive=" + adaptiveActive);
            }
        } catch (RuntimeException ex) {
            LocketPatchesLogger.warn("Video", "Metadata probe failed for " + sourceFile.getName() + ": " + ex.getMessage());
            stageActiveVideoRgbMatrixIfEnabled();
            return false;
        } finally {
            releaseQuietly(retriever);
        }

        if (passthroughActive
                && outputFile != null
                && promise != null
                && targetW > 0
                && targetH > 0
                && displayedW == targetW
                && displayedH == targetH
                && sourceBytes > 0L
                && sourceBytes <= PASSTHROUGH_MAX_BYTES) {
            try {
                streamCopy(sourceFile, outputFile);
                if (resolveReactPromise(promise, outputFile.getPath(), Math.max(0L, durationMs))) {
                    clearTargetVideoBitrate();
                    LocketPatchesLogger.info("Video", "Lossless passthrough " + displayedW + "x" + displayedH
                            + " (" + (sourceBytes / 1024L) + " KB, " + durationMs + " ms)");
                    return true;
                }
                deleteQuietly(outputFile);
            } catch (Throwable ex) {
                deleteQuietly(outputFile);
                LocketPatchesLogger.warn("Video", "Passthrough failed, falling back to Media3: " + ex.getMessage());
            }
        } else if (passthroughActive && LocketPatchesLogger.isDetailed()) {
            String reason;
            if (displayedW != targetW || displayedH != targetH) {
                reason = "dimension mismatch (" + displayedW + "x" + displayedH + " != " + targetW + "x" + targetH + ")";
            } else if (sourceBytes > PASSTHROUGH_MAX_BYTES) {
                reason = "file exceeds 10.0 MB ceiling (" + (sourceBytes / 1024L) + " KB)";
            } else {
                reason = "missing output/promise or invalid bounds";
            }
            LocketPatchesLogger.debug("Video", "Skipped lossless passthrough (" + reason + "); using Media3");
        }

        if (adaptiveActive) {
            long effectiveDurationMs = durationMs > 0L ? durationMs : 30_000L;
            int effectiveW = targetW > 0 ? targetW : Math.max(displayedW, 1);
            int effectiveH = targetH > 0 ? targetH : Math.max(displayedH, 1);
            String audioDesc = trackProbe.hasAudio
                    ? (trackProbe.audioBitrateBps / 1000L) + " kbps"
                    : "none";
            int targetBps = selectStagedVideoBitrateBps(
                    effectiveDurationMs,
                    sourceBytes,
                    trackProbe.audioBitrateBps,
                    trackProbe.videoBitrateBps,
                    effectiveW,
                    effectiveH,
                    trackProbe.videoFps
            );
            if (targetBps > 0) {
                PENDING_BITRATE_BPS.set(targetBps);
                LocketPatchesLogger.info("Video", "Staged adaptive bitrate " + (targetBps / 1000) + " kbps for "
                        + effectiveDurationMs + " ms clip (" + (sourceBytes / 1024L) + " KB source, audio="
                        + audioDesc + ", fps=" + Math.round(trackProbe.videoFps) + ")");
            } else {
                PENDING_BITRATE_BPS.remove();
                if (LocketPatchesLogger.isDetailed()) {
                    LocketPatchesLogger.debug("Video", "Keeping uncapped Media3 bitrate for "
                            + effectiveDurationMs + " ms clip (" + (sourceBytes / 1024L) + " KB source, audio="
                            + audioDesc + ", fps=" + Math.round(trackProbe.videoFps) + ")");
                }
            }
        } else {
            PENDING_BITRATE_BPS.remove();
        }
        stageActiveVideoRgbMatrixIfEnabled();
        return false;
    }

    /**
     * Probes audio/video track bitrates and frame rate via API-16 {@link MediaExtractor} with
     * {@link MediaMetadataRetriever#METADATA_KEY_HAS_AUDIO} fallback. Always releases the extractor.
     */
    private static TrackProbe probeMediaTracks(File sourceFile, MediaMetadataRetriever retriever) {
        boolean hasAudio = false;
        long detectedAudioBps = 0L;
        long detectedVideoBps = 0L;
        float detectedFps = 0.0f;

        MediaExtractor extractor = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(sourceFile.getAbsolutePath());
            int trackCount = extractor.getTrackCount();
            for (int i = 0; i < trackCount; i++) {
                MediaFormat format = extractor.getTrackFormat(i);
                if (format == null || !format.containsKey(MediaFormat.KEY_MIME)) {
                    continue;
                }
                String mime = format.getString(MediaFormat.KEY_MIME);
                if (mime == null) {
                    continue;
                }
                if (mime.startsWith("audio/")) {
                    hasAudio = true;
                    long bps = readPositiveIntKey(format, MediaFormat.KEY_BIT_RATE);
                    if (bps > detectedAudioBps) {
                        detectedAudioBps = bps;
                    }
                } else if (mime.startsWith("video/")) {
                    if (detectedVideoBps <= 0L) {
                        detectedVideoBps = readPositiveIntKey(format, MediaFormat.KEY_BIT_RATE);
                    }
                    if (detectedFps <= 0.0f) {
                        detectedFps = readFrameRate(format);
                    }
                }
            }
        } catch (IOException | RuntimeException ex) {
            if (LocketPatchesLogger.isDetailed()) {
                LocketPatchesLogger.debug("Video", "MediaExtractor probe fallback for "
                        + sourceFile.getName() + ": " + ex.getMessage());
            }
        } finally {
            releaseQuietly(extractor);
        }

        if (!hasAudio && retriever != null) {
            try {
                String hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO);
                if (hasAudioMeta != null && "yes".equalsIgnoreCase(hasAudioMeta.trim())) {
                    hasAudio = true;
                }
            } catch (RuntimeException ignored) {
                // Best-effort fallback only.
            }
        }

        long audioBitrateBps;
        if (!hasAudio) {
            audioBitrateBps = 0L;
        } else if (detectedAudioBps > 0L) {
            audioBitrateBps = Math.max(MIN_AUDIO_BITRATE_BPS, Math.min(detectedAudioBps, MAX_AUDIO_BITRATE_BPS));
        } else {
            audioBitrateBps = DEFAULT_AUDIO_BITRATE_BPS;
        }

        float finalFps = detectedFps > 0.0f ? clampFps(detectedFps) : DEFAULT_FPS;
        return new TrackProbe(hasAudio, audioBitrateBps, detectedVideoBps, finalFps);
    }

    /** Computes target video bitrate for silent clips (legacy 1-arg entry point). */
    static int computeAdaptiveBitrateBps(long durationMs) {
        return computeAdaptiveBitrateBps(durationMs, 0L);
    }

    /**
     * Computes target video bitrate clamped to {@code 300 kbps..8 Mbps} for a {@code 9.2 MB}
     * total upload budget after subtracting container overhead and estimated preserved audio size.
     */
    static int computeAdaptiveBitrateBps(long durationMs, long audioBitrateBps) {
        long safeMs = Math.max(durationMs, 1000L);
        if (safeMs > MAX_SAFE_DURATION_MS) {
            return (int) MIN_BITRATE_BPS;
        }
        long safeAudioBps = Math.max(0L, Math.min(audioBitrateBps, MAX_AUDIO_BITRATE_BPS));
        long estAudioBytes = ((safeAudioBps * safeMs) / 8_000L) * AUDIO_OVERHEAD_NUMERATOR / AUDIO_OVERHEAD_DENOMINATOR;
        long videoBudgetBytes = ADAPTIVE_TOTAL_BUDGET_BYTES - CONTAINER_OVERHEAD_BYTES - estAudioBytes;
        if (videoBudgetBytes <= 0L) {
            return (int) MIN_BITRATE_BPS;
        }
        long rawBps = (videoBudgetBytes * 8_000L) / safeMs;
        if (rawBps < MIN_BITRATE_BPS) {
            return (int) MIN_BITRATE_BPS;
        }
        if (rawBps > MAX_BITRATE_BPS) {
            return (int) MAX_BITRATE_BPS;
        }
        return (int) rawBps;
    }

    /**
     * Mirrors Media3 {@code DefaultEncoderFactory.z} uncapped rate selection: uses source video
     * {@code KEY_BIT_RATE} when present, otherwise {@code targetW * targetH * fps * 0.14}.
     * Returns {@code 0} (leave Media3 uncapped) when the clip already fits cleanly under the
     * upload budget, preventing bitrate bloat on short/low-bitrate clips while capping oversized
     * or audio-heavy clips.
     */
    static int selectStagedVideoBitrateBps(
            long durationMs,
            long sourceBytes,
            long audioBitrateBps,
            long extractorVideoBps,
            int targetW,
            int targetH,
            float fps
    ) {
        int budgetBps = computeAdaptiveBitrateBps(durationMs, audioBitrateBps);
        long suggestedBps = (long) (Math.max(targetW, 1) * (double) Math.max(targetH, 1) * clampFps(fps) * 0.14d);
        long expectedUncappedVideoBps = extractorVideoBps > 0L ? extractorVideoBps : suggestedBps;
        if (sourceBytes > PASSTHROUGH_MAX_BYTES || expectedUncappedVideoBps > budgetBps) {
            return budgetBps;
        }
        return 0;
    }

    /** Atomically consumes and clears the pending adaptive bitrate on the current thread ({@code 0} if none). */
    public static int consumeTargetVideoBitrateBps() {
        Integer pending = PENDING_BITRATE_BPS.get();
        PENDING_BITRATE_BPS.remove();
        int bps = (pending != null && pending > 0) ? pending : 0;
        if (bps > 0 && LocketPatchesLogger.isDetailed()) {
            LocketPatchesLogger.debug("Video", "Applied staged Media3 encoder target bitrate: " + (bps / 1000) + " kbps");
        }
        return bps;
    }

    /** Clears any staged adaptive bitrate and target dimensions on exit from {@code VideoTransformer.cropVideo}. */
    public static void clearTargetVideoBitrate() {
        PENDING_BITRATE_BPS.remove();
        PENDING_TARGET_DIMS.remove();
    }

    /** Invoked by {@code Media3HookHelper} when Media3 transcoding fails or is cancelled. */
    public static void onTranscodeFailed() {
        cleanupActiveTranscodeEffects();
    }

    /**
     * Invoked from {@code VideoTransformer}'s completion listener right after Media3 finishes
     * writing {@code outputFile}. Cleans up active GPU transcode state unconditionally, logs the
     * exact transcoded size, and warns if it exceeds the {@code 10.0 MB} safe upload ceiling.
     */
    public static void onTranscodeCompleted(File outputFile) {
        cleanupActiveTranscodeEffects();
        try {
            if (outputFile == null || !LocketPatchesLogger.isEnabled() || !outputFile.isFile()) {
                return;
            }
            long bytes = outputFile.length();
            long kb = bytes / 1024L;
            String name = outputFile.getName();
            LocketPatchesLogger.info("Video", "Media3 completed " + name + ": " + kb + " KB (" + bytes + " B)");
            if (bytes > PASSTHROUGH_MAX_BYTES) {
                LocketPatchesLogger.warn("Video", "Media3 output exceeds 10.0 MB safe ceiling: "
                        + name + " (" + kb + " KB / " + bytes + " B)");
            }
        } catch (Throwable ignored) {
            // Never interfere with VideoTransformer's Promise resolution on completion.
        }
    }

    static File resolveReadableLocalFile(String uriString) {
        if (uriString == null || uriString.length() == 0) {
            return null;
        }
        if (uriString.startsWith(FILE_URI_PREFIX)) {
            String parsedPath = null;
            try {
                Uri parsed = Uri.parse(uriString);
                parsedPath = parsed != null ? parsed.getPath() : null;
            } catch (RuntimeException ignored) {
                parsedPath = null;
            }
            File parsedFile = toReadableFile(parsedPath);
            if (parsedFile != null) {
                return parsedFile;
            }
            String rawPath = uriString.substring(FILE_URI_PREFIX.length());
            File rawFile = toReadableFile(rawPath);
            if (rawFile != null) {
                return rawFile;
            }
            if (rawPath.indexOf('%') >= 0) {
                File decodedFile = toReadableFile(decodePercentEncoding(rawPath));
                if (decodedFile != null) {
                    return decodedFile;
                }
            }
            return null;
        }
        if (uriString.contains("://")) {
            // Non-file URI (e.g. content://); let stock Media3 handle it.
            return null;
        }
        return toReadableFile(uriString);
    }

    private static File toReadableFile(String path) {
        if (path == null || path.length() == 0) {
            return null;
        }
        File file = new File(path);
        return (file.isFile() && file.canRead()) ? file : null;
    }

    private static String decodePercentEncoding(String raw) {
        int len = raw.length();
        ByteArrayOutputStream out = new ByteArrayOutputStream(len);
        int runStart = 0;
        for (int i = 0; i < len; i++) {
            if (raw.charAt(i) == '%' && i + 2 < len) {
                int hi = hexDigit(raw.charAt(i + 1));
                int lo = hexDigit(raw.charAt(i + 2));
                if (hi >= 0 && lo >= 0) {
                    if (i > runStart) {
                        byte[] chunk = raw.substring(runStart, i).getBytes(StandardCharsets.UTF_8);
                        out.write(chunk, 0, chunk.length);
                    }
                    out.write((hi << 4) | lo);
                    i += 2;
                    runStart = i + 1;
                }
            }
        }
        if (runStart < len) {
            byte[] tail = raw.substring(runStart, len).getBytes(StandardCharsets.UTF_8);
            out.write(tail, 0, tail.length);
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static int hexDigit(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    private static long readPositiveIntKey(MediaFormat format, String key) {
        if (!format.containsKey(key)) {
            return 0L;
        }
        try {
            int value = format.getInteger(key);
            return value > 0 ? value : 0L;
        } catch (ClassCastException ignored) {
            try {
                long value = format.getLong(key);
                return value > 0L ? value : 0L;
            } catch (RuntimeException ignoredAgain) {
                return 0L;
            }
        } catch (RuntimeException ignored) {
            return 0L;
        }
    }

    private static float readFrameRate(MediaFormat format) {
        if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) {
            return 0.0f;
        }
        try {
            int fps = format.getInteger(MediaFormat.KEY_FRAME_RATE);
            return fps > 0 ? clampFps((float) fps) : 0.0f;
        } catch (ClassCastException ignored) {
            try {
                float fps = format.getFloat(MediaFormat.KEY_FRAME_RATE);
                return (!Float.isNaN(fps) && !Float.isInfinite(fps) && fps > 0.0f) ? clampFps(fps) : 0.0f;
            } catch (RuntimeException ignoredAgain) {
                return 0.0f;
            }
        } catch (RuntimeException ignored) {
            return 0.0f;
        }
    }

    private static float clampFps(float fps) {
        if (Float.isNaN(fps) || Float.isInfinite(fps) || fps <= 0.0f) {
            return DEFAULT_FPS;
        }
        if (fps < MIN_FPS) {
            return MIN_FPS;
        }
        if (fps > MAX_FPS) {
            return MAX_FPS;
        }
        return fps;
    }

    private static void streamCopy(File source, File dest) throws IOException {
        byte[] buffer = new byte[COPY_BUFFER_BYTES];
        try (FileInputStream in = new FileInputStream(source);
             FileOutputStream out = new FileOutputStream(dest, false)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            out.flush();
        }
    }

    private static boolean resolveReactPromise(Object promise, String outputPath, long durationMs)
            throws ReflectiveOperationException {
        ClassLoader loader = promise.getClass().getClassLoader();
        Method createMap = createMapMethod;
        if (createMap == null) {
            Class<?> argumentsClass = Class.forName("com.facebook.react.bridge.Arguments", false, loader);
            createMap = argumentsClass.getMethod("createMap");
            createMapMethod = createMap;
        }
        Object map = createMap.invoke(null);
        if (map == null) {
            return false;
        }
        Method putString = putStringMethod;
        Method putDouble = putDoubleMethod;
        if (putString == null || putDouble == null) {
            Class<?> mapClass = Class.forName("com.facebook.react.bridge.WritableMap", false, loader);
            putString = mapClass.getMethod("putString", String.class, String.class);
            putDouble = mapClass.getMethod("putDouble", String.class, double.class);
            putStringMethod = putString;
            putDoubleMethod = putDouble;
        }
        putString.invoke(map, "path", outputPath);
        putDouble.invoke(map, "durationMs", (double) durationMs);

        Method resolve = resolveMethod;
        if (resolve == null) {
            Class<?> promiseClass = Class.forName("com.facebook.react.bridge.Promise", false, loader);
            resolve = promiseClass.getMethod("resolve", Object.class);
            resolveMethod = resolve;
        }
        resolve.invoke(promise, map);
        return true;
    }

    private static int parseIntSafe(String raw) {
        if (raw == null || raw.length() == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static long parseLongSafe(String raw) {
        if (raw == null || raw.length() == 0) {
            return 0L;
        }
        try {
            return Long.parseLong(raw.trim());
        } catch (NumberFormatException ignored) {
            return 0L;
        }
    }

    private static void releaseQuietly(MediaMetadataRetriever retriever) {
        if (retriever == null) {
            return;
        }
        try {
            retriever.release();
        } catch (Throwable ignored) {
            // Best-effort cleanup on older OEM MediaMetadataRetriever implementations.
        }
    }

    private static void releaseQuietly(MediaExtractor extractor) {
        if (extractor == null) {
            return;
        }
        try {
            extractor.release();
        } catch (Throwable ignored) {
            // Best-effort cleanup on older OEM MediaExtractor implementations.
        }
    }

    private static void deleteQuietly(File file) {
        if (file == null) {
            return;
        }
        try {
            if (file.exists()) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        } catch (RuntimeException ignored) {
            // Best-effort cleanup of partial copy.
        }
    }
}
