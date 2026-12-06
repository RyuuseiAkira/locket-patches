// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesSettings.java
// Java / Android API 26+ / Data-driven SharedPreferences-backed runtime toggle store

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.content.ContentProvider;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicIntegerArray;

/**
 * Persists runtime toggle states for Locket Patches in app-private {@link SharedPreferences},
 * driven entirely by the {@link LocketPatchFeature} registry.
 *
 * <p>Applied patches register themselves via {@link #markApplied(String)} during
 * {@code MainApplication.onCreate}, and live Dalvik hooks query {@link #isActive(String)}.
 */
@SuppressWarnings("unused")
public final class LocketPatchesSettings {

    private static final String PREFS_NAME = "locket_patches_prefs";
    static final String KEY_PAUSED = "lp_paused";
    static final String KEY_LOG_MODE = "lp_log_mode";
    static final String KEY_LANGUAGE = "lp_language";
    static final String KEY_CUSTOM_CAPTIONS_SPEC = "lp_custom_captions_spec";
    static final String KEY_VIEWFINDER_ICONS_VISIBLE = "lp_viewfinder_icons_visible";
    static final String KEY_LAST_CUSTOM_TIMER_SEC = "lp_last_custom_timer_sec";

    private static final EnumSet<LocketPatchFeature> APPLIED =
            EnumSet.noneOf(LocketPatchFeature.class);
    private static final Map<LocketPatchOption, String> PATCH_DEFAULTS =
            new EnumMap<>(LocketPatchOption.class);
    private static final AtomicIntegerArray HOOK_HIT_COUNTS =
            new AtomicIntegerArray(LocketPatchFeature.values().length);
    /** Tracks last logged state per feature ordinal (-1 = unseen, 0 = false, 1 = true) for detailed mode. */
    private static final AtomicIntegerArray LAST_HOOK_STATES =
            initLastHookStates(LocketPatchFeature.values().length);

    private static volatile Context appContext;
    private static volatile SharedPreferences cachedPrefs;
    private static volatile boolean pendingRestart;
    private static volatile boolean plainColdLauncherStart;
    private static volatile boolean launchIntentRecorded;
    private static volatile LocketPatchesLogger.LogMode defaultLogMode = LocketPatchesLogger.LogMode.STANDARD;

    private static AtomicIntegerArray initLastHookStates(int size) {
        AtomicIntegerArray arr = new AtomicIntegerArray(size);
        for (int i = 0; i < size; i++) {
            arr.set(i, -1);
        }
        return arr;
    }

    private LocketPatchesSettings() {
    }

    public static void init(Context context) {
        if (context == null) {
            return;
        }
        Context application = context.getApplicationContext();
        appContext = application != null ? application : context;
        LocketRemoteConfigStore.init(appContext);
        LocketPatchesLogger.init(appContext);
        LocketUnsentStore.init(appContext);
        LocketLifecycle.ensureRegistered(appContext);
    }

    /**
     * Records whether {@code MainActivity.onCreate(Bundle)} started from a plain launcher cold
     * launch (no deep link, notification payload, widget extra, or saved instance state).
     */
    public static void recordLaunchIntent(Activity activity, Bundle savedInstanceState) {
        if (activity != null) {
            LocketLifecycle.registerHostMainActivity(activity);
        }
        if (launchIntentRecorded || activity == null) {
            return;
        }
        launchIntentRecorded = true;
        Intent intent = activity.getIntent();
        plainColdLauncherStart = isPlainColdLauncherIntent(intent, savedInstanceState);
        LocketPatchesLogger.debug("Init", "MainActivity cold launch plainLauncher=" + plainColdLauncherStart);
    }

