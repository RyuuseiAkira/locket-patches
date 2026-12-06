// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPhotoProcessor.java
// Java / Android API 26+ / Live GPU Camera Filters, Retro Film Date Stamp, Pro-Mist, Archival Frames & No-Crop Fit

package io.github.ryuuseiakira.locket.extension;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.os.SystemClock;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.util.Calendar;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.TimeZone;
import java.util.WeakHashMap;

/**
 * Native photo &amp; live viewfinder processing engine powering four Locket Patches features:
 *
 * <ol>
 *   <li><b>Live Camera Filters</b>: 15 curated iOS &amp; Film color grades rendered live on the GPU
 *       via {@link TextureView#setLayerPaint(Paint)} (avoiding Adreno/Vulkan {@code RenderEffect}
 *       blanking on external YUV camera surfaces and leaving {@code ViewOverlay} HUD icons crisp
 *       and untinted) and baked identically into captured snapshots &amp; gallery uploads.</li>
 *   <li><b>Retro Film Date Stamp</b>: glowing quartz-LED film-camera date imprint
 *       ({@code '26 12 06}) painted onto any of the 4 corners with 4 typography styles and 5 colors.</li>
 *   <li><b>No-Crop Blur Fit / Polaroid Frame</b>: replaces Locket's destructive 1:1 center-crop on
 *       non-square gallery imports with a full uncropped photo over a fast Gaussian-blurred
 *       background, archival Polaroid frame, or Cinema Matte border.</li>
 *   <li><b>Pro Camera Studio</b>: optical highlight-threshold Tiffen Pro-Mist halation bloom
 *       ({@code 1/8}, {@code 1/4}, {@code 1/2}) and Leica archival / 35mm Kodak Portra frames.</li>
 * </ol>
 *
 * <p>Adapted from {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
@SuppressWarnings("unused")
public final class LocketPhotoProcessor {

    public static final String FILTER_NONE = "none";
    public static final String FILTER_IOS_VIVID = "ios_vivid";
    public static final String FILTER_FUJI_CLASSIC = "fuji_classic";
    public static final String FILTER_GOLDEN_HOUR = "golden_hour";
    public static final String FILTER_COOL_TOKYO = "cool_tokyo";
    public static final String FILTER_BW_NOIR = "bw_noir";
    public static final String FILTER_PASTEL_DREAM = "pastel_dream";
    public static final String FILTER_KODAK_90S = "kodak_90s";
    public static final String FILTER_MOODY_NIGHT = "moody_night";
    public static final String FILTER_PEACH_GLOW = "peach_glow";
    public static final String FILTER_CPM35 = "cpm35";
    public static final String FILTER_D_CLASSIC = "d_classic";
    public static final String FILTER_GRD_R = "grd_r";
    public static final String FILTER_SOFT_PINK = "soft_pink";
    public static final String FILTER_CINE_TEAL = "cine_teal";
    public static final String FILTER_DISPOSABLE = "disposable";

    public static final String[] FILTER_ORDER = {
            FILTER_NONE,
            FILTER_IOS_VIVID,
            FILTER_FUJI_CLASSIC,
            FILTER_GOLDEN_HOUR,
            FILTER_COOL_TOKYO,
            FILTER_BW_NOIR,
            FILTER_PASTEL_DREAM,
            FILTER_KODAK_90S,
            FILTER_MOODY_NIGHT,
            FILTER_PEACH_GLOW,
            FILTER_CPM35,
            FILTER_D_CLASSIC,
            FILTER_GRD_R,
            FILTER_SOFT_PINK,
            FILTER_CINE_TEAL,
            FILTER_DISPOSABLE,
    };

    public static final String STAMP_YY_MM_DD = "film_yy_mm_dd";
    public static final String STAMP_DD_MM_YY = "film_dd_mm_yy";
    public static final String STAMP_DATETIME = "film_datetime";
    public static final String STAMP_MINIMAL_WHITE = "minimal_white";

    public static final String FIT_BLUR = "blur_fit";
    public static final String FIT_POLAROID_WHITE = "polaroid_white";
    public static final String FIT_POLAROID_BLACK = "polaroid_black";
    public static final String FIT_POLAROID_DATE = "polaroid_date";
    public static final String FIT_CINEMA_MATTE = "cinema_matte";

    public static final String FILM_EFFECT_OFF = "off";
    public static final String FILM_EFFECT_VIGNETTE = "vignette";
    public static final String FILM_EFFECT_GRAIN = "grain";
    public static final String FILM_EFFECT_ANALOG = "analog";

    public static final String POS_BOTTOM_RIGHT = "bottom_right";
    public static final String POS_BOTTOM_LEFT = "bottom_left";
    public static final String POS_TOP_RIGHT = "top_right";
    public static final String POS_TOP_LEFT = "top_left";

    public static final String COLOR_AMBER = "amber";
    public static final String COLOR_GOLD = "gold";
    public static final String COLOR_WHITE = "white";
    public static final String COLOR_RED = "red";
    public static final String COLOR_CYAN = "cyan";

    private static final float[] IDENTITY_MATRIX = {
            1f, 0f, 0f, 0f, 0f,
            0f, 1f, 0f, 0f, 0f,
            0f, 0f, 1f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
    };

    private static final int MAX_PROCESSED_PATHS = 32;
    private static final int MAX_NO_CROP_CANVAS_PX = 2048;
    private static final int MAX_AVATAR_CROP_PX = 512;
    private static final long CAMERA_SOURCE_TTL_MS = 15_000L;

    private static final Object PATH_LOCK = new Object();
    private static final LinkedHashSet<String> PROCESSED_CAMERA_NAMES = new LinkedHashSet<>();

    private static final Object FILTER_SYNC_LOCK = new Object();
    private static final WeakHashMap<TextureView, String> APPLIED_FILTER_KEYS = new WeakHashMap<>();
    private static final WeakHashMap<View, String> PENDING_FILTER_SYNC_KEYS = new WeakHashMap<>();

    // Guarded by PATH_LOCK.
    private static boolean lastManipulatorIsProcessedCamera;
    private static long lastManipulatorRecordedMs;

    private static volatile Method chatScreenCheckMethod;
    private static volatile boolean chatScreenMethodProbed;

    private LocketPhotoProcessor() {
    }

    // =========================================================================
    // Pure-JVM helpers (unit-tested without Android runtime)
    // =========================================================================

    public static String normalizeFilterId(String raw) {
        if (raw == null) {
            return FILTER_NONE;
        }
        String trimmed = raw.trim().toLowerCase(Locale.US);
        for (String id : FILTER_ORDER) {
            if (id.equals(trimmed)) {
                return id;
            }
        }
        return FILTER_NONE;
    }

    public static String cycleNextFilterPreset(String current) {
        String norm = normalizeFilterId(current);
        for (int i = 0; i < FILTER_ORDER.length; i++) {
            if (FILTER_ORDER[i].equals(norm)) {
                return FILTER_ORDER[(i + 1) % FILTER_ORDER.length];
            }
        }
        return FILTER_IOS_VIVID;
    }

    public static String filterDisplayName(String presetId, boolean vietnamese) {
        String id = normalizeFilterId(presetId);
        if (FILTER_IOS_VIVID.equals(id)) return vietnamese ? "iOS Sống động" : "iOS Vivid";
        if (FILTER_FUJI_CLASSIC.equals(id)) return "Fuji Classic";
        if (FILTER_GOLDEN_HOUR.equals(id)) return vietnamese ? "Hoàng hôn ấm" : "Golden Hour";
        if (FILTER_COOL_TOKYO.equals(id)) return "Cool Tokyo";
        if (FILTER_BW_NOIR.equals(id)) return vietnamese ? "Đen trắng Noir" : "B&W Noir";
        if (FILTER_PASTEL_DREAM.equals(id)) return "Pastel Dream";
        if (FILTER_KODAK_90S.equals(id)) return "Kodak 90s";
        if (FILTER_MOODY_NIGHT.equals(id)) return "Moody Night";
        if (FILTER_PEACH_GLOW.equals(id)) return "Peach Glow";
        if (FILTER_CPM35.equals(id)) return "CPM35 Film";
        if (FILTER_D_CLASSIC.equals(id)) return "D Classic";
        if (FILTER_GRD_R.equals(id)) return "GRD R";
        if (FILTER_SOFT_PINK.equals(id)) return vietnamese ? "Hồng Pastel" : "Soft Pink";
        if (FILTER_CINE_TEAL.equals(id)) return "CineTeal";
        if (FILTER_DISPOSABLE.equals(id)) return "Disposable 98";
        return vietnamese ? "Gốc (Tắt bộ lọc)" : "Original";
    }

    /**
     * Returns a 20-element 5x4 RGBA {@link ColorMatrix} array for {@code presetId}, or {@code null}
     * for {@link #FILTER_NONE}. Matrices are calibrated to avoid clipped highlights and harsh banding.
     */
    public static float[] getFilterColorMatrix(String presetId) {
        String id = normalizeFilterId(presetId);
        if (FILTER_IOS_VIVID.equals(id)) {
            return new float[]{
                    1.18f, -0.07f, -0.04f, 0f, 4f,
                    -0.05f, 1.16f, -0.04f, 0f, 3f,
                    -0.04f, -0.06f, 1.17f, 0f, 1f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_FUJI_CLASSIC.equals(id)) {
            return new float[]{
                    0.98f, 0.05f, -0.02f, 0f, 6f,
                    0.01f, 1.04f, 0.03f, 0f, 8f,
                    -0.02f, 0.05f, 0.96f, 0f, 10f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_GOLDEN_HOUR.equals(id)) {
            return new float[]{
                    1.14f, 0.06f, -0.02f, 0f, 10f,
                    0.02f, 1.03f, -0.01f, 0f, 4f,
                    -0.03f, -0.02f, 0.86f, 0f, -4f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_COOL_TOKYO.equals(id)) {
            return new float[]{
                    0.92f, 0.00f, 0.04f, 0f, -4f,
                    0.00f, 1.02f, 0.05f, 0f, 2f,
                    0.02f, 0.06f, 1.15f, 0f, 10f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_BW_NOIR.equals(id)) {
            return new float[]{
                    0.36f, 0.68f, 0.14f, 0f, -18f,
                    0.36f, 0.68f, 0.14f, 0f, -18f,
                    0.36f, 0.68f, 0.14f, 0f, -18f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_PASTEL_DREAM.equals(id)) {
            return new float[]{
                    0.96f, 0.08f, 0.04f, 0f, 18f,
                    0.04f, 0.96f, 0.06f, 0f, 16f,
                    0.06f, 0.06f, 0.98f, 0f, 22f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_KODAK_90S.equals(id)) {
            return new float[]{
                    1.08f, 0.10f, -0.05f, 0f, 12f,
                    0.02f, 1.02f, 0.02f, 0f, 10f,
                    -0.04f, 0.04f, 0.84f, 0f, 14f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_MOODY_NIGHT.equals(id)) {
            return new float[]{
                    1.02f, -0.04f, -0.02f, 0f, -14f,
                    -0.02f, 1.00f, 0.02f, 0f, -12f,
                    0.00f, 0.04f, 1.08f, 0f, -4f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_PEACH_GLOW.equals(id)) {
            return new float[]{
                    1.09f, 0.05f, 0.02f, 0f, 10f,
                    0.02f, 1.01f, 0.02f, 0f, 5f,
                    0.03f, 0.02f, 0.96f, 0f, 8f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_CPM35.equals(id)) {
            return new float[]{
                    1.11f, 0.07f, -0.04f, 0f, 9f,
                    0.02f, 1.03f, 0.01f, 0f, 7f,
                    -0.03f, 0.05f, 0.90f, 0f, 11f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_D_CLASSIC.equals(id)) {
            return new float[]{
                    1.15f, 0.04f, -0.05f, 0f, -4f,
                    0.00f, 1.09f, -0.02f, 0f, -3f,
                    -0.04f, 0.01f, 0.97f, 0f, -2f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_GRD_R.equals(id)) {
            return new float[]{
                    1.16f, -0.06f, -0.04f, 0f, -15f,
                    -0.05f, 1.15f, -0.03f, 0f, -14f,
                    -0.04f, -0.04f, 1.18f, 0f, -11f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_SOFT_PINK.equals(id)) {
            return new float[]{
                    1.07f, 0.06f, 0.04f, 0f, 14f,
                    0.02f, 0.96f, 0.04f, 0f, 9f,
                    0.05f, 0.03f, 1.02f, 0f, 15f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_CINE_TEAL.equals(id)) {
            return new float[]{
                    1.12f, 0.06f, -0.10f, 0f, -2f,
                    -0.02f, 1.04f, 0.04f, 0f, 0f,
                    -0.06f, 0.08f, 1.14f, 0f, 6f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        if (FILTER_DISPOSABLE.equals(id)) {
            return new float[]{
                    0.96f, 0.07f, -0.02f, 0f, 10f,
                    0.03f, 1.09f, 0.03f, 0f, 14f,
                    -0.02f, 0.06f, 0.92f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f,
            };
        }
        return null;
    }

    /**
     * Linearly interpolates a 20-element 5x4 ColorMatrix from Identity ({@code 0%}) to full
     * {@code fullMatrix} ({@code 100%}) so users can dial live filter intensity cleanly.
     */
    public static float[] blendColorMatrix(float[] fullMatrix, int intensityPct) {
        if (fullMatrix == null || fullMatrix.length != 20) {
            return fullMatrix;
        }
        int clamped = clamp(intensityPct, 0, 100);
        if (clamped <= 0) {
            return null;
        }
        if (clamped >= 100) {
            return fullMatrix;
        }
        float alpha = clamped / 100.0f;
        float[] out = new float[20];
        for (int i = 0; i < 20; i++) {
            out[i] = IDENTITY_MATRIX[i] + alpha * (fullMatrix[i] - IDENTITY_MATRIX[i]);
        }
        return out;
    }

    /**
     * Converts a 20-element row-major Android {@link ColorMatrix} (with [0..255] offsets) into a
     * 16-element OpenGL column-major 4x4 {@code uRgbMatrix} (with [0..1] offsets) matching
     * Media3's {@code gl_FragColor = uRgbMatrix * vec4(inputColor.rgb, 1.0)} shader contract.
     */
    public static float[] toOpenGlRgbMatrix4x4(float[] m) {
        if (m == null || m.length != 20) {
            return new float[]{
                    1f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f,
                    0f, 0f, 1f, 0f,
                    0f, 0f, 0f, 1f,
            };
        }
        return new float[]{
                // Col 0 (R input -> R, G, B, 0)
                m[0], m[5], m[10], 0f,
                // Col 1 (G input -> R, G, B, 0)
                m[1], m[6], m[11], 0f,
                // Col 2 (B input -> R, G, B, 0)
                m[2], m[7], m[12], 0f,
                // Col 3 (Constant translation normalized to [0..1], 1)
                m[4] / 255f, m[9] / 255f, m[14] / 255f, 1f,
        };
    }

    /** Subtle translucent tint overlay available as fallback if hardware layer paint is unavailable. */
    public static int getPreviewFallbackTintColor(String presetId) {
        String id = normalizeFilterId(presetId);
        if (FILTER_IOS_VIVID.equals(id)) return 0x14FFAA44;
        if (FILTER_FUJI_CLASSIC.equals(id)) return 0x1826A69A;
        if (FILTER_GOLDEN_HOUR.equals(id)) return 0x24FF9800;
        if (FILTER_COOL_TOKYO.equals(id)) return 0x2229B6F6;
        if (FILTER_BW_NOIR.equals(id)) return 0x2E1A1A1A;
        if (FILTER_PASTEL_DREAM.equals(id)) return 0x1FF8BBD0;
        if (FILTER_KODAK_90S.equals(id)) return 0x22D4A017;
        if (FILTER_MOODY_NIGHT.equals(id)) return 0x26102030;
        if (FILTER_PEACH_GLOW.equals(id)) return 0x1EFFAB91;
        if (FILTER_CPM35.equals(id)) return 0x20E6A84C;
        if (FILTER_D_CLASSIC.equals(id)) return 0x18D87A4A;
        if (FILTER_GRD_R.equals(id)) return 0x221E242B;
        if (FILTER_SOFT_PINK.equals(id)) return 0x20F48FB1;
        if (FILTER_CINE_TEAL.equals(id)) return 0x2200838F;
        if (FILTER_DISPOSABLE.equals(id)) return 0x2066BB6A;
        return 0;
    }

    /** Formats the retro film camera date string deterministically for unit tests and drawing. */
    public static String formatRetroDate(long epochMillis, String style, TimeZone tz) {
        Calendar cal = Calendar.getInstance(tz != null ? tz : TimeZone.getDefault(), Locale.US);
        cal.setTimeInMillis(epochMillis);
        int yearFull = cal.get(Calendar.YEAR);
        int year2 = yearFull % 100;
        int month = cal.get(Calendar.MONTH) + 1;
        int day = cal.get(Calendar.DAY_OF_MONTH);
        int hour = cal.get(Calendar.HOUR_OF_DAY);
        int minute = cal.get(Calendar.MINUTE);

        if (STAMP_DD_MM_YY.equals(style)) {
            return String.format(Locale.US, "%02d.%02d.%02d", day, month, year2);
        }
        if (STAMP_DATETIME.equals(style)) {
            return String.format(Locale.US, "'%02d %02d %02d  %02d:%02d", year2, month, day, hour, minute);
        }
        if (STAMP_MINIMAL_WHITE.equals(style)) {
            return String.format(Locale.US, "%04d.%02d.%02d", yearFull, month, day);
        }
        // Default classic 90s quartz date-back format: '26 12 06
        return String.format(Locale.US, "'%02d %02d %02d", year2, month, day);
    }

    /**
     * Returns {@code true} when a non-square image is about to be center-cropped into a 1:1 square
     * (Locket's gallery Moment import path). Already-square images and non-square crops pass
     * through untouched.
     */
    public static boolean shouldApplyNoCropSquareFit(int srcW, int srcH, double cropW, double cropH) {
        if (srcW <= 0 || srcH <= 0 || cropW <= 0.0 || cropH <= 0.0) {
            return false;
        }
        int minDim = Math.min(srcW, srcH);
        int aspectDiff = Math.abs(srcW - srcH);
        if (aspectDiff <= Math.max(4, Math.round(minDim * 0.04f))) {
            return false;
        }
        double cropMin = Math.min(cropW, cropH);
        boolean isSquareCrop = Math.abs(cropW - cropH) <= Math.max(4.0, cropMin * 0.03);
        if (!isSquareCrop) {
            return false;
        }
        return cropW < (srcW - 4.0) || cropH < (srcH - 4.0);
    }

    /**
     * Computes foreground destination rect {@code [left, top, right, bottom]} for placing a
     * {@code srcW x srcH} image uncropped inside a {@code canvasSize x canvasSize} square.
     */
    public static float[] computeNoCropForegroundRect(int srcW, int srcH, int canvasSize, String style) {
        if (srcW <= 0 || srcH <= 0 || canvasSize <= 0) {
            return new float[]{0f, 0f, 0f, 0f};
        }
        boolean polaroid = FIT_POLAROID_WHITE.equals(style)
                || FIT_POLAROID_BLACK.equals(style)
                || FIT_POLAROID_DATE.equals(style);
        boolean cinema = FIT_CINEMA_MATTE.equals(style);
        float padSide = polaroid ? canvasSize * 0.055f : (cinema ? canvasSize * 0.032f : 0f);
        float padTop = polaroid ? canvasSize * 0.055f : (cinema ? canvasSize * 0.032f : 0f);
        float padBottom = polaroid ? canvasSize * 0.135f : (cinema ? canvasSize * 0.032f : 0f);

        float availW = Math.max(1f, canvasSize - padSide * 2f);
        float availH = Math.max(1f, canvasSize - padTop - padBottom);
        float scale = Math.min(availW / (float) srcW, availH / (float) srcH);
        float drawW = srcW * scale;
        float drawH = srcH * scale;
        float left = padSide + (availW - drawW) * 0.5f;
        float top = padTop + (availH - drawH) * 0.5f;
        return new float[]{left, top, left + drawW, top + drawH};
    }

    static String extractFileNameKey(String pathOrUri) {
        if (pathOrUri == null || pathOrUri.isEmpty()) {
            return "";
        }
        String s = pathOrUri;
        int q = s.indexOf('?');
        if (q >= 0) {
            s = s.substring(0, q);
        }
        int slash = s.lastIndexOf('/');
        return slash >= 0 && slash + 1 < s.length() ? s.substring(slash + 1) : s;
    }

    // =========================================================================
    // Live Viewfinder GPU Preview Integration
    // =========================================================================

    /**
     * Called by {@code LiveCameraFiltersPatch} DEX hook on Nitro Camera {@code HybridPreviewView}
     * to prefer {@code COMPATIBLE} ({@link TextureView}) mode so live 120 fps GPU
     * {@link TextureView#setLayerPaint(Paint)} color filters work instantaneously across Android
     * 8–15 without camera rebind flicker or Adreno Vulkan {@code RenderEffect} blanking.
     */
    public static boolean shouldUseCompatiblePreviewMode() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.LIVE_CAMERA_FILTERS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.LIVE_CAMERA_FILTERS);
    }

    /**
     * Returns the currently active filter preset ID, honoring separate Front-Camera override via
     * {@link LocketCameraProController#resolveEffectiveFilterPreset(String)} when
     * {@link LocketPatchFeature#CAMERA_EXPOSURE_FOCUS} is active and the selfie lens is open.
     */
    public static String getActiveFilterPreset() {
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.LIVE_CAMERA_FILTERS)
                || !LocketPatchesSettings.isActive(LocketPatchFeature.LIVE_CAMERA_FILTERS)) {
            return FILTER_NONE;
        }
        String primary = LocketPatchesSettings.getOptionString(LocketPatchOption.CAMERA_FILTER_PRESET);
        return LocketCameraProController.resolveEffectiveFilterPreset(primary);
    }

    /**
     * Builds a canonical cache key for the live viewfinder filter state ({@code "none"} or
     * {@code "<preset>@<intensity>"}) so redundant GPU layer-paint assignments are skipped.
     */
    static String buildLiveFilterKey(String presetId, int intensityPct) {
        String norm = normalizeFilterId(presetId);
        int clamped = clamp(intensityPct, 0, 100);
        if (FILTER_NONE.equals(norm) || clamped <= 0) {
            return FILTER_NONE;
        }
        return norm + "@" + clamped;
    }

    /**
     * Fast non-mutating check called from {@link LocketGridDrawable#draw(Canvas)} to detect a newly
     * added CameraX {@link TextureView} child (or a filter/pause state change) without touching
     * {@code ViewGroup.setOnHierarchyChangeListener}. Posts {@link #applyLivePreviewFilter(View)}
     * at most once per {@code (previewView, desiredKey)} transition.
     */
    public static void syncLivePreviewFilterAsync(final View previewView) {
        if (previewView == null) {
            return;
        }
        String preset = getActiveFilterPreset();
        int intensity = LocketPatchesSettings.getOptionInt(LocketPatchOption.CAMERA_FILTER_INTENSITY_PCT);
        final String desiredKey = buildLiveFilterKey(preset, intensity);
        if (!hasUnsyncedTextureView(previewView, desiredKey)) {
            return;
        }
        synchronized (FILTER_SYNC_LOCK) {
            if (desiredKey.equals(PENDING_FILTER_SYNC_KEYS.get(previewView))) {
                return;
            }
            PENDING_FILTER_SYNC_KEYS.put(previewView, desiredKey);
        }
        previewView.post(() -> applyLivePreviewFilter(previewView));
    }

    private static boolean hasUnsyncedTextureView(View view, String desiredKey) {
        if (view == null) {
            return false;
        }
        if (view instanceof TextureView) {
            String applied;
            synchronized (FILTER_SYNC_LOCK) {
                applied = APPLIED_FILTER_KEYS.get((TextureView) view);
            }
            if (applied == null) {
                return !FILTER_NONE.equals(desiredKey);
            }
            return !desiredKey.equals(applied);
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (hasUnsyncedTextureView(vg.getChildAt(i), desiredKey)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Applies (or clears) the live GPU {@link ColorMatrixColorFilter} onto {@code previewView}'s
     * child {@link TextureView} via {@link TextureView#setLayerPaint(Paint)}.
     *
     * <p>Using {@code setLayerPaint} composites the color matrix directly in HWUI's
     * {@code TextureLayer} pass rather than forcing an intermediate offscreen {@code RenderEffect}
     * FBO copy, avoiding the Qualcomm Adreno / Android 15 Vulkan bug where
     * {@code TextureView.setRenderEffect()} blanks external YUV camera textures to black.
     * Never mutates {@code previewView} itself so {@link LocketGridDrawable} HUD overlays stay
     * crisp and untinted.
     */
    public static void applyLivePreviewFilter(View previewView) {
        if (previewView == null) {
            return;
        }
        String preset = getActiveFilterPreset();
        int intensity = LocketPatchesSettings.getOptionInt(LocketPatchOption.CAMERA_FILTER_INTENSITY_PCT);
        String desiredKey = buildLiveFilterKey(preset, intensity);
        synchronized (FILTER_SYNC_LOCK) {
            PENDING_FILTER_SYNC_KEYS.remove(previewView);
        }
        float[] rawMatrix = FILTER_NONE.equals(desiredKey) ? null : getFilterColorMatrix(preset);
        float[] matrix = rawMatrix != null ? blendColorMatrix(rawMatrix, intensity) : null;
        Paint layerPaint = null;
        if (matrix != null) {
            layerPaint = new Paint();
            layerPaint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(matrix)));
        }
        applyLayerPaintToTextureViews(previewView, layerPaint, desiredKey);
    }

    private static void applyLayerPaintToTextureViews(View view, Paint layerPaint, String desiredKey) {
        if (view == null) {
            return;
        }
        if (view instanceof TextureView) {
            TextureView tv = (TextureView) view;
            synchronized (FILTER_SYNC_LOCK) {
                String applied = APPLIED_FILTER_KEYS.get(tv);
                if (desiredKey.equals(applied) || (applied == null && layerPaint == null)) {
                    APPLIED_FILTER_KEYS.put(tv, desiredKey);
                    return;
                }
            }
            try {
                tv.setLayerPaint(layerPaint);
                tv.invalidate();
                synchronized (FILTER_SYNC_LOCK) {
                    APPLIED_FILTER_KEYS.put(tv, desiredKey);
                }
            } catch (RuntimeException ex) {
                LocketPatchesLogger.warn("PhotoFilter", "setLayerPaint failed: " + ex.getMessage());
            }
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyLayerPaintToTextureViews(vg.getChildAt(i), layerPaint, desiredKey);
            }
        }
    }

    // =========================================================================
    // Native Photo Capture & Gallery Processing Hooks
    // =========================================================================

    /**
     * Hooked from Nitro Image's {@code saveToFile(Bitmap, String, ImageFormat, int)}.
     * Bakes the active Live Camera Filter, Pro-Mist, Archival Frame, and Retro Film Date Stamp into
     * camera snapshots once and records the temp filename so downstream {@code expo-image-manipulator}
     * never double-applies.
     */
    public static Bitmap processCameraSnapshot(Bitmap src, String outputPath) {
        if (src == null || src.isRecycled()) {
            return src;
        }
        String key = extractFileNameKey(outputPath);
        if (!key.isEmpty()) {
            synchronized (PATH_LOCK) {
                if (PROCESSED_CAMERA_NAMES.size() >= MAX_PROCESSED_PATHS) {
                    String oldest = PROCESSED_CAMERA_NAMES.iterator().next();
                    PROCESSED_CAMERA_NAMES.remove(oldest);
                }
                PROCESSED_CAMERA_NAMES.add(key);
            }
        }
        return applyActiveEffects(src, "camera", true, true);
    }

    /**
     * Hooked from {@code expo-image-manipulator}'s URI context loader.
     * Flags whether the incoming image is a Nitro Camera temp file already processed at capture time.
     */
    public static void recordManipulatorSourceUri(Uri uri) {
        String key = uri != null ? extractFileNameKey(uri.toString()) : "";
        long now = safeUptimeMillis();
        synchronized (PATH_LOCK) {
            lastManipulatorIsProcessedCamera = !key.isEmpty() && PROCESSED_CAMERA_NAMES.contains(key);
            lastManipulatorRecordedMs = now;
        }
    }

    private static boolean isRecentProcessedCameraSource() {
        long now = safeUptimeMillis();
        synchronized (PATH_LOCK) {
            if (!lastManipulatorIsProcessedCamera) {
                return false;
            }
            if ((now - lastManipulatorRecordedMs) > CAMERA_SOURCE_TTL_MS) {
                lastManipulatorIsProcessedCamera = false;
                return false;
            }
            return true;
        }
    }

    private static boolean consumeRecentProcessedCameraSource() {
        long now = safeUptimeMillis();
        synchronized (PATH_LOCK) {
            if (!lastManipulatorIsProcessedCamera) {
                return false;
            }
            lastManipulatorIsProcessedCamera = false;
            return (now - lastManipulatorRecordedMs) <= CAMERA_SOURCE_TTL_MS;
        }
    }

    /**
     * Hooked at the entry of {@code expo-image-manipulator}'s {@code CropTransformer.transform(Bitmap)}.
     * When No-Crop Blur Fit / Polaroid is active on a non-square gallery photo, returns the full
     * uncropped 1:1 framed image (with active Filter &amp; Date Stamp already baked) so the caller
     * bypasses the destructive square crop. Returns {@code null} to let stock cropping proceed.
     */
    public static Bitmap interceptCropAndProcess(Bitmap src, double cropW, double cropH) {
        if (src == null || src.isRecycled()) {
            return null;
        }
        if (isRecentProcessedCameraSource()) {
            return null;
        }
        if (cropW > 0.0 && cropH > 0.0 && Math.max(cropW, cropH) <= MAX_AVATAR_CROP_PX) {
            return null;
        }
        if (shouldSkipNonMomentCrop()) {
            return null;
        }
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.NO_CROP_GALLERY_FIT)
                || !LocketPatchesSettings.isActive(LocketPatchFeature.NO_CROP_GALLERY_FIT)) {
            return null;
        }
        int origW = src.getWidth();
        int origH = src.getHeight();
        if (!shouldApplyNoCropSquareFit(origW, origH, cropW, cropH)) {
            return null;
        }
        Bitmap bounded = null;
        Bitmap result = null;
        try {
            bounded = ensureSoftwareReadableBounded(src, MAX_NO_CROP_CANVAS_PX);
            if (bounded == null || bounded.isRecycled()) {
                return null;
            }
            int bw = bounded.getWidth();
            int bh = bounded.getHeight();
            String style = LocketPatchesSettings.getOptionString(LocketPatchOption.NO_CROP_FIT_STYLE);
            boolean framedStyle = FIT_POLAROID_WHITE.equals(style)
                    || FIT_POLAROID_BLACK.equals(style)
                    || FIT_POLAROID_DATE.equals(style)
                    || FIT_CINEMA_MATTE.equals(style);
            if (framedStyle) {
                Bitmap gradedSrc = applyFilterAndFilmOnly(bounded, "gallery_nocrop_fg");
                try {
                    result = buildNoCropSquareBitmap(gradedSrc, style);
                } finally {
                    if (gradedSrc != bounded && gradedSrc != src && gradedSrc != null && !gradedSrc.isRecycled()) {
                        gradedSrc.recycle();
                    }
                }
                if (result == null) {
                    return null;
                }
                boolean stampActive = LocketPatchesSettings.isApplied(LocketPatchFeature.RETRO_DATE_STAMP)
                        && LocketPatchesSettings.isActive(LocketPatchFeature.RETRO_DATE_STAMP);
                if (stampActive && !FIT_POLAROID_DATE.equals(style)) {
                    float[] fg = computeNoCropForegroundRect(bw, bh, result.getWidth(), style);
                    Canvas c = new Canvas(result);
                    c.save();
                    c.translate(fg[0], fg[1]);
                    String stampStyle = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_STYLE);
                    String stampPos = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_POSITION);
                    String stampColor = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_COLOR);
                    drawRetroDateStamp(
                            c,
                            Math.max(1, Math.round(fg[2] - fg[0])),
                            Math.max(1, Math.round(fg[3] - fg[1])),
                            stampStyle,
                            stampPos,
                            stampColor,
                            System.currentTimeMillis()
                    );
                    c.restore();
                }
            } else {
                Bitmap fitted = buildNoCropSquareBitmap(bounded, style);
                if (fitted == null) {
                    return null;
                }
                result = applyActiveFilterAndDateStamp(fitted, "gallery_nocrop");
                if (result != fitted && !fitted.isRecycled()) {
                    fitted.recycle();
                }
            }
            LocketPatchesLogger.info("PhotoProcessor",
                    "Applied No-Crop (" + style + ") to " + origW + "x" + origH
                            + " -> " + result.getWidth() + "x" + result.getHeight());
            return result;
        } catch (Throwable t) {
            if (result != null && result != src && result != bounded && !result.isRecycled()) {
                result.recycle();
            }
            result = null;
            LocketPatchesLogger.warn("PhotoProcessor", "No-Crop fit fallback to stock crop: " + t.getMessage());
            return null;
        } finally {
            if (bounded != null && bounded != src && bounded != result && !bounded.isRecycled()) {
                bounded.recycle();
            }
        }
    }

    /**
     * Hooked right before {@code CropTransformer.transform(Bitmap)} returns on normal square crops.
     * Applies active Live Camera Filter and Retro Date Stamp to gallery imports (skipping already-
     * processed camera snapshots and avatar/profile/chat icon crops).
     */
    public static Bitmap postProcessCroppedMoment(Bitmap cropped) {
        if (cropped == null || cropped.isRecycled()) {
            return cropped;
        }
        if (consumeRecentProcessedCameraSource()) {
            return cropped;
        }
        if (Math.max(cropped.getWidth(), cropped.getHeight()) <= MAX_AVATAR_CROP_PX) {
            return cropped;
        }
        if (shouldSkipNonMomentCrop()) {
            return cropped;
        }
        return applyActiveFilterAndDateStamp(cropped, "gallery_crop");
    }

    private static boolean shouldSkipNonMomentCrop() {
        if (isInChatScreenSafe()) {
            return true;
        }
        return hasAndroidMainLooper() && !LocketGridDrawable.hasAnyAttachedPreview();
    }

    private static boolean hasAndroidMainLooper() {
        try {
            return Looper.getMainLooper() != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isInChatScreenSafe() {
        try {
            Method m = chatScreenCheckMethod;
            if (!chatScreenMethodProbed) {
                try {
                    m = LocketAppLock.class.getMethod("isInChatScreen");
                } catch (NoSuchMethodException fallback) {
                    m = LocketAppLock.class.getDeclaredMethod("isInChatArea");
                    m.setAccessible(true);
                }
                chatScreenCheckMethod = m;
                chatScreenMethodProbed = true;
            }
            if (m == null) {
                return false;
            }
            Object res = m.invoke(null);
            return res instanceof Boolean && ((Boolean) res).booleanValue();
        } catch (Throwable ignored) {
            chatScreenMethodProbed = true;
            return false;
        }
    }

    private static Bitmap ensureSoftwareReadable(Bitmap src) {
        if (src == null || src.isRecycled()) {
            return src;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && src.getConfig() == Bitmap.Config.HARDWARE) {
            Bitmap copy = src.copy(Bitmap.Config.ARGB_8888, false);
            return copy != null ? copy : src;
        }
        return src;
    }

    static Bitmap ensureSoftwareReadableBounded(Bitmap src, int maxEdgePx) {
        if (src == null || src.isRecycled()) {
            return src;
        }
        Bitmap readable = ensureSoftwareReadable(src);
        if (readable == null || readable.isRecycled() || maxEdgePx <= 0) {
            return readable;
        }
        int w = readable.getWidth();
        int h = readable.getHeight();
        int longest = Math.max(w, h);
        if (longest <= maxEdgePx || w <= 0 || h <= 0) {
            return readable;
        }
        float scale = (float) maxEdgePx / (float) longest;
        int targetW = Math.max(1, Math.round(w * scale));
        int targetH = Math.max(1, Math.round(h * scale));
        Bitmap scaled = Bitmap.createScaledBitmap(readable, targetW, targetH, true);
        if (scaled != null && scaled != readable && readable != src && !readable.isRecycled()) {
            readable.recycle();
        }
        return scaled != null ? scaled : readable;
    }

    private static Bitmap applyFilterAndFilmOnly(Bitmap src, String sourceTag) {
        return applyActiveEffects(src, sourceTag, false, true);
    }

    private static Bitmap applyActiveFilterAndDateStamp(Bitmap src, String sourceTag) {
        return applyActiveEffects(src, sourceTag, true, true);
    }

    /** Package bridge used by {@link LocketPhotoboothDialog} to grade each collage slot cleanly without a duplicate date stamp. */
    static Bitmap applyExternalEffectsIfEnabled(Bitmap src) {
        if (src == null) {
            return null;
        }
        return applyActiveEffects(src, "photobooth", false, true);
    }

    private static Bitmap applyActiveEffects(
            Bitmap src,
            String sourceTag,
            boolean allowDateStamp,
            boolean allowColorMatrix
    ) {
        String filterId = getActiveFilterPreset();
        float[] rawMatrix = allowColorMatrix ? getFilterColorMatrix(filterId) : null;
        int intensity = LocketPatchesSettings.getOptionInt(LocketPatchOption.CAMERA_FILTER_INTENSITY_PCT);
        float[] filterMatrix = rawMatrix != null ? blendColorMatrix(rawMatrix, intensity) : null;
        boolean filtersFeatureActive = LocketPatchesSettings.isApplied(LocketPatchFeature.LIVE_CAMERA_FILTERS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.LIVE_CAMERA_FILTERS);
        String filmEffect = filtersFeatureActive
                ? LocketPatchesSettings.getOptionString(LocketPatchOption.CAMERA_FILM_EFFECT)
                : FILM_EFFECT_OFF;
        boolean hasFilmEffect = FILM_EFFECT_VIGNETTE.equals(filmEffect)
                || FILM_EFFECT_GRAIN.equals(filmEffect)
                || FILM_EFFECT_ANALOG.equals(filmEffect);
        boolean proStudioActive = LocketPatchesSettings.isApplied(LocketPatchFeature.PRO_CAMERA_STUDIO)
                && LocketPatchesSettings.isActive(LocketPatchFeature.PRO_CAMERA_STUDIO);
        String proMistMode = proStudioActive
                ? LocketPatchesSettings.getOptionString(LocketPatchOption.PRO_MIST_BLOOM)
                : "off";
        boolean hasProMist = "mist_1_8".equals(proMistMode)
                || "mist_1_4".equals(proMistMode)
                || "mist_1_2".equals(proMistMode);
        String archivalFrame = proStudioActive && allowDateStamp && !"photobooth".equals(sourceTag)
                ? LocketPatchesSettings.getOptionString(LocketPatchOption.ARCHIVAL_CAMERA_FRAME)
                : "off";
        boolean hasArchivalFrame = "leica_white".equals(archivalFrame)
                || "leica_black".equals(archivalFrame)
                || "film_35mm".equals(archivalFrame);
        boolean stampActive = allowDateStamp
                && LocketPatchesSettings.isApplied(LocketPatchFeature.RETRO_DATE_STAMP)
                && LocketPatchesSettings.isActive(LocketPatchFeature.RETRO_DATE_STAMP);

        if (filterMatrix == null && !hasFilmEffect && !hasProMist && !hasArchivalFrame && !stampActive) {
            return src;
        }
        Bitmap readable = ensureSoftwareReadable(src);
        Bitmap out = null;
        try {
            int w = readable.getWidth();
            int h = readable.getHeight();
            if (w <= 0 || h <= 0) {
                return src;
            }
            out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            if (filterMatrix != null) {
                paint.setColorFilter(new ColorMatrixColorFilter(new ColorMatrix(filterMatrix)));
            }
            canvas.drawBitmap(readable, 0f, 0f, paint);

            if (hasProMist) {
                applyProMistBloom(out, canvas, proMistMode);
            }

            if (hasFilmEffect) {
                applyAnalogFilmEffects(out, canvas, filmEffect);
            }

            if (stampActive) {
                String stampStyle = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_STYLE);
                String stampPos = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_POSITION);
                String stampColor = LocketPatchesSettings.getOptionString(LocketPatchOption.DATE_STAMP_COLOR);
                drawRetroDateStamp(canvas, w, h, stampStyle, stampPos, stampColor, System.currentTimeMillis());
            }

            if (hasArchivalFrame) {
                Bitmap framed = applyArchivalCameraFrame(out, archivalFrame);
                if (framed != null && framed != out) {
                    out.recycle();
                    out = framed;
                }
            }

            LocketPatchesLogger.debug("PhotoProcessor",
                    "Processed " + sourceTag + " " + w + "x" + h
                            + " (filter=" + filterId + "@" + intensity + "%, film=" + filmEffect
                            + ", mist=" + proMistMode + ", frame=" + archivalFrame + ", stamp=" + stampActive + ")");
            return out;
        } catch (Throwable t) {
            if (out != null && !out.isRecycled()) {
                out.recycle();
            }
            LocketPatchesLogger.warn("PhotoProcessor", "Effect render failed, keeping original: " + t.getMessage());
            return src;
        } finally {
            if (readable != src && readable != null && !readable.isRecycled()) {
                readable.recycle();
            }
        }
    }

    /**
     * Optical Tiffen Pro-Mist highlight halation / dreamy soft-glow bloom: extracts bright highlights
     * on a fast 128px working buffer, blurs smoothly, and blends via {@link PorterDuff.Mode#SCREEN}.
     */
    private static void applyProMistBloom(Bitmap out, Canvas canvas, String mode) {
        int w = out.getWidth();
        int h = out.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        int alpha;
        int threshold;
        int blurRadius;
        if ("mist_1_2".equals(mode)) {
            alpha = 148;
            threshold = 145;
            blurRadius = 7;
        } else if ("mist_1_4".equals(mode)) {
            alpha = 104;
            threshold = 162;
            blurRadius = 6;
        } else {
            alpha = 68;
            threshold = 178;
            blurRadius = 5;
        }
        int tiny = 128;
        Bitmap small = Bitmap.createScaledBitmap(out, tiny, tiny, true);
        try {
            int[] px = new int[tiny * tiny];
            small.getPixels(px, 0, tiny, 0, 0, tiny, tiny);
            for (int i = 0; i < px.length; i++) {
                int c = px[i];
                int r = (c >>> 16) & 0xFF;
                int g = (c >>> 8) & 0xFF;
                int b = c & 0xFF;
                int luma = (r * 77 + g * 150 + b * 29) >>> 8;
                if (luma <= threshold) {
                    px[i] = 0xFF000000;
                } else {
                    float boost = (luma - threshold) / (float) Math.max(1, 255 - threshold);
                    int nr = Math.min(255, Math.round(r * boost * 1.15f));
                    int ng = Math.min(255, Math.round(g * boost * 1.10f));
                    int nb = Math.min(255, Math.round(b * boost * 1.05f));
                    px[i] = 0xFF000000 | (nr << 16) | (ng << 8) | nb;
                }
            }
            int[] tmp = new int[px.length];
            for (int pass = 0; pass < 2; pass++) {
                boxBlurHorizontal(px, tmp, tiny, tiny, blurRadius);
                boxBlurVertical(tmp, px, tiny, tiny, blurRadius);
            }
            Bitmap bloom = Bitmap.createBitmap(px, tiny, tiny, Bitmap.Config.ARGB_8888);
            try {
                Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                bp.setAlpha(alpha);
                bp.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SCREEN));
                canvas.drawBitmap(bloom, null, new Rect(0, 0, w, h), bp);
            } finally {
                if (!bloom.isRecycled()) {
                    bloom.recycle();
                }
            }
        } finally {
            if (small != out && small != null && !small.isRecycled()) {
                small.recycle();
            }
        }
    }

    /**
     * Wraps a square Moment bitmap inside an authentic Leica archival border (with red dot &amp; focal
     * metadata) or a 35mm Kodak Portra film strip with sprocket perforations.
     */
    private static Bitmap applyArchivalCameraFrame(Bitmap src, String frameMode) {
        int w = src.getWidth();
        int h = src.getHeight();
        int size = Math.max(w, h);
        if (size <= 0) {
            return src;
        }
        Bitmap framed = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(framed);
        Paint imgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

        if ("film_35mm".equals(frameMode)) {
            c.drawColor(0xFF0C0C0E);
            float sideRail = size * 0.105f;
            float imgLeft = sideRail;
            float imgRight = size - sideRail;
            float imgTop = size * 0.058f;
            float imgBottom = size - size * 0.032f;
            RectF dst = new RectF(imgLeft, imgTop, imgRight, imgBottom);
            c.drawBitmap(src, null, dst, imgPaint);

            Paint holePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            holePaint.setColor(0xFFEAE6DF);
            float holeW = sideRail * 0.44f;
            float holeH = size * 0.054f;
            float holeR = holeW * 0.22f;
            // Place 6 perforations evenly along the flat vertical side rails [14.5%..85.5%]
            // so Locket's large 16%-radius rounded card corners never clip the outer sprocket holes.
            int holes = 6;
            float topCy = size * 0.145f;
            float bottomCy = size * 0.855f;
            float step = (bottomCy - topCy) / (float) (holes - 1);
            for (int i = 0; i < holes; i++) {
                float cy = topCy + step * i;
                c.drawRoundRect(new RectF(sideRail * 0.28f, cy - holeH * 0.5f, sideRail * 0.28f + holeW, cy + holeH * 0.5f), holeR, holeR, holePaint);
                c.drawRoundRect(new RectF(size - sideRail * 0.28f - holeW, cy - holeH * 0.5f, size - sideRail * 0.28f, cy + holeH * 0.5f), holeR, holeR, holePaint);
            }
            Paint markPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
            markPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            markPaint.setColor(0xD9FFA62B);
            markPaint.setTextSize(Math.max(11f, size * 0.017f));
            markPaint.setTextAlign(Paint.Align.CENTER);
            c.drawText("KODAK PORTRA 400   \u2022   36A   \u2022   " + formatRetroDate(System.currentTimeMillis(), STAMP_MINIMAL_WHITE, TimeZone.getDefault()),
                    size * 0.5f, imgTop * 0.68f, markPaint);
            return framed;
        }

        boolean dark = "leica_black".equals(frameMode);
        c.drawColor(dark ? 0xFF0E0E11 : 0xFFFAF9F6);
        float padSide = size * 0.052f;
        float headerH = size * 0.125f;
        float padBottom = size * 0.052f;
        RectF dst = new RectF(padSide, headerH, size - padSide, size - padBottom);
        c.drawBitmap(src, null, dst, imgPaint);

        Paint hairline = new Paint(Paint.ANTI_ALIAS_FLAG);
        hairline.setStyle(Paint.Style.STROKE);
        hairline.setStrokeWidth(Math.max(1f, size * 0.0018f));
        hairline.setColor(dark ? 0x26FFFFFF : 0x1E000000);
        c.drawRect(dst, hairline);

        float headerCy = headerH * 0.54f;
        Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        dotPaint.setColor(0xFFE31D2B);
        float dotR = size * 0.016f;
        float dotCx = padSide + dotR * 1.4f;
        c.drawCircle(dotCx, headerCy, dotR, dotPaint);

        Paint brandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        brandPaint.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
        brandPaint.setColor(dark ? 0xF2FFFFFF : 0xF2141416);
        brandPaint.setTextSize(Math.max(14f, size * 0.024f));
        brandPaint.setLetterSpacing(0.08f);
        c.drawText("LEICA  \u2022  LOCKET", dotCx + dotR * 2.0f, headerCy + size * 0.008f, brandPaint);

        Paint metaPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        metaPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL));
        metaPaint.setColor(dark ? 0x99FFFFFF : 0x99333338);
        metaPaint.setTextSize(Math.max(11f, size * 0.017f));
        metaPaint.setTextAlign(Paint.Align.RIGHT);
        String dateStr = formatRetroDate(System.currentTimeMillis(), STAMP_MINIMAL_WHITE, TimeZone.getDefault());
        c.drawText("24mm  f/1.8  \u2022  " + dateStr, size - padSide, headerCy + size * 0.006f, metaPaint);
        return framed;
    }

    /** Renders optional 35mm luminance grain and/or optical darkroom vignette onto {@code out}. */
    private static void applyAnalogFilmEffects(Bitmap out, Canvas canvas, String effectMode) {
        int w = out.getWidth();
        int h = out.getHeight();
        boolean doGrain = FILM_EFFECT_GRAIN.equals(effectMode) || FILM_EFFECT_ANALOG.equals(effectMode);
        boolean doVignette = FILM_EFFECT_VIGNETTE.equals(effectMode) || FILM_EFFECT_ANALOG.equals(effectMode);

        if (doGrain && w > 0 && h > 0) {
            int tileSize = 128;
            int[] grainPixels = new int[tileSize * tileSize];
            long now = System.nanoTime();
            int seed = (int) (0x517CC1B7L ^ (w * 31L + h) ^ now ^ (now >>> 32));
            if (seed == 0) {
                seed = 0x517CC1B7;
            }
            for (int i = 0; i < grainPixels.length; i++) {
                seed ^= (seed << 13);
                seed ^= (seed >>> 17);
                seed ^= (seed << 5);
                int n = (seed & 0xFF);
                if (n > 152) {
                    int alpha = ((n - 152) * 28) / 103;
                    grainPixels[i] = (alpha << 24) | 0x00FFFFFF;
                } else if (n < 104) {
                    int alpha = ((104 - n) * 28) / 104;
                    grainPixels[i] = (alpha << 24);
                } else {
                    grainPixels[i] = 0;
                }
            }
            Bitmap grainBmp = Bitmap.createBitmap(grainPixels, tileSize, tileSize, Bitmap.Config.ARGB_8888);
            try {
                Paint gp = new Paint();
                gp.setShader(new BitmapShader(grainBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
                canvas.drawRect(0f, 0f, w, h, gp);
            } finally {
                if (!grainBmp.isRecycled()) {
                    grainBmp.recycle();
                }
            }
        }

        if (doVignette && w > 0 && h > 0) {
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float radius = (float) Math.hypot(cx, cy);
            RadialGradient grad = new RadialGradient(
                    cx, cy, Math.max(1f, radius),
                    new int[]{0x00000000, 0x00000000, 0x42000000, 0x8A000000},
                    new float[]{0f, 0.54f, 0.84f, 1.0f},
                    Shader.TileMode.CLAMP
            );
            Paint vp = new Paint(Paint.ANTI_ALIAS_FLAG);
            vp.setShader(grad);
            canvas.drawRect(0f, 0f, w, h, vp);
        }
    }

    // =========================================================================
    // Retro Film Date Stamp Renderer
    // =========================================================================

    static void drawRetroDateStamp(Canvas canvas, int width, int height, String style, long epochMillis) {
        drawRetroDateStamp(canvas, width, height, style, POS_BOTTOM_RIGHT, COLOR_AMBER, epochMillis);
    }

    static void drawRetroDateStamp(
            Canvas canvas,
            int width,
            int height,
            String style,
            String position,
            String colorPreset,
            long epochMillis
    ) {
        String text = formatRetroDate(epochMillis, style, TimeZone.getDefault());
        float minDim = Math.min(width, height);
        boolean minimalTypography = STAMP_MINIMAL_WHITE.equals(style);
        boolean crispWhiteColor = COLOR_WHITE.equals(colorPreset)
                || (minimalTypography && (colorPreset == null || colorPreset.isEmpty()));

        boolean left = POS_BOTTOM_LEFT.equals(position) || POS_TOP_LEFT.equals(position);
        boolean top = POS_TOP_LEFT.equals(position) || POS_TOP_RIGHT.equals(position);

        // Keep date digits inside Locket's large squircle rounded-corner safe zone (6.8% X / 5.6% Y
        // clears the 16%-radius corner mask by >38px on 1220px cards) while staying compact enough
        // that the centered floating caption pill ("Add a message") never overlaps bottom corners.
        float textSize = Math.max(
                15f,
                minDim * (top
                        ? (minimalTypography ? 0.034f : 0.040f)
                        : (minimalTypography ? 0.028f : 0.031f))
        );
        float marginX = minDim * 0.068f;
        float marginY = minDim * 0.056f;

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        paint.setTextSize(textSize);
        paint.setTextAlign(left ? Paint.Align.LEFT : Paint.Align.RIGHT);
        paint.setLetterSpacing(top ? (minimalTypography ? 0.07f : 0.12f) : (minimalTypography ? 0.03f : 0.05f));

        float x = left ? marginX : (width - marginX);
        float y = top ? (marginY + textSize) : (height - marginY);

        if (crispWhiteColor) {
            paint.setShadowLayer(Math.min(25f, textSize * 0.18f), 0f, textSize * 0.05f, 0xCC000000);
            paint.setColor(0xF0FFFFFF);
            canvas.drawText(text, x, y, paint);
            return;
        }

        int haloColor;
        int midColor;
        int coreColor;
        if (COLOR_GOLD.equals(colorPreset)) {
            haloColor = 0x66D48800;
            midColor = 0xD9FFB800;
            coreColor = 0xFFFFF1B8;
        } else if (COLOR_RED.equals(colorPreset)) {
            haloColor = 0x66C8001E;
            midColor = 0xD9FF2B45;
            coreColor = 0xFFFFC1C8;
        } else if (COLOR_CYAN.equals(colorPreset)) {
            haloColor = 0x660097A7;
            midColor = 0xD900E5FF;
            coreColor = 0xFFD6FBFF;
        } else {
            haloColor = 0x66FF2A00;
            midColor = 0xD9FF7A1A;
            coreColor = 0xFFFFD88A;
        }

        paint.setColor(haloColor);
        paint.setShadowLayer(Math.min(25f, textSize * 0.34f), 0f, 0f, midColor);
        canvas.drawText(text, x, y, paint);

        paint.setColor(midColor);
        paint.setShadowLayer(Math.min(25f, textSize * 0.16f), 0f, 0f, midColor);
        canvas.drawText(text, x, y, paint);

        paint.clearShadowLayer();
        paint.setColor(coreColor);
        canvas.drawText(text, x, y, paint);
    }

    // =========================================================================
    // No-Crop Blur Fit & Polaroid Frame Compositor
    // =========================================================================

    private static Bitmap buildNoCropSquareBitmap(Bitmap src, String style) {
        Bitmap readable = ensureSoftwareReadable(src);
        Bitmap out = null;
        try {
            int srcW = readable.getWidth();
            int srcH = readable.getHeight();
            int canvasSize = Math.min(MAX_NO_CROP_CANVAS_PX, Math.max(srcW, srcH));
            if (canvasSize <= 0) {
                return null;
            }

            out = Bitmap.createBitmap(canvasSize, canvasSize, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);

            boolean polaroidWhite = FIT_POLAROID_WHITE.equals(style) || FIT_POLAROID_DATE.equals(style);
            boolean polaroidBlack = FIT_POLAROID_BLACK.equals(style);
            boolean cinemaMatte = FIT_CINEMA_MATTE.equals(style);

            if (polaroidWhite) {
                canvas.drawColor(0xFFF7F5F0);
            } else if (polaroidBlack || cinemaMatte) {
                canvas.drawColor(cinemaMatte ? 0xFF0A0A0C : 0xFF111114);
            } else {
                Bitmap blurBg = createBlurredBackground(readable, 96, 6);
                if (blurBg != null) {
                    try {
                        Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
                        canvas.drawBitmap(blurBg, null, new Rect(0, 0, canvasSize, canvasSize), bgPaint);
                    } finally {
                        if (!blurBg.isRecycled()) {
                            blurBg.recycle();
                        }
                    }
                } else {
                    canvas.drawColor(0xFF141416);
                }
                canvas.drawColor(0x36000000);
            }

            float[] fg = computeNoCropForegroundRect(srcW, srcH, canvasSize, style);
            RectF dstRect = new RectF(fg[0], fg[1], fg[2], fg[3]);

            if (polaroidWhite || polaroidBlack || cinemaMatte) {
                Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                borderPaint.setStyle(Paint.Style.STROKE);
                borderPaint.setStrokeWidth(Math.max(1.5f, canvasSize * (cinemaMatte ? 0.0025f : 0.002f)));
                borderPaint.setColor(polaroidWhite ? 0x22000000 : (cinemaMatte ? 0x44FFFFFF : 0x2AFFFFFF));
                canvas.drawRect(dstRect, borderPaint);
            } else {
                Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                shadowPaint.setColor(0x40000000);
                float pad = Math.max(2f, canvasSize * 0.004f);
                canvas.drawRect(dstRect.left - pad, dstRect.top - pad, dstRect.right + pad, dstRect.bottom + pad, shadowPaint);
            }

            Paint fgPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(readable, null, dstRect, fgPaint);

            if (FIT_POLAROID_DATE.equals(style)) {
                Paint chinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                chinPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
                chinPaint.setColor(0xB8332E2A);
                chinPaint.setTextAlign(Paint.Align.CENTER);
                float chinSize = Math.max(14f, canvasSize * 0.030f);
                chinPaint.setTextSize(chinSize);
                chinPaint.setLetterSpacing(0.14f);
                String dateLabel = formatRetroDate(System.currentTimeMillis(), STAMP_MINIMAL_WHITE, TimeZone.getDefault());
                canvas.drawText(dateLabel, canvasSize * 0.5f, canvasSize * 0.945f, chinPaint);
            }
            return out;
        } catch (Throwable t) {
            if (out != null && !out.isRecycled()) {
                out.recycle();
            }
            throw t;
        } finally {
            if (readable != src && readable != null && !readable.isRecycled()) {
                readable.recycle();
            }
        }
    }

    /**
     * Generates a smooth center-cropped blurred square bitmap using a 2-pass separable box blur
     * (pure Java, API 26–35 compatible, zero RenderScript deprecation).
     */
    private static Bitmap createBlurredBackground(Bitmap src, int size, int radius) {
        int sw = src.getWidth();
        int sh = src.getHeight();
        int crop = Math.min(sw, sh);
        int ox = (sw - crop) / 2;
        int oy = (sh - crop) / 2;

        Bitmap small = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        try {
            Canvas c = new Canvas(small);
            Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
            c.drawBitmap(src, new Rect(ox, oy, ox + crop, oy + crop), new Rect(0, 0, size, size), p);

            int[] pixels = new int[size * size];
            int[] temp = new int[size * size];
            small.getPixels(pixels, 0, size, 0, 0, size, size);

            for (int pass = 0; pass < 2; pass++) {
                boxBlurHorizontal(pixels, temp, size, size, radius);
                boxBlurVertical(temp, pixels, size, size, radius);
            }
            small.setPixels(pixels, 0, size, 0, 0, size, size);
            return small;
        } catch (Throwable t) {
            if (!small.isRecycled()) {
                small.recycle();
            }
            throw t;
        }
    }

    private static void boxBlurHorizontal(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int y = 0; y < h; y++) {
            int row = y * w;
            int sr = 0;
            int sg = 0;
            int sb = 0;
            for (int i = -r; i <= r; i++) {
                int px = src[row + clamp(i, 0, w - 1)];
                sr += (px >> 16) & 0xff;
                sg += (px >> 8) & 0xff;
                sb += px & 0xff;
            }
            for (int x = 0; x < w; x++) {
                dst[row + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int removePx = src[row + clamp(x - r, 0, w - 1)];
                int addPx = src[row + clamp(x + r + 1, 0, w - 1)];
                sr += ((addPx >> 16) & 0xff) - ((removePx >> 16) & 0xff);
                sg += ((addPx >> 8) & 0xff) - ((removePx >> 8) & 0xff);
                sb += (addPx & 0xff) - (removePx & 0xff);
            }
        }
    }

    private static void boxBlurVertical(int[] src, int[] dst, int w, int h, int r) {
        int div = r * 2 + 1;
        for (int x = 0; x < w; x++) {
            int sr = 0;
            int sg = 0;
            int sb = 0;
            for (int i = -r; i <= r; i++) {
                int px = src[clamp(i, 0, h - 1) * w + x];
                sr += (px >> 16) & 0xff;
                sg += (px >> 8) & 0xff;
                sb += px & 0xff;
            }
            for (int y = 0; y < h; y++) {
                dst[y * w + x] = 0xFF000000 | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                int removePx = src[clamp(y - r, 0, h - 1) * w + x];
                int addPx = src[clamp(y + r + 1, 0, h - 1) * w + x];
                sr += ((addPx >> 16) & 0xff) - ((removePx >> 16) & 0xff);
                sg += ((addPx >> 8) & 0xff) - ((removePx >> 8) & 0xff);
                sb += (addPx & 0xff) - (removePx & 0xff);
            }
        }
    }

    private static long safeUptimeMillis() {
        try {
            return SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
            return System.currentTimeMillis();
        }
    }

    private static int clamp(int val, int min, int max) {
        return val < min ? min : Math.min(val, max);
    }
}
