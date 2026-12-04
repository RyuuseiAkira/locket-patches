// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesRuntime.java
// Java / Android API 26+ / RNFirebaseConfigModule synchronous constants bridge for Locket Patches

package io.github.ryuuseiakira.locket.extension;

import java.util.Map;

/**
 * Publishes runtime patch-active flags into {@code ReactNativeFirebaseConfigModule.getConstants()}
 * so guarded Hermes functions can read them synchronously via
 * {@code global.nativeModuleProxy.RNFBConfigModule} and fall through to stock code when off/paused.
 */
@SuppressWarnings({"unused", "unchecked", "rawtypes"})
public final class LocketPatchesRuntime {

    public static final String KEY_UNLOCK_GOLD = "android_gold_subscription_override";
    public static final String KEY_GOLD_RING = "withBorderInGold";
    public static final String KEY_GOLD_BADGE = "gold_badge_enabled";
    public static final String KEY_FAST_CAMERA = "take_photo_api_levels";
    public static final String KEY_GHOST_MODE = "android_mark_moment_as_viewed";
    public static final String KEY_BACKGROUND_BLUR = "android_background_blur_enabled";
    public static final String KEY_DISABLE_HAPTICS = "android_haptics_enabled";
    public static final String KEY_REMOVE_ADS = "android_history_ads_enabled";
    public static final String KEY_HIDE_GOLD_BUTTON = "android_subscribe_gold_button_enabled";

    private LocketPatchesRuntime() {
    }

    public static void addConfigConstants(Map values) {
        if (values == null) {
            LocketPatchesLogger.warn("Runtime", "addConfigConstants called with null map");
            return;
        }
        boolean paused = LocketPatchesSettings.isPaused();
        boolean unlockGold = !paused && LocketPatchesSettings.isUnlockGold();
        boolean goldRing = !paused && LocketPatchesSettings.isGoldRing();
        boolean goldBadge = !paused && LocketPatchesSettings.isGoldBadge();
        boolean fastCamera = !paused && LocketPatchesSettings.isFastCamera();
        boolean ghostMode = !paused && LocketPatchesSettings.isGhostMode();
        boolean bgBlur = !paused && LocketPatchesSettings.isBackgroundBlur();
        boolean disableHaptics = !paused && LocketPatchesSettings.isDisableHaptics();
        boolean removeAds = !paused && LocketPatchesSettings.isRemoveAds();
        boolean hideUpsells = !paused && LocketPatchesSettings.isHideUpsells();

        values.put(KEY_UNLOCK_GOLD, unlockGold);
        values.put(KEY_GOLD_RING, goldRing);
        values.put(KEY_GOLD_BADGE, goldBadge);
        values.put(KEY_FAST_CAMERA, fastCamera);
        values.put(KEY_GHOST_MODE, ghostMode);
        values.put(KEY_BACKGROUND_BLUR, bgBlur);
        values.put(KEY_DISABLE_HAPTICS, disableHaptics);
        values.put(KEY_REMOVE_ADS, removeAds);
        values.put(KEY_HIDE_GOLD_BUTTON, hideUpsells);

        LocketPatchesLogger.info("Runtime", "Published RNFBConfigModule constants"
                + " (paused=" + paused
                + ", gold=" + unlockGold
                + ", ring=" + goldRing
                + ", badge=" + goldBadge
                + ", fastCam=" + fastCamera
                + ", ghost=" + ghostMode
                + ", blur=" + bgBlur
                + ", noHaptics=" + disableHaptics
                + ", noAds=" + removeAds
                + ", hideUpsells=" + hideUpsells + ")");
    }
}