    /** Pure classifier for plain launcher cold starts (used by Default Start Tab & unit tests). */
    public static boolean isPlainColdLauncherIntent(Intent intent, Bundle savedInstanceState) {
        if (savedInstanceState != null || intent == null) {
            return false;
        }
        if (!Intent.ACTION_MAIN.equals(intent.getAction()) || !intent.hasCategory(Intent.CATEGORY_LAUNCHER)) {
            return false;
        }
        if (intent.getData() != null) {
            return false;
        }
        Bundle extras = intent.getExtras();
        if (extras != null && !extras.isEmpty()) {
            for (String key : extras.keySet()) {
                if (isLaunchPayloadExtraKey(key)) {
                    LocketPatchesLogger.debug("Init", "Cold launch extra treated as non-plain payload: " + key);
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Returns {@code true} when an intent extra key signals a push notification, widget tap,
     * shortcut, or deep-link payload rather than benign OEM launcher metadata.
     */
    static boolean isLaunchPayloadExtraKey(String key) {
        if (key == null || key.isEmpty()) {
            return false;
        }
        String lower = key.toLowerCase(java.util.Locale.US);
        return "from".equals(lower)
                || "link".equals(lower)
                || "url".equals(lower)
                || "uri".equals(lower)
                || "route".equals(lower)
                || "screen".equals(lower)
                || "type".equals(lower)
                || "target".equals(lower)
                || lower.startsWith("google.")
                || lower.startsWith("gcm.")
                || lower.startsWith("fcm")
                || lower.startsWith("firebase")
                || lower.startsWith("onesignal")
                || lower.startsWith("com.locket.")
                || lower.contains("notification")
                || lower.contains("widget")
                || lower.contains("moment")
                || lower.contains("conversation")
                || lower.contains("deep_link")
                || lower.contains("deeplink")
                || lower.contains("shortcut");
    }

    /** Returns {@code true} when this process started from a plain launcher cold launch. */
    public static boolean isPlainColdLauncherStart() {
        return plainColdLauncherStart;
    }

    /**
     * Initializes settings from an early {@link ContentProvider#onCreate()} (such as
     * {@code ReactNativeFirebaseCrashlyticsInitProvider}) that runs before
     * {@code MainApplication.onCreate()}.
     */
    public static void initFromProvider(ContentProvider provider) {
        if (provider == null) {
            return;
        }
        Context ctx = provider.getContext();
        if (ctx != null) {
            init(ctx);
        }
    }

    public static boolean isPendingRestart() {
        return pendingRestart;
    }

    public static void markPendingRestart() {
        pendingRestart = true;
    }

    public static void clearPendingRestart() {
        pendingRestart = false;
    }

    /** Called from {@code MainApplication.onCreate} before {@link #init(Context)} to set the Morphe default log mode. */
    public static void setDefaultLogMode(String modeId) {
        defaultLogMode = LocketPatchesLogger.LogMode.fromId(modeId);
    }

    public static LocketPatchesLogger.LogMode getLogMode() {
        SharedPreferences prefs = preferences();
        if (prefs != null && prefs.contains(KEY_LOG_MODE)) {
            return LocketPatchesLogger.LogMode.fromId(prefs.getString(KEY_LOG_MODE, defaultLogMode.id));
        }
        return defaultLogMode;
    }

    public static void setLogMode(Context context, LocketPatchesLogger.LogMode mode) {
        LocketPatchesLogger.LogMode target = mode != null ? mode : LocketPatchesLogger.LogMode.STANDARD;
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null && !prefs.edit().putString(KEY_LOG_MODE, target.id).commit()) {
            LocketPatchesLogger.warn("Settings", "Failed to persist " + KEY_LOG_MODE + " = " + target.id);
        }
        LocketPatchesLogger.applyMode(target);
    }

    public static void markApplied(String featureId) {
        LocketPatchFeature feature = LocketPatchFeature.fromId(featureId);
        if (feature == null) {
            LocketPatchesLogger.warn("Settings", "Unknown feature id in markApplied: " + featureId);
            return;
        }
        synchronized (APPLIED) {
            APPLIED.add(feature);
        }
        LocketPatchesLogger.debug("Init", "Registered applied patch feature: " + feature.id);
    }

    public static boolean isApplied(LocketPatchFeature feature) {
        if (feature == null) {
            return false;
        }
        synchronized (APPLIED) {
            return APPLIED.contains(feature);
        }
    }

    public static boolean isPaused() {
        SharedPreferences prefs = preferences();
        return prefs != null && prefs.getBoolean(KEY_PAUSED, false);
    }

    public static void setPaused(Context context, boolean paused) {
        setBoolean(context, KEY_PAUSED, paused);
        LocketGridDrawable.refreshAll();
        if (paused) {
            LocketBridgeDispatcher.cancelTimerCountdown();
            LocketScreenFlash.restoreImmediate();
        }
        LocketCameraProController.applyCurrentEv();
        LocketOverlayFallback.clearWeatherCache();
        LocketAppLock.onSettingsChanged();
        LocketLifecycle.refreshWindowFlags();
        LocketBackdropTheme.refreshMountedViews();
        LocketWidgetController.rescheduleNow(appContext);
        LocketCleanWidget.requestWidgetRefresh(appContext);
        LocketBridgeDispatcher.pushTimerConfigFromSettings();
        if (!paused && isEnabled(LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS)) {
            LocketBulkSaveManager.maybeAutoSyncForVip();
        }
    }

    /** Returns the cached application {@link Context}, or {@code null} if not initialized. */
    public static Context getAppContext() {
        return appContext;
    }

    /** Reads an auxiliary string preference stored alongside Locket Patches settings. */
    public static String getExtraString(String key, String defaultValue) {
        if (key == null || key.isEmpty()) {
            return defaultValue == null ? "" : defaultValue;
        }
        SharedPreferences prefs = preferences();
        if (prefs == null) {
            return defaultValue == null ? "" : defaultValue;
        }
        String val = prefs.getString(key, defaultValue);
        return val == null ? (defaultValue == null ? "" : defaultValue) : val;
    }

    /** Persists an auxiliary string preference safely into {@code locket_patches_prefs}. */
    public static void setExtraString(Context context, String key, String value) {
        if (key == null || key.isEmpty()) {
            return;
        }
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null) {
            String clean = value == null ? "" : value;
            if (!prefs.edit().putString(key, clean).commit()) {
                LocketPatchesLogger.warn("Settings", "Failed to persist extra pref " + key);
            }
        }
    }

    /** Called from {@code MainApplication.onCreate} by {@code VietnameseCaptionPresetsPatch} to register patch-time custom caption cards. */
    public static void setPatchCustomPresets(String spec) {
        LocketCaptionPresets.setPatchCustomPresets(spec);
    }

    /** Returns sanitized user-created custom caption cards stored via {@link LocketCustomCaptionsDialog}. */
    public static String getCustomCaptionsSpec() {
        SharedPreferences prefs = preferences();
        if (prefs != null && prefs.contains(KEY_CUSTOM_CAPTIONS_SPEC)) {
            return LocketCaptionPresets.sanitizeCustomSpec(prefs.getString(KEY_CUSTOM_CAPTIONS_SPEC, ""));
        }
        return "";
    }

    /** Persists sanitized user-created custom caption cards into {@code locket_patches_prefs}. */
    public static void setCustomCaptionsSpec(Context context, String spec) {
        init(context);
        String clean = LocketCaptionPresets.sanitizeCustomSpec(spec);
        SharedPreferences prefs = preferences();
        if (prefs != null) {
            SharedPreferences.Editor editor = clean.isEmpty()
                    ? prefs.edit().remove(KEY_CUSTOM_CAPTIONS_SPEC)
                    : prefs.edit().putString(KEY_CUSTOM_CAPTIONS_SPEC, clean);
            if (!editor.commit()) {
                LocketPatchesLogger.warn("Settings", "Failed to persist " + KEY_CUSTOM_CAPTIONS_SPEC);
            }
        }
        LocketPatchesLogger.info("Settings", "Saved custom captions spec (len=" + clean.length() + ")");
    }

    /** Master live visibility toggle for all custom viewfinder overlay icons (grid, timer, etc.). */
    public static boolean isViewfinderIconsVisible() {
        SharedPreferences prefs = preferences();
        return prefs == null || prefs.getBoolean(KEY_VIEWFINDER_ICONS_VISIBLE, true);
    }

    public static void setViewfinderIconsVisible(Context context, boolean visible) {
        setBoolean(context, KEY_VIEWFINDER_ICONS_VISIBLE, visible);
        LocketGridDrawable.refreshAll();
    }

    /** True when at least one patch that renders a viewfinder overlay button is applied. */
    public static boolean hasAnyViewfinderIconFeatureApplied() {
        return isApplied(LocketPatchFeature.CAMERA_GRID_OVERLAY)
                || isApplied(LocketPatchFeature.VOLUME_ZOOM_AND_TIMER)
                || isApplied(LocketPatchFeature.MICROPHONE_AUDIO)
                || isApplied(LocketPatchFeature.CAMERA_EXPOSURE_FOCUS)
                || isApplied(LocketPatchFeature.CAMERA_BRIGHTNESS_BOOST)
                || isApplied(LocketPatchFeature.LIVE_CAMERA_FILTERS);
    }

    public static boolean isEnabled(LocketPatchFeature feature) {
        if (feature == null) {
            return false;
        }
        if (!feature.isToggleable()) {
            return true;
        }
        SharedPreferences prefs = preferences();
        return prefs == null ? feature.defaultEnabled : prefs.getBoolean(feature.prefKey, feature.defaultEnabled);
    }

    public static void setEnabled(Context context, LocketPatchFeature feature, boolean enabled) {
        if (feature == null || !feature.isToggleable()) {
            return;
        }
        setBoolean(context, feature.prefKey, enabled);
        if (feature == LocketPatchFeature.CAMERA_GRID_OVERLAY
                || feature == LocketPatchFeature.MICROPHONE_AUDIO
                || feature == LocketPatchFeature.LIVE_CAMERA_FILTERS) {
            LocketGridDrawable.refreshAll();
        } else if (feature == LocketPatchFeature.WIDGET_CONTROL) {
            LocketWidgetController.rescheduleNow(appContext);
        } else if (feature == LocketPatchFeature.CLEAN_MINIMAL_WIDGET) {
            LocketWidgetController.rescheduleNow(appContext);
            LocketCleanWidget.requestWidgetRefresh(appContext);
        } else if (feature == LocketPatchFeature.AMOLED_BACKDROP_THEME) {
            LocketBackdropTheme.refreshMountedViews();
        } else if (feature == LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS) {
            if (enabled) {
                LocketBulkSaveManager.maybeAutoSyncForVip();
            }
        } else if (feature == LocketPatchFeature.HIGH_REFRESH_RATE
                || feature == LocketPatchFeature.RECENTS_PRIVACY_SHIELD
                || feature == LocketPatchFeature.KEEP_SCREEN_AWAKE) {
            LocketLifecycle.refreshWindowFlags();
        } else if (feature == LocketPatchFeature.CAMERA_BRIGHTNESS_BOOST) {
            LocketLifecycle.refreshWindowFlags();
            LocketGridDrawable.refreshAll();
        } else if (feature == LocketPatchFeature.CAMERA_EXPOSURE_FOCUS) {
            LocketCameraProController.applyCurrentEv();
            LocketGridDrawable.refreshAll();
        } else if (feature == LocketPatchFeature.WEATHER_LOCATION_SPOOFER) {
            LocketOverlayFallback.clearWeatherCache();
        } else if (feature == LocketPatchFeature.VOLUME_ZOOM_AND_TIMER) {
            LocketBridgeDispatcher.pushTimerConfigFromSettings();
            if (!enabled) {
                LocketBridgeDispatcher.cancelTimerCountdown();
            }
            LocketGridDrawable.refreshAll();
        } else if (feature == LocketPatchFeature.APP_CHAT_LOCK) {
            LocketAppLock.onSettingsChanged();
        } else if (feature == LocketPatchFeature.SELFIE_SCREEN_FLASH) {
            if (!enabled) {
                LocketScreenFlash.restoreImmediate();
            }
            if (!LocketScreenFlash.TONE_WHITE.equals(getOptionString(LocketPatchOption.SELFIE_FLASH_TONE))) {
                markPendingRestart();
            }
        }
    }

    /** Effective runtime state for a feature (`false` when master Pause is enabled). */
    public static boolean isActive(LocketPatchFeature feature) {
        if (feature == null) {
            return false;
        }
        boolean active = !isPaused() && isEnabled(feature);
        if (LocketPatchesLogger.isDetailed()) {
            int ord = feature.ordinal();
            int hits = HOOK_HIT_COUNTS.incrementAndGet(ord);
            int stateInt = active ? 1 : 0;
            int prev = LAST_HOOK_STATES.getAndSet(ord, stateInt);
            if (prev == -1) {
                LocketPatchesLogger.debug("Hook", "First live check: " + feature.id + " -> " + active);
            } else if (prev != stateInt) {
                LocketPatchesLogger.debug("Hook", "Live state changed: " + feature.id + " -> " + active + " (hits=" + hits + ")");
            }
        }
        return active;
    }

    /** Formats per-feature live hook invocation counts collected during {@link LocketPatchesLogger.LogMode#DETAILED}. */
    static String buildHookStatsSummary() {
        LocketPatchFeature[] all = LocketPatchFeature.values();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < all.length; i++) {
            int hits = HOOK_HIT_COUNTS.get(i);
            if (hits > 0) {
                sb.append("- ").append(all[i].id).append(": ").append(hits).append(" checks\n");
            }
        }
        return sb.toString().trim();
    }

    /** Called from {@code MainApplication.onCreate} by patches to record Morphe patch-time option defaults. */
    public static void applyPatchDefault(String idEqValue) {
        if (idEqValue == null) {
            return;
        }
        int sep = idEqValue.indexOf('=');
        if (sep <= 0 || sep >= idEqValue.length() - 1) {
            LocketPatchesLogger.warn("Settings", "Malformed applyPatchDefault entry: " + idEqValue);
            return;
        }
        String id = idEqValue.substring(0, sep);
        String rawValue = idEqValue.substring(sep + 1);
        LocketPatchOption option = LocketPatchOption.fromId(id);
        if (option == null) {
            LocketPatchesLogger.warn("Settings", "Unknown option id in applyPatchDefault: " + id);
            return;
        }
        synchronized (PATCH_DEFAULTS) {
            PATCH_DEFAULTS.put(option, rawValue);
        }
        LocketPatchesLogger.debug("Init", "Registered patch default: " + option.id + "=" + rawValue);
    }

    private static String effectiveDefault(LocketPatchOption option) {
        synchronized (PATCH_DEFAULTS) {
            String patchDefault = PATCH_DEFAULTS.get(option);
            if (patchDefault != null && !patchDefault.isEmpty()) {
                return patchDefault;
            }
        }
        return option.defaultValue;
    }

    public static int getOptionInt(LocketPatchOption option) {
        if (option == null) {
            return 0;
        }
        int fallback = parseIntOrDefault(effectiveDefault(option), option.minValue);
        SharedPreferences prefs = preferences();
        if (prefs != null && prefs.contains(option.prefKey)) {
            try {
                return option.clampInt(prefs.getInt(option.prefKey, fallback));
            } catch (ClassCastException ignored) {
                // Migrate legacy String-stored options (e.g. CAMERA_SELF_TIMER_SEC upgraded from PRESET_CHOICE).
                String legacy = prefs.getString(option.prefKey, null);
                return option.clampInt(parseIntOrDefault(legacy, fallback));
            }
        }
        return option.clampInt(fallback);
    }

    public static boolean getOptionBoolean(LocketPatchOption option) {
        if (option == null) {
            return false;
        }
        boolean fallback = "true".equalsIgnoreCase(effectiveDefault(option));
        SharedPreferences prefs = preferences();
        if (prefs != null && prefs.contains(option.prefKey)) {
            return prefs.getBoolean(option.prefKey, fallback);
        }
        return fallback;
    }

    public static String getOptionString(LocketPatchOption option) {
        if (option == null) {
            return "";
        }
        String fallback = effectiveDefault(option);
        SharedPreferences prefs = preferences();
        String raw = (prefs != null && prefs.contains(option.prefKey))
                ? prefs.getString(option.prefKey, fallback)
                : fallback;
        if (raw == null || raw.trim().isEmpty()) {
            return fallback;
        }
        if (option.type == LocketPatchOption.Type.EMOJI_TEXT) {
            try {
                return LocketEmojiParser.toDisplayString(raw);
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
        if (option.type == LocketPatchOption.Type.ZOOM_STOPS_TEXT) {
            try {
                return LocketZoomStopsParser.toEditableString(raw);
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
        return raw;
    }

    public static String formatOptionValue(LocketPatchOption option) {
        if (option == null) {
            return "";
        }
        if (option.isNumeric()) {
            int val = getOptionInt(option);
            if (option == LocketPatchOption.WIDGET_REFRESH_MINUTES && val == 0) {
                return LocketI18n.t("Manual", "Thủ công");
            }
            if (option == LocketPatchOption.CAMERA_SELF_TIMER_SEC) {
                return val <= 0
                        ? LocketI18n.t("Off", "Tắt")
                        : (val + " " + LocketI18n.unitLabel(option));
            }
            if (option == LocketPatchOption.APP_LOCK_TIMEOUT_SEC) {
                if (val <= 0) {
                    return LocketI18n.t("Immediately", "Ngay lập tức");
                }
                if (val >= 60 && (val % 60) == 0) {
                    return (val / 60) + " " + LocketI18n.unitLabel("min");
                }
                return val + " " + LocketI18n.unitLabel(option);
            }
            if (option == LocketPatchOption.ANTI_UNSEND_RETENTION_HOURS) {
                if (val == 0) {
                    return LocketI18n.t("Never", "Không bao giờ");
                }
                if (val >= 24 && (val % 24) == 0) {
                    int days = val / 24;
                    return days == 1
                            ? LocketI18n.t("24h", "24 giờ")
                            : (days + LocketI18n.t("d", " ngày"));
                }
                return val + " " + LocketI18n.unitLabel(option);
            }
            if (option == LocketPatchOption.CAMERA_EXPOSURE_EV_TENTHS) {
                return LocketCameraProController.formatEvLabel(val);
            }
            if (option.unit.isEmpty()) {
                return Integer.toString(val);
            }
            String localizedUnit = LocketI18n.unitLabel(option);
            if ("%".equals(option.unit) || "p".equals(option.unit) || "×".equals(option.unit) || "°C".equals(option.unit)) {
                return val + localizedUnit;
            }
            return val + " " + localizedUnit;
        }
        if (option.type == LocketPatchOption.Type.BOOL) {
            return getOptionBoolean(option) ? "ON" : "OFF";
        }
        if (option.type == LocketPatchOption.Type.PRESET_CHOICE) {
            String val = getOptionString(option);
            for (LocketPatchOption.Preset p : option.presets) {
                if (val.equals(p.value)) {
                    return LocketI18n.presetLabel(option, val, p.label);
                }
            }
            return LocketI18n.presetLabel(option, val, option.presetLabelFor(val));
        }
        if (option.type == LocketPatchOption.Type.ZOOM_STOPS_TEXT) {
            try {
                return LocketZoomStopsParser.toDisplayString(getOptionString(option));
            } catch (IllegalArgumentException ignored) {
                return LocketZoomStopsParser.toDisplayString(option.defaultValue);
            }
        }
        return getOptionString(option);
    }

    public static void setOptionInt(Context context, LocketPatchOption option, int value) {
        if (option == null || !option.isNumeric()) {
            return;
        }
        int clamped = option.clampInt(value);
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null) {
            SharedPreferences.Editor editor = prefs.edit().putInt(option.prefKey, clamped);
            if (option == LocketPatchOption.CAMERA_SELF_TIMER_SEC
                    && clamped > 0 && clamped != 3 && clamped != 5 && clamped != 10) {
                editor.putInt(KEY_LAST_CUSTOM_TIMER_SEC, clamped);
            }
            if (!editor.commit()) {
                LocketPatchesLogger.warn("Settings", "Failed to persist " + option.prefKey + " = " + clamped);
            }
        }
        LocketPatchesLogger.info("Settings", "Option " + option.id + " = " + clamped);
        if (option == LocketPatchOption.ANTI_UNSEND_RETENTION_HOURS) {
            LocketUnsentStore.pruneNow();
        }
        notifyLiveOptionChanged(option);
    }

    /** Returns the last user-chosen custom non-preset timer duration (1–60 s), or {@code 0} if none. */
    public static int getLastCustomTimerSec() {
        SharedPreferences prefs = preferences();
        if (prefs == null || !prefs.contains(KEY_LAST_CUSTOM_TIMER_SEC)) {
            return 0;
        }
        try {
            int val = prefs.getInt(KEY_LAST_CUSTOM_TIMER_SEC, 0);
            if (val <= 0 || val > 60 || val == 3 || val == 5 || val == 10) {
                return 0;
            }
            return val;
        } catch (ClassCastException ignored) {
            return 0;
        }
    }

    public static void setOptionBoolean(Context context, LocketPatchOption option, boolean value) {
        if (option == null || option.type != LocketPatchOption.Type.BOOL) {
            return;
        }
        setBoolean(context, option.prefKey, value);
        notifyLiveOptionChanged(option);
    }

    public static void setOptionString(Context context, LocketPatchOption option, String value) {
        if (option == null) {
            return;
        }
        String normalized;
        if (option.type == LocketPatchOption.Type.EMOJI_TEXT) {
            normalized = LocketEmojiParser.toDisplayString(value);
        } else if (option.type == LocketPatchOption.Type.PRESET_CHOICE) {
            normalized = resolvePresetValue(option, value);
        } else if (option.type == LocketPatchOption.Type.ZOOM_STOPS_TEXT) {
            normalized = LocketZoomStopsParser.toEditableString(value);
        } else {
            return;
        }
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null && !prefs.edit().putString(option.prefKey, normalized).commit()) {
            LocketPatchesLogger.warn("Settings", "Failed to persist " + option.prefKey);
        }
        LocketPatchesLogger.info("Settings", "Option " + option.id + " = " + normalized);
        if (option == LocketPatchOption.ANTI_UNSEND_MODE) {
            LocketUnsentStore.pruneNow();
        }
        notifyLiveOptionChanged(option);
    }

    private static String resolvePresetValue(LocketPatchOption option, String candidate) {
        if (candidate != null) {
            for (LocketPatchOption.Preset p : option.presets) {
                if (candidate.equals(p.value)) {
                    return p.value;
                }
            }
        }
        return option.defaultValue;
    }

    private static void notifyLiveOptionChanged(LocketPatchOption option) {
        if (option == null || !option.isLive()) {
            return;
        }
        if (option.feature == LocketPatchFeature.CAMERA_GRID_OVERLAY) {
            LocketGridDrawable.refreshAll();
        } else if (option == LocketPatchOption.WIDGET_REFRESH_MINUTES) {
            LocketWidgetController.rescheduleNow(appContext);
        } else if (option.feature == LocketPatchFeature.CLEAN_MINIMAL_WIDGET) {
            LocketWidgetController.rescheduleNow(appContext);
            LocketCleanWidget.requestWidgetRefresh(appContext);
        } else if (option == LocketPatchOption.BACKDROP_THEME_PRESET) {
            LocketBackdropTheme.refreshMountedViews();
        } else if (option == LocketPatchOption.HIGH_REFRESH_RATE_MODE) {
            LocketLifecycle.refreshWindowFlags();
        } else if (option == LocketPatchOption.CAMERA_SELF_TIMER_SEC) {
            LocketBridgeDispatcher.pushTimerConfigFromSettings();
            LocketGridDrawable.refreshAll();
        } else if (option == LocketPatchOption.TIMER_QUICK_TOGGLE
                || option == LocketPatchOption.EXPOSURE_QUICK_TOGGLE
                || option == LocketPatchOption.FOCUS_RING_HUD
                || option == LocketPatchOption.CAMERA_FILTER_PRESET
                || option == LocketPatchOption.CAMERA_FILTER_INTENSITY_PCT
                || option == LocketPatchOption.FILTER_QUICK_TOGGLE
                || option == LocketPatchOption.FRONT_CAMERA_FILTER_PRESET) {
            LocketGridDrawable.refreshAll();
        } else if (option == LocketPatchOption.CAMERA_EXPOSURE_EV_TENTHS) {
            LocketCameraProController.applyCurrentEv();
            LocketGridDrawable.refreshAll();
        } else if (option.feature == LocketPatchFeature.WEATHER_LOCATION_SPOOFER) {
            LocketOverlayFallback.clearWeatherCache();
        } else if (option == LocketPatchOption.APP_LOCK_SCOPE || option == LocketPatchOption.APP_LOCK_TIMEOUT_SEC) {
            LocketAppLock.onSettingsChanged();
        } else if (option == LocketPatchOption.SELFIE_FLASH_PEAK_BRIGHTNESS) {
            if (!getOptionBoolean(option)) {
                LocketScreenFlash.restoreImmediate();
            }
        }
    }

    /** Live predicate for {@code PhotoOutputOptions.getQuality()} in Faster Photo Fallback. */
    public static boolean isCameraFallbackJpegQualityOverridden() {
        return isApplied(LocketPatchFeature.FASTER_PHOTO_FALLBACK)
                && isActive(LocketPatchFeature.FASTER_PHOTO_FALLBACK);
    }

    /** Live camera JPEG quality (0.60..1.00) returned to {@code PhotoOutputOptions.getQuality()}. */
    public static double getCameraFallbackJpegQuality() {
        int pct = getOptionInt(LocketPatchOption.CAMERA_JPEG_QUALITY_PCT);
        return Math.max(60, Math.min(100, pct)) / 100.0d;
    }

    /** Returns {@code true} when the user has overridden [option] away from its effective default. */
    public static boolean isOptionModified(LocketPatchOption option) {
        if (option == null) {
            return false;
        }
        SharedPreferences prefs = preferences();
        if (prefs == null || !prefs.contains(option.prefKey)) {
            return false;
        }
        if (option.isNumeric()) {
            int defVal = option.clampInt(parseIntOrDefault(effectiveDefault(option), option.minValue));
            return getOptionInt(option) != defVal;
        }
        if (option.type == LocketPatchOption.Type.BOOL) {
            boolean defVal = "true".equalsIgnoreCase(effectiveDefault(option));
            return getOptionBoolean(option) != defVal;
        }
        String defRaw = effectiveDefault(option);
        String defDisplay = defRaw;
        if (option.type == LocketPatchOption.Type.EMOJI_TEXT) {
            try {
                defDisplay = LocketEmojiParser.toDisplayString(defRaw);
            } catch (IllegalArgumentException ignored) {
                defDisplay = defRaw;
            }
        } else if (option.type == LocketPatchOption.Type.ZOOM_STOPS_TEXT) {
            try {
                defDisplay = LocketZoomStopsParser.toEditableString(defRaw);
            } catch (IllegalArgumentException ignored) {
                defDisplay = defRaw;
            }
        }
        return !getOptionString(option).equals(defDisplay);
    }

    /** Restores a single option back to its Morphe patch default (or built-in registry default). */
    public static void resetOptionToDefault(Context context, LocketPatchOption option) {
        if (option == null) {
            return;
        }
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null && (prefs.contains(option.prefKey)
                || (option == LocketPatchOption.CAMERA_SELF_TIMER_SEC && prefs.contains(KEY_LAST_CUSTOM_TIMER_SEC)))) {
            SharedPreferences.Editor editor = prefs.edit().remove(option.prefKey);
            if (option == LocketPatchOption.CAMERA_SELF_TIMER_SEC) {
                editor.remove(KEY_LAST_CUSTOM_TIMER_SEC);
            }
            if (!editor.commit()) {
                LocketPatchesLogger.warn("Settings", "Failed to reset " + option.prefKey);
            }
        }
        LocketPatchesLogger.info("Settings", "Reset option " + option.id + " to default");
        notifyLiveOptionChanged(option);
    }

    /** Formats a compact one-line summary of all sub-options belonging to [feature]. */
    public static String formatFeatureOptionsSummary(LocketPatchFeature feature) {
        List<LocketPatchOption> options = LocketPatchOption.forFeature(feature);
        if (options.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(64);
        for (int i = 0; i < options.size(); i++) {
            LocketPatchOption opt = options.get(i);
            if (i > 0) {
                sb.append(" · ");
            }
            sb.append(formatCompactOptionToken(opt));
        }
        return sb.toString();
    }

    private static String stripDefaultAnnotations(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text
                .replace(" (Default)", "")
                .replace(" (Mặc định)", "")
                .replace(" — Default", "")
                .replace(" — Mặc định", "")
                .trim();
    }

    private static String formatCompactOptionToken(LocketPatchOption option) {
        switch (option) {
            case CAPTIONS_UNCAP_HISTORY:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Full History", "Đủ chữ Lịch sử")
                        : LocketI18n.t("Capped History", "Cắt dòng Lịch sử");
            case QUICK_REACTIONS_PIN_ORDER:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Pinned", "Cố định")
                        : LocketI18n.t("Smart sort", "Tự sắp xếp");
            case CATCH_UP_ALWAYS_OPEN:
                return LocketI18n.t("Always open: ", "Luôn mở: ") + (getOptionBoolean(option) ? "ON" : "OFF");
            case UNSEND_SKIP_CONFIRMATION:
                return LocketI18n.t("Skip prompts: ", "Bỏ hỏi: ") + (getOptionBoolean(option) ? "ON" : "OFF");
            case VIDEO_MAX_SIZE_MIB:
                return LocketI18n.t("Max ", "Tối đa ") + formatOptionValue(option);
            case GRID_STYLE: {
                String style = getOptionString(option);
                if (LocketGridDrawable.STYLE_GRID4.equals(style)) {
                    return "4×4";
                }
                if (LocketGridDrawable.STYLE_GOLDEN.equals(style)) {
                    return LocketI18n.t("Golden", "Tỷ lệ vàng");
                }
                if (LocketGridDrawable.STYLE_CROSSHAIR.equals(style)) {
                    return LocketI18n.t("Crosshair", "Tâm ngắm");
                }
                return "3×3";
            }
            case GRID_QUICK_TOGGLE:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Quick btn ON", "Nút lưới ON")
                        : LocketI18n.t("Quick btn OFF", "Nút lưới OFF");
            case ZOOM_TAP_STOPS_LIST:
                return stripDefaultAnnotations(formatOptionValue(option));
            case TIMESTAMPS_24_HOUR:
                return getOptionBoolean(option) ? "24h" : "12h";
            case TIMESTAMPS_ALWAYS_IN_CHAT:
                return getOptionBoolean(option)
                        ? LocketI18n.t("All chat bubbles", "Mọi tin nhắn")
                        : LocketI18n.t("Grouped chat", "Gộp giờ chat");
            case WIDGET_REFRESH_MINUTES: {
                int min = getOptionInt(option);
                return min == 0
                        ? LocketI18n.t("Manual only", "Chỉ thủ công")
                        : LocketI18n.t("Every " + min + " min", "Mỗi " + min + " phút");
            }
            case ANTI_UNSEND_SHOW_BADGE:
                return getOptionBoolean(option)
                        ? LocketI18n.t("[unsent] badge ON", "Nhãn [unsent] ON")
                        : LocketI18n.t("No badge", "Không nhãn");
            case VOLUME_KEY_ACTION: {
                String mode = getOptionString(option);
                if ("zoom_smooth".equals(mode)) {
                    return LocketI18n.t("Vol: Smooth ±0.5×", "Âm lượng: Zoom ±0.5×");
                }
                if ("shutter".equals(mode)) {
                    return LocketI18n.t("Vol: Stock shutter", "Âm lượng: Chụp gốc");
                }
                if ("system".equals(mode)) {
                    return LocketI18n.t("Vol: System", "Âm lượng: Hệ thống");
                }
                return LocketI18n.t("Vol: Zoom stops", "Âm lượng: Mức zoom");
            }
            case CAMERA_SELF_TIMER_SEC: {
                int sec = getOptionInt(option);
                return sec <= 0
                        ? LocketI18n.t("Timer OFF", "Hẹn giờ OFF")
                        : LocketI18n.t("Timer " + sec + "s", "Hẹn giờ " + sec + "s");
            }
            case TIMER_QUICK_TOGGLE:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Timer btn ON", "Nút hẹn giờ ON")
                        : LocketI18n.t("Timer btn OFF", "Nút hẹn giờ OFF");
            case SILENCE_DAILY_STREAK_REMINDERS:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Reminders muted", "Tắt nhắc chuỗi")
                        : LocketI18n.t("Reminders on", "Bật nhắc chuỗi");
            case SILENCE_ROLLCALL_PROMPTS:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Rollcall prompts muted", "Tắt nhắc Rollcall")
                        : LocketI18n.t("Prompts on", "Bật nhắc Rollcall");
            case HIDE_STREAK_COUNTERS_UI:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Counters hidden", "Ẩn đếm chuỗi")
                        : LocketI18n.t("Counters visible", "Hiện đếm chuỗi");
            case WIDGET_STEALTH_OPEN:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Stealth open ON", "Mở ẩn ON")
                        : LocketI18n.t("Stealth open OFF", "Mở ẩn OFF");
            case APP_LOCK_SCOPE: {
                String scope = getOptionString(option);
                if (LocketAppLock.SCOPE_APP.equals(scope)) {
                    return LocketI18n.t("App only", "Chỉ ứng dụng");
                }
                if (LocketAppLock.SCOPE_CHAT.equals(scope)) {
                    return LocketI18n.t("Chat only", "Chỉ Chat");
                }
                return LocketI18n.t("App & Chat", "Ứng dụng & Chat");
            }
            case APP_LOCK_TIMEOUT_SEC:
                return LocketI18n.t("Timeout: ", "Khóa lại: ") + stripDefaultAnnotations(formatOptionValue(option));
            case DEFAULT_START_TAB_TARGET: {
                String tab = getOptionString(option);
                if ("history".equals(tab)) {
                    return LocketI18n.t("History", "Lịch sử");
                }
                if ("chat".equals(tab)) {
                    return "Chat";
                }
                return "Camera";
            }
            case SELFIE_FLASH_TONE: {
                String tone = getOptionString(option);
                if (LocketScreenFlash.TONE_WARM.equals(tone)) {
                    return LocketI18n.t("Warm", "Ấm");
                }
                if (LocketScreenFlash.TONE_ROSE.equals(tone)) {
                    return LocketI18n.t("Rose", "Hồng");
                }
                if (LocketScreenFlash.TONE_GOLD.equals(tone)) {
                    return LocketI18n.t("Gold", "Vàng");
                }
                return LocketI18n.t("White", "Trắng");
            }
            case SELFIE_FLASH_PEAK_BRIGHTNESS:
                return getOptionBoolean(option)
                        ? LocketI18n.t("100% brightness", "Sáng 100%")
                        : LocketI18n.t("Stock brightness", "Độ sáng gốc");
            case TORCH_AUTO_OFF_AFTER_CAPTURE:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Auto-off", "Tự tắt")
                        : LocketI18n.t("Stay on", "Giữ sáng");
            case FRIEND_MUTE_ALLOW_DMS:
                return LocketI18n.t("Allow DMs: ", "Cho phép DM: ") + (getOptionBoolean(option) ? "ON" : "OFF");
            case VIDEO_START_MUTED:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Start muted", "Tắt tiếng đầu")
                        : LocketI18n.t("Sound ON", "Có tiếng");
            case WIDGET_HIDE_CAPTIONS:
                return getOptionBoolean(option)
                        ? LocketI18n.t("No captions", "Ẩn chú thích")
                        : LocketI18n.t("Show captions", "Hiện chú thích");
            case WIDGET_HIDE_SENDER_AVATAR:
                return getOptionBoolean(option)
                        ? LocketI18n.t("No avatar", "Ẩn avatar")
                        : LocketI18n.t("Show avatar", "Hiện avatar");
            case WIDGET_HIDE_BADGES:
                return getOptionBoolean(option)
                        ? LocketI18n.t("No badges", "Ẩn huy hiệu")
                        : LocketI18n.t("Show badges", "Hiện huy hiệu");
            case WIDGET_HIDE_FRAME:
                return getOptionBoolean(option)
                        ? LocketI18n.t("No frame", "Ẩn khung")
                        : LocketI18n.t("Show frame", "Hiện khung");
            case CAMERA_EXPOSURE_EV_TENTHS:
                return LocketCameraProController.formatEvLabel(getOptionInt(option));
            case EXPOSURE_QUICK_TOGGLE:
                return getOptionBoolean(option)
                        ? LocketI18n.t("EV btn ON", "Nút EV ON")
                        : LocketI18n.t("EV btn OFF", "Nút EV OFF");
            case FOCUS_RING_HUD:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Focus ring ON", "Vòng nét ON")
                        : LocketI18n.t("Focus ring OFF", "Vòng nét OFF");
            case VIP_AUTO_SAVE_SUBFOLDER:
                return getOptionBoolean(option)
                        ? LocketI18n.t("VIP subfolder", "Thư mục VIP")
                        : "DCIM/Locket";
            case SPOOF_WEATHER_ENABLED:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Weather spoof ON", "Giả lập thời tiết ON")
                        : LocketI18n.t("Weather spoof OFF", "Giả lập thời tiết OFF");
            case SPOOF_WEATHER_DAYLIGHT:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Daytime", "Ban ngày")
                        : LocketI18n.t("Nighttime", "Ban đêm");
            case SPOOF_LOCATION_ENABLED:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Location spoof ON", "Giả lập vị trí ON")
                        : LocketI18n.t("Location spoof OFF", "Giả lập vị trí OFF");
            case CAMERA_JPEG_QUALITY_PCT:
                return "JPEG " + formatOptionValue(option);
            case FILTER_QUICK_TOGGLE:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Filter btn ON", "Nút lọc ON")
                        : LocketI18n.t("Filter btn OFF", "Nút lọc OFF");
            case CAMERA_FILM_EFFECT: {
                String fx = getOptionString(option);
                if ("off".equals(fx)) {
                    return LocketI18n.t("FX OFF", "Hạt phim OFF");
                }
                return stripDefaultAnnotations(formatOptionValue(option));
            }
            case PRO_MIST_BLOOM: {
                String mist = getOptionString(option);
                if ("off".equals(mist)) {
                    return LocketI18n.t("Bloom OFF", "Pro-Mist OFF");
                }
                return stripDefaultAnnotations(formatOptionValue(option));
            }
            case ARCHIVAL_CAMERA_FRAME: {
                String frame = getOptionString(option);
                if ("off".equals(frame)) {
                    return LocketI18n.t("Frame OFF", "Khung OFF");
                }
                return stripDefaultAnnotations(formatOptionValue(option));
            }
            case VIDEO_FILTER_SYNC:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Filter ON", "Lọc màu ON")
                        : LocketI18n.t("Filter OFF", "Lọc màu OFF");
            case VIDEO_DATE_STAMP_SYNC:
                return getOptionBoolean(option)
                        ? LocketI18n.t("Date stamp ON", "Dấu ngày ON")
                        : LocketI18n.t("Date stamp OFF", "Dấu ngày OFF");
            case VIDEO_NO_CROP_FIT:
                return getOptionBoolean(option)
                        ? LocketI18n.t("No-Crop ON", "Không cắt ON")
                        : LocketI18n.t("Square crop", "Cắt vuông");
            default:
                return stripDefaultAnnotations(formatOptionValue(option));
        }
    }

    private static int parseIntOrDefault(String raw, int fallback) {
        if (raw == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    /** Called directly by live Dalvik hooks (`invoke-static {v0}, ...->isActive(Ljava/lang/String;)Z`). */
    public static boolean isActive(String featureId) {
        return isActive(LocketPatchFeature.fromId(featureId));
    }

    public static int getAppliedPatchCount() {
        Set<String> groups = new HashSet<>();
        synchronized (APPLIED) {
            for (LocketPatchFeature f : APPLIED) {
                groups.add(f.patchGroup);
            }
        }
        return 1 + groups.size(); // Settings menu + distinct applied patches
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
        boolean paused = isPaused();
        StringBuilder sb = new StringBuilder();
        sb.append("Locket Patches v").append(BuildConfig.BUNDLE_VERSION).append('\n');
        sb.append("Locket version: ").append(getLocketVersion(context)).append('\n');
        sb.append("Android: ").append(Build.VERSION.RELEASE)
                .append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("Paused: ").append(paused).append('\n');
        sb.append("Viewfinder icons: ").append(isViewfinderIconsVisible() ? "visible" : "hidden").append('\n');
        sb.append("Log mode: ").append(getLogMode().id).append('\n');
        int rcCount = LocketRemoteConfigStore.getOverrideCount();
        if (rcCount > 0) {
            sb.append("RC overrides: ").append(rcCount).append('\n');
        }
        sb.append("Applied patches (").append(getAppliedPatchCount()).append("):\n");
        sb.append("- Settings menu: ON\n");
        for (LocketPatchFeature feature : LocketPatchFeature.values()) {
            if (!isApplied(feature)) {
                continue;
            }
            boolean enabled = isEnabled(feature);
            sb.append("- ").append(feature.title).append(": ").append(enabled ? "ON" : "OFF");
            if (paused && feature.isToggleable() && enabled) {
                sb.append(" (paused)");
            }
            sb.append('\n');
            List<LocketPatchOption> options = LocketPatchOption.forFeature(feature);
            for (LocketPatchOption opt : options) {
                sb.append("  * ").append(opt.title).append(": ").append(formatOptionValue(opt)).append('\n');
            }
        }
        return sb.toString().trim();
    }

    public static void resetToDefaults(Context context) {
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null && !prefs.edit().clear().commit()) {
            LocketPatchesLogger.warn("Settings", "Failed to persist reset to defaults");
        }
        LocketI18n.setLanguage(context, LocketI18n.LANG_EN);
        LocketAppIconManager.resetToDefaultIcon(context);
        LocketPatchesLogger.applyMode(getLogMode());
        LocketGridDrawable.refreshAll();
        LocketCameraProController.applyCurrentEv();
        LocketOverlayFallback.clearWeatherCache();
        LocketBridgeDispatcher.cancelTimerCountdown();
        LocketBackdropTheme.refreshMountedViews();
        LocketWidgetController.rescheduleNow(appContext);
        LocketCleanWidget.requestWidgetRefresh(appContext);
        LocketBridgeDispatcher.pushTimerConfigFromSettings();
        LocketAppLock.onSettingsChanged();
        LocketLifecycle.refreshWindowFlags();
        LocketScreenFlash.restoreImmediate();
        markPendingRestart();
        LocketPatchesLogger.info("Settings", "Reset all toggles to defaults");
    }

    /** Package-private accessor used by {@link LocketBackupManager} for atomic backup restore. */
    static SharedPreferences getSharedPreferencesForBackup() {
        return preferences();
    }

    /**
     * Persists synchronously with {@code commit()} (tiny XML, user-initiated only) so the
     * "Restart Locket" action, which kills the process right after, never drops the last toggle
     * still queued by {@code apply()}.
     */
    private static void setBoolean(Context context, String key, boolean value) {
        init(context);
        SharedPreferences prefs = preferences();
        if (prefs != null && !prefs.edit().putBoolean(key, value).commit()) {
            LocketPatchesLogger.warn("Settings", "Failed to persist " + key + " = " + value);
        }
        LocketPatchesLogger.info("Settings", "Toggle " + key + " = " + value);
    }

    /**
     * Returns the cached preferences instance: live Dalvik hooks call {@link #isActive(String)} on
     * hot paths (analytics dispatch, share export), so this skips {@code ContextImpl}'s locked
     * name-to-file lookup after the first call.
     */
    private static SharedPreferences preferences() {
        SharedPreferences prefs = cachedPrefs;
        if (prefs != null) {
            return prefs;
        }
        Context context = appContext;
        if (context == null) {
            return null;
        }
        prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        cachedPrefs = prefs;
        return prefs;
    }
}
