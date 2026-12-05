// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketAmoledHelper.java
// Java / Android API 26+ / AMOLED Pure Black native color remapper & window background helper

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.graphics.drawable.ColorDrawable;
import android.view.View;
import android.view.Window;

/**
 * Remaps Locket's dark-gray native view colors ({@code ColorFillViewManager},
 * {@code ChromeRampViewManager}) and {@code MainActivity}'s window background to true AMOLED
 * {@code #000000} while preserving alpha channels and card hierarchy.
 */
@SuppressWarnings("unused")
public final class LocketAmoledHelper {

    private static final int PURE_BLACK_OPAQUE = 0xFF000000;

    private LocketAmoledHelper() {
    }

    /** Returns {@code true} when AMOLED Pure Black is active (feature ON and not paused). */
    public static boolean isAmoledActive() {
        return LocketPatchesSettings.isActive(LocketPatchFeature.AMOLED_BLACK);
    }

    /** Returns {@code true} when elevated cards/pills should also flatten to {@code #000000}. */
    public static boolean isPitchBlackCardsActive() {
        return isAmoledActive()
                && LocketPatchesSettings.getOptionBoolean(LocketPatchOption.AMOLED_PITCH_BLACK_CARDS);
    }

    /**
     * Hooked from {@code ColorFillViewManager.setColor} and {@code ChromeRampViewManager.setColor}.
     * Preserves {@code null} and exact alpha bits; returns the original {@link Integer} untouched
     * when AMOLED is inactive or the color is not a dark surface token.
     */
    public static Integer remapColor(Integer color) {
        if (color == null || !isAmoledActive()) {
            return color;
        }
        int orig = color.intValue();
        int mapped = remapColorValue(orig, true, isPitchBlackCardsActive());
        return mapped == orig ? color : Integer.valueOf(mapped);
    }

    /** Pure deterministic color remapper shared by live hooks and unit verification. */
    public static int remapColorValue(int argb, boolean amoledActive, boolean pitchBlackCards) {
        if (!amoledActive) {
            return argb;
        }
        int rgb = argb & 0x00FFFFFF;
        int alpha = argb & 0xFF000000;
        if (isCoreDarkSurfaceRgb(rgb)) {
            return alpha; // #AA000000
        }
        if (pitchBlackCards && isCardSurfaceRgb(rgb)) {
            return alpha; // #AA000000
        }
        return argb;
    }

    /** Applies pure black background to {@code MainActivity}'s window/decor view to eliminate startup gray flash. */
    public static void applyWindowTheme(Activity activity) {
        if (activity == null || !isAmoledActive()) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            window.setBackgroundDrawable(new ColorDrawable(PURE_BLACK_OPAQUE));
            View decor = window.getDecorView();
            if (decor != null) {
                decor.setBackgroundColor(PURE_BLACK_OPAQUE);
            }
        } catch (RuntimeException ignored) {
            // Safe fallback if invoked on an unattached or synthetic activity.
        }
    }

    private static boolean isCoreDarkSurfaceRgb(int rgb) {
        switch (rgb) {
            case 0x060505: // Colors.BACKGROUND / BACKGROUND_50
            case 0x171717: // Colors.MODAL_BACKGROUND
            case 0x242424: // Colors.BOTTOM_SHEET_BACKGROUND
            case 0x2B2B2B: // Colors.BOTTOM_SHEET_SURFACE
            case 0x201F1F: // Colors.NAV_BAR_BACKGROUND
            case 0x101010:
            case 0x121212:
                return true;
            default:
                return false;
        }
    }

    private static boolean isCardSurfaceRgb(int rgb) {
        switch (rgb) {
            case 0x333333: // Colors.DARK_GRAY
            case 0x242326: // Colors.DISABLED
            case 0x252525: // Colors.JOURNALING_DAY_BG_COLOR
            case 0x191919: // Colors.WHITE10_ON_TOP_OF_BLACK
                return true;
            default:
                return false;
        }
    }
}
