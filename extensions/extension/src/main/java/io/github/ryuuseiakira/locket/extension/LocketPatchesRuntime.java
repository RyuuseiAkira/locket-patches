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
            return;
        }
        boolean paused = LocketPatchesSettings.isPaused();
        values.put(KEY_UNLOCK_GOLD, !paused && LocketPatchesSettings.isUnlockGold());
        values.put(KEY_GOLD_RING, !paused && LocketPatchesSettings.isGoldRing());
        values.put(KEY_GOLD_BADGE, !paused && LocketPatchesSettings.isGoldBadge());
        values.put(KEY_FAST_CAMERA, !paused && LocketPatchesSettings.isFastCamera());
        values.put(KEY_GHOST_MODE, !paused && LocketPatchesSettings.isGhostMode());
        values.put(KEY_BACKGROUND_BLUR, !paused && LocketPatchesSettings.isBackgroundBlur());
        values.put(KEY_DISABLE_HAPTICS, !paused && LocketPatchesSettings.isDisableHaptics());
        values.put(KEY_REMOVE_ADS, !paused && LocketPatchesSettings.isRemoveAds());
        values.put(KEY_HIDE_GOLD_BUTTON, !paused && LocketPatchesSettings.isHideUpsells());
    }
}
