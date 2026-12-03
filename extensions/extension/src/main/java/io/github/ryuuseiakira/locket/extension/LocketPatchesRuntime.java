// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesRuntime.java
// Java / Android API 26+ / RNFirebaseConfigModule synchronous constants bridge for Locket Patches

package io.github.ryuuseiakira.locket.extension;

import java.util.Map;

/**
 * Publishes runtime patch toggle states into {@code ReactNativeFirebaseConfigModule.getConstants()}
 * so rewritten Hermes getters can read them synchronously via {@code NativeModules.RNFBConfigModule}.
 */
@SuppressWarnings({"unused", "unchecked", "rawtypes"})
public final class LocketPatchesRuntime {

    public static final String KEY_UNLOCK_GOLD = "android_gold_subscription_override";
    public static final String KEY_FAST_CAMERA = "take_photo_api_levels";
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
        values.put(KEY_FAST_CAMERA, !paused && LocketPatchesSettings.isFastCamera());
        values.put(KEY_REMOVE_ADS, !paused && LocketPatchesSettings.isRemoveAds());
        values.put(KEY_HIDE_GOLD_BUTTON, !paused && LocketPatchesSettings.isHideUpsells());
    }
}
