// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesSettings.java
// Java / Android API 26+ / SharedPreferences-backed runtime toggle store for Locket Patches

package io.github.ryuuseiakira.locket.extension;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;

/**
 * Persists runtime toggle states for Locket Patches in app-private {@link SharedPreferences}.
 *
 * <p>Each applied patch marks itself during {@code MainApplication.onCreate} so
 * {@link LocketPatchesDialog} only displays controls for patches present in this APK.
 */
@SuppressWarnings("unused")
public final class LocketPatchesSettings {

    private static final String PREFS_NAME = "locket_patches_prefs";

    private static final String KEY_PAUSED = "lp_paused";
    private static final String KEY_UNLOCK_GOLD = "lp_unlock_gold";
    private static final String KEY_GOLD_RING = "lp_gold_ring";
    private static final String KEY_GOLD_BADGE = "lp_gold_badge";
    private static final String KEY_FAST_CAMERA = "lp_fast_camera";
    private static final String KEY_GHOST_MODE = "lp_ghost_mode";
    private static final String KEY_BACKGROUND_BLUR = "lp_background_blur";
    private static final String KEY_DISABLE_HAPTICS = "lp_disable_haptics";
    private static final String KEY_REMOVE_ADS = "lp_remove_ads";
    private static final String KEY_BYPASS_UPDATES = "lp_bypass_updates";
    private static final String KEY_HIDE_UPSELLS = "lp_hide_upsells";
    private static final String KEY_DISABLE_TRACKING = "lp_disable_tracking";
    private static final String KEY_REMOVE_WATERMARKS = "lp_remove_watermarks";

    private static volatile Context appContext;
    private static volatile boolean pendingRestart;

    private static volatile boolean unlockGoldApplied;
    private static volatile boolean goldRingApplied;
    private static volatile boolean goldBadgeApplied;
    private static volatile boolean fastCameraApplied;
    private static volatile boolean ghostModeApplied;
    private static volatile boolean backgroundBlurApplied;
    private static volatile boolean disableHapticsApplied;
    private static volatile boolean removeAdsApplied;
    private static volatile boolean bypassUpdatesApplied;
    private static volatile boolean hideUpsellsApplied;
    private static volatile boolean disableTrackingApplied;
    private static volatile boolean defaultBackCameraApplied;
    private static volatile boolean removeWatermarksApplied;
    private static volatile boolean videoUploadApplied;
    private static volatile boolean fixHistoryReactionsApplied;

    private LocketPatchesSettings() {
    }

    public static void init(Context context) {
        if (context == null) {
            return;
        }
        Context application = context.getApplicationContext();
        appContext = application != null ? application : context;
        LocketPatchesLogger.init(appContext);
    }

    public static boolean isPendingRestart() { return pendingRestart; }
    public static void markPendingRestart() { pendingRestart = true; }
    public static void clearPendingRestart() { pendingRestart = false; }

    public static void markUnlockGoldApplied() { unlockGoldApplied = true; }
    public static boolean isUnlockGoldApplied() { return unlockGoldApplied; }

    public static void markGoldRingApplied() { goldRingApplied = true; }
    public static boolean isGoldRingApplied() { return goldRingApplied; }

    public static void markGoldBadgeApplied() { goldBadgeApplied = true; }
    public static boolean isGoldBadgeApplied() { return goldBadgeApplied; }

    public static void markFastCameraApplied() { fastCameraApplied = true; }
    public static boolean isFastCameraApplied() { return fastCameraApplied; }

    public static void markGhostModeApplied() { ghostModeApplied = true; }
    public static boolean isGhostModeApplied() { return ghostModeApplied; }

    public static void markBackgroundBlurApplied() { backgroundBlurApplied = true; }
    public static boolean isBackgroundBlurApplied() { return backgroundBlurApplied; }

    public static void markDisableHapticsApplied() { disableHapticsApplied = true; }
    public static boolean isDisableHapticsApplied() { return disableHapticsApplied; }

    public static void markRemoveAdsApplied() { removeAdsApplied = true; }
    public static boolean isRemoveAdsApplied() { return removeAdsApplied; }

    public static void markBypassUpdatesApplied() { bypassUpdatesApplied = true; }
    public static boolean isBypassUpdatesApplied() { return bypassUpdatesApplied; }

    public static void markHideUpsellsApplied() { hideUpsellsApplied = true; }
    public static boolean isHideUpsellsApplied() { return hideUpsellsApplied; }

    public static void markDisableTrackingApplied() { disableTrackingApplied = true; }
    public static boolean isDisableTrackingApplied() { return disableTrackingApplied; }

    public static void markDefaultBackCameraApplied() { defaultBackCameraApplied = true; }
    public static boolean isDefaultBackCameraApplied() { return defaultBackCameraApplied; }

    public static void markRemoveWatermarksApplied() { removeWatermarksApplied = true; }
    public static boolean isRemoveWatermarksApplied() { return removeWatermarksApplied; }

    public static void markVideoUploadApplied() { videoUploadApplied = true; }
    public static boolean isVideoUploadApplied() { return videoUploadApplied; }

    public static void markFixHistoryReactionsApplied() { fixHistoryReactionsApplied = true; }
    public static boolean isFixHistoryReactionsApplied() { return fixHistoryReactionsApplied; }

    public static boolean isPaused() {
        SharedPreferences prefs = preferences();
        return prefs != null && prefs.getBoolean(KEY_PAUSED, false);
    }

    public static void setPaused(Context context, boolean paused) {
        setBoolean(context, KEY_PAUSED, paused);
    }

    public static boolean isUnlockGold() { return getToggle(KEY_UNLOCK_GOLD, true); }
    public static void setUnlockGold(Context context, boolean enabled) { setBoolean(context, KEY_UNLOCK_GOLD, enabled); }

    public static boolean isGoldRing() { return getToggle(KEY_GOLD_RING, true); }
    public static void setGoldRing(Context context, boolean enabled) { setBoolean(context, KEY_GOLD_RING, enabled); }

    public static boolean isGoldBadge() { return getToggle(KEY_GOLD_BADGE, false); }
    public static void setGoldBadge(Context context, boolean enabled) { setBoolean(context, KEY_GOLD_BADGE, enabled); }

    public static boolean isFastCamera() { return getToggle(KEY_FAST_CAMERA, true); }
    public static void setFastCamera(Context context, boolean enabled) { setBoolean(context, KEY_FAST_CAMERA, enabled); }

    public static boolean isGhostMode() { return getToggle(KEY_GHOST_MODE, false); }
    public static void setGhostMode(Context context, boolean enabled) { setBoolean(context, KEY_GHOST_MODE, enabled); }

    public static boolean isBackgroundBlur() { return getToggle(KEY_BACKGROUND_BLUR, true); }
    public static void setBackgroundBlur(Context context, boolean enabled) { setBoolean(context, KEY_BACKGROUND_BLUR, enabled); }

    public static boolean isDisableHaptics() { return getToggle(KEY_DISABLE_HAPTICS, false); }
    public static void setDisableHaptics(Context context, boolean enabled) { setBoolean(context, KEY_DISABLE_HAPTICS, enabled); }

    public static boolean isRemoveAds() { return getToggle(KEY_REMOVE_ADS, true); }
    public static void setRemoveAds(Context context, boolean enabled) { setBoolean(context, KEY_REMOVE_ADS, enabled); }

    public static boolean isBypassUpdates() { return getToggle(KEY_BYPASS_UPDATES, true); }
    public static void setBypassUpdates(Context context, boolean enabled) { setBoolean(context, KEY_BYPASS_UPDATES, enabled); }

    public static boolean isHideUpsells() { return getToggle(KEY_HIDE_UPSELLS, true); }
    public static void setHideUpsells(Context context, boolean enabled) { setBoolean(context, KEY_HIDE_UPSELLS, enabled); }

    public static boolean isDisableTracking() { return getToggle(KEY_DISABLE_TRACKING, true); }
    public static void setDisableTracking(Context context, boolean enabled) { setBoolean(context, KEY_DISABLE_TRACKING, enabled); }

    public static boolean isRemoveWatermarks() { return getToggle(KEY_REMOVE_WATERMARKS, true); }
    public static void setRemoveWatermarks(Context context, boolean enabled) { setBoolean(context, KEY_REMOVE_WATERMARKS, enabled); }

    /** Effective live state for Dalvik hooks (false when master pause is enabled). */
    public static boolean shouldStripWatermarks() { return !isPaused() && isRemoveWatermarks(); }
    public static boolean shouldBlockAds() { return !isPaused() && isRemoveAds(); }
    public static boolean shouldBypassUpdates() { return !isPaused() && isBypassUpdates(); }
    public static boolean shouldDisableTracking() { return !isPaused() && isDisableTracking(); }

    public static int getAppliedPatchCount() {
        int count = 1; // Settings menu itself
        if (unlockGoldApplied) count++;
        if (goldRingApplied || goldBadgeApplied) count++;
        if (fastCameraApplied) count++;
        if (ghostModeApplied) count++;
        if (backgroundBlurApplied) count++;
        if (disableHapticsApplied) count++;
        if (removeAdsApplied) count++;
        if (bypassUpdatesApplied) count++;
        if (hideUpsellsApplied) count++;
        if (disableTrackingApplied) count++;
        if (defaultBackCameraApplied) count++;
        if (removeWatermarksApplied) count++;
        if (videoUploadApplied) count++;
        if (fixHistoryReactionsApplied) count++;
        return count;
    }

    public static String getLocketVersion(Context context) {
        if (context == null) {
            return "unknown";
        }
        try {
            PackageInfo info = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0);
            return info != null && info.versionName != null ? info.versionName : "unknown";
        } catch (Exception ignored) {
            return "unknown";
        }
    }

    public static String buildDebugSummary(Context context) {
        StringBuilder sb = new StringBuilder();
        sb.append("Locket Patches v").append(BuildConfig.BUNDLE_VERSION).append('\n');
        sb.append("Locket version: ").append(getLocketVersion(context)).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Paused: ").append(isPaused()).append('\n');
        sb.append("Applied patches (").append(getAppliedPatchCount()).append("):\n");
        sb.append("- Settings menu: ON\n");
        appendPatchState(sb, "Unlock Gold", unlockGoldApplied, isUnlockGold());
        appendPatchState(sb, "Gold avatar ring", goldRingApplied, isGoldRing());
        appendPatchState(sb, "Gold heart badge", goldBadgeApplied, isGoldBadge());
        appendPatchState(sb, "Frosted background blur", backgroundBlurApplied, isBackgroundBlur());
        appendPatchState(sb, "Disable haptic feedback", disableHapticsApplied, isDisableHaptics());
        appendPatchState(sb, "Faster camera shutter", fastCameraApplied, isFastCamera());
        appendPatchState(sb, "Remove share watermarks", removeWatermarksApplied, isRemoveWatermarks());
        appendPatchState(sb, "Upload videos from camera roll", videoUploadApplied, true);
        appendPatchState(sb, "Default back camera", defaultBackCameraApplied, true);
        appendPatchState(sb, "Ghost mode", ghostModeApplied, isGhostMode());
        appendPatchState(sb, "Remove ads", removeAdsApplied, isRemoveAds());
        appendPatchState(sb, "Hide upgrade & invite prompts", hideUpsellsApplied, isHideUpsells());
        appendPatchState(sb, "Bypass forced updates", bypassUpdatesApplied, isBypassUpdates());
        appendPatchState(sb, "Disable tracking & analytics", disableTrackingApplied, isDisableTracking());
        appendPatchState(sb, "Fix reactions in History", fixHistoryReactionsApplied, true);
        return sb.toString().trim();
    }

    private static void appendPatchState(StringBuilder sb, String name, boolean applied, boolean enabled) {
        if (applied) {
            sb.append("- ").append(name).append(": ").append(enabled ? "ON" : "OFF").append('\n');
        }
    }

    public static void resetToDefaults(Context context) {
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null) {
            prefs.edit().clear().apply();
        }
        markPendingRestart();
        LocketPatchesLogger.info("Settings", "Reset all toggles to defaults");
    }

    private static boolean getToggle(String key, boolean defaultValue) {
        SharedPreferences prefs = preferences();
        return prefs == null ? defaultValue : prefs.getBoolean(key, defaultValue);
    }

    private static void setBoolean(Context context, String key, boolean value) {
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null) {
            prefs.edit().putBoolean(key, value).apply();
        }
        LocketPatchesLogger.info("Settings", "Toggle " + key + " = " + value);
    }

    private static SharedPreferences preferences() {
        Context context = appContext;
        return context == null
                ? null
                : context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }
}
