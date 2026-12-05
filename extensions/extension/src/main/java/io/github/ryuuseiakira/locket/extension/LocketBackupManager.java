// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketBackupManager.java
// Java / Android API 26+ / Versioned JSON export & atomic validated import for Locket Patches settings

package io.github.ryuuseiakira.locket.extension;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONException;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Serializes and atomically restores Locket Patches toggles, sub-options, Remote Config overrides,
 * and (opt-in) the 1-on-1 Anti-unsend DM vault using versioned JSON ({@code schemaVersion: 1}).
 */
@SuppressWarnings("unused")
public final class LocketBackupManager {

    public static final int SCHEMA_VERSION = 1;
    public static final String DEFAULT_FILENAME = "locket-patches-backup.json";

    private LocketBackupManager() {
    }

    /** Validated in-memory restore plan produced by {@link #parseBackupJson(String)} before any write. */
    public static final class ImportPlan {
        public final int schemaVersion;
        public final String bundleVersion;
        public final Boolean paused;
        public final String logMode;
        public final Boolean viewfinderIconsVisible;
        public final Integer lastCustomTimerSec;
        public final Map<LocketPatchFeature, Boolean> features;
        public final Map<LocketPatchOption, Object> options;
        public final Map<String, String> rcOverrides;
        public final boolean hasRcOverrides;
        public final String unsentVaultJson;
        public final String friendMutesJson;

        ImportPlan(
                int schemaVersion,
                String bundleVersion,
                Boolean paused,
                String logMode,
                Boolean viewfinderIconsVisible,
                Integer lastCustomTimerSec,
                Map<LocketPatchFeature, Boolean> features,
                Map<LocketPatchOption, Object> options,
                Map<String, String> rcOverrides,
                boolean hasRcOverrides,
                String unsentVaultJson
        ) {
            this(
                    schemaVersion,
                    bundleVersion,
                    paused,
                    logMode,
                    viewfinderIconsVisible,
                    lastCustomTimerSec,
                    features,
                    options,
                    rcOverrides,
                    hasRcOverrides,
                    unsentVaultJson,
                    null
            );
        }

        ImportPlan(
                int schemaVersion,
                String bundleVersion,
                Boolean paused,
                String logMode,
                Boolean viewfinderIconsVisible,
                Integer lastCustomTimerSec,
                Map<LocketPatchFeature, Boolean> features,
                Map<LocketPatchOption, Object> options,
                Map<String, String> rcOverrides,
                boolean hasRcOverrides,
                String unsentVaultJson,
                String friendMutesJson
        ) {
            this.schemaVersion = schemaVersion;
            this.bundleVersion = bundleVersion;
            this.paused = paused;
            this.logMode = logMode;
            this.viewfinderIconsVisible = viewfinderIconsVisible;
            this.lastCustomTimerSec = lastCustomTimerSec;
            this.features = features;
            this.options = options;
            this.rcOverrides = rcOverrides;
            this.hasRcOverrides = hasRcOverrides;
            this.unsentVaultJson = unsentVaultJson;
            this.friendMutesJson = friendMutesJson;
        }

        public String summaryLine() {
            StringBuilder sb = new StringBuilder(96);
            sb.append(features.size()).append(" toggles, ")
                    .append(options.size()).append(" options");
            if (!rcOverrides.isEmpty()) {
                sb.append(", ").append(rcOverrides.size()).append(" RC overrides");
            }
            if (unsentVaultJson != null) {
                sb.append(", unsent vault");
            }
            if (friendMutesJson != null) {
                sb.append(", friend mutes");
            }
            return sb.toString();
        }
    }

    /** Builds a formatted JSON v1 backup from live settings, RC overrides, and optional unsent vault. */
    public static String exportBackupJson(Context context, boolean includeUnsentVault) {
        LocketPatchesSettings.init(context);
        Map<LocketPatchFeature, Boolean> features = new LinkedHashMap<>();
        for (LocketPatchFeature feature : LocketPatchFeature.values()) {
            if (feature.isToggleable()) {
                features.put(feature, Boolean.valueOf(LocketPatchesSettings.isEnabled(feature)));
            }
        }
        Map<LocketPatchOption, Object> options = new LinkedHashMap<>();
        for (LocketPatchOption option : LocketPatchOption.values()) {
            if (option.isNumeric()) {
                options.put(option, Integer.valueOf(LocketPatchesSettings.getOptionInt(option)));
            } else if (option.type == LocketPatchOption.Type.BOOL) {
                options.put(option, Boolean.valueOf(LocketPatchesSettings.getOptionBoolean(option)));
            } else {
                options.put(option, LocketPatchesSettings.getOptionString(option));
            }
        }
        Map<String, String> rcOverrides = LocketRemoteConfigStore.exportOverridesMap();
        String vaultJson = includeUnsentVault ? LocketUnsentStore.exportRawVaultJson() : null;
        LocketFriendMuteStore.init(context);
        String friendMutesJson = LocketFriendMuteStore.exportRawJson();
        return buildBackupJson(
                BuildConfig.BUNDLE_VERSION,
                formatIsoUtc(System.currentTimeMillis()),
                LocketPatchesSettings.isPaused(),
                LocketPatchesSettings.getLogMode().id,
                LocketPatchesSettings.isViewfinderIconsVisible(),
                LocketPatchesSettings.getLastCustomTimerSec(),
                features,
                options,
                rcOverrides,
                vaultJson,
                friendMutesJson
        );
    }

    /** Pure deterministic JSON v1 serializer shared by live export and JVM unit tests. */
    public static String buildBackupJson(
            String bundleVersion,
            String exportedAtIso,
            boolean paused,
            String logMode,
            boolean viewfinderIconsVisible,
            int lastCustomTimerSec,
            Map<LocketPatchFeature, Boolean> features,
            Map<LocketPatchOption, Object> options,
            Map<String, String> rcOverrides,
            String unsentVaultJson
    ) {
        return buildBackupJson(
                bundleVersion,
                exportedAtIso,
                paused,
                logMode,
                viewfinderIconsVisible,
                lastCustomTimerSec,
                features,
                options,
                rcOverrides,
                unsentVaultJson,
                null
        );
    }

    /** Pure deterministic JSON v1 serializer including optional unsent vault and friend mutes. */
    public static String buildBackupJson(
            String bundleVersion,
            String exportedAtIso,
            boolean paused,
            String logMode,
            boolean viewfinderIconsVisible,
            int lastCustomTimerSec,
            Map<LocketPatchFeature, Boolean> features,
            Map<LocketPatchOption, Object> options,
            Map<String, String> rcOverrides,
            String unsentVaultJson,
            String friendMutesJson
    ) {
        try {
            JSONObject root = new JSONObject();
            root.put("schemaVersion", SCHEMA_VERSION);
            root.put("bundleVersion", bundleVersion != null ? bundleVersion : "unknown");
            root.put("exportedAt", exportedAtIso != null ? exportedAtIso : "");

            JSONObject prefsObj = new JSONObject();
            prefsObj.put("paused", paused);
            prefsObj.put("logMode", logMode != null ? logMode : LocketPatchesLogger.LogMode.STANDARD.id);
            prefsObj.put("viewfinderIconsVisible", viewfinderIconsVisible);
            if (lastCustomTimerSec > 0 && lastCustomTimerSec <= 60) {
                prefsObj.put("lastCustomTimerSec", lastCustomTimerSec);
            }
            root.put("prefs", prefsObj);

            JSONObject featObj = new JSONObject();
            if (features != null) {
                for (Map.Entry<LocketPatchFeature, Boolean> e : features.entrySet()) {
                    if (e.getKey() != null && e.getKey().isToggleable() && e.getValue() != null) {
                        featObj.put(e.getKey().id, e.getValue().booleanValue());
                    }
                }
            }
            root.put("features", featObj);

            JSONObject optObj = new JSONObject();
            if (options != null) {
                for (Map.Entry<LocketPatchOption, Object> e : options.entrySet()) {
                    if (e.getKey() != null && e.getValue() != null) {
                        optObj.put(e.getKey().id, e.getValue());
                    }
                }
            }
            root.put("options", optObj);

            JSONObject rcObj = new JSONObject();
            if (rcOverrides != null) {
                for (Map.Entry<String, String> e : rcOverrides.entrySet()) {
                    if (e.getKey() != null && !e.getKey().isEmpty() && e.getValue() != null) {
                        rcObj.put(e.getKey(), e.getValue());
                    }
                }
            }
            root.put("rcOverrides", rcObj);

            if (unsentVaultJson != null && !unsentVaultJson.trim().isEmpty()) {
                try {
                    JSONObject vaultObj = new JSONObject(unsentVaultJson);
                    if (vaultObj.has("conversations")) {
                        root.put("unsentVault", vaultObj);
                    }
                } catch (JSONException ignored) {
                    // Skip malformed vault snapshot during export.
                }
            }
            if (friendMutesJson != null && !friendMutesJson.trim().isEmpty()) {
                try {
                    JSONObject friendMutesObj = new JSONObject(friendMutesJson.trim());
                    if (friendMutesObj.length() > 0) {
                        root.put("friendMutes", friendMutesObj);
                    }
                } catch (JSONException ignored) {
                    // Skip malformed friend-mutes snapshot during export.
                }
            }
            return root.toString(2);
        } catch (JSONException ex) {
            throw new IllegalStateException("Failed serializing backup JSON: " + ex.getMessage(), ex);
        }
    }

    /**
     * Validates a raw backup JSON string and returns a sanitized {@link ImportPlan} without
     * mutating any persistent state. Throws {@link IllegalArgumentException} on invalid input.
     */
    public static ImportPlan parseBackupJson(String rawJson) {
        if (rawJson == null || rawJson.trim().isEmpty()) {
            throw new IllegalArgumentException("Backup file is empty.");
        }
        JSONObject root;
        try {
            root = new JSONObject(rawJson.trim());
        } catch (JSONException ex) {
            throw new IllegalArgumentException("Invalid JSON: " + ex.getMessage(), ex);
        }

        int version = root.optInt("schemaVersion", -1);
        if (version != SCHEMA_VERSION) {
            throw new IllegalArgumentException(
                    "Unsupported backup schemaVersion: " + version + " (expected " + SCHEMA_VERSION + ")."
            );
        }
        String bundleVersion = root.optString("bundleVersion", "unknown");

        Boolean paused = null;
        String logMode = null;
        Boolean viewfinderIconsVisible = null;
        Integer lastCustomTimerSec = null;
        JSONObject prefsObj = root.optJSONObject("prefs");
        if (prefsObj != null) {
            if (prefsObj.has("paused") && prefsObj.opt("paused") instanceof Boolean) {
                paused = Boolean.valueOf(prefsObj.optBoolean("paused"));
            }
            if (prefsObj.has("logMode") && prefsObj.opt("logMode") instanceof String) {
                logMode = LocketPatchesLogger.LogMode.fromId(prefsObj.optString("logMode")).id;
            }
            if (prefsObj.has("viewfinderIconsVisible") && prefsObj.opt("viewfinderIconsVisible") instanceof Boolean) {
                viewfinderIconsVisible = Boolean.valueOf(prefsObj.optBoolean("viewfinderIconsVisible"));
            }
            if (prefsObj.has("lastCustomTimerSec") && prefsObj.opt("lastCustomTimerSec") instanceof Number) {
                int sec = prefsObj.optInt("lastCustomTimerSec", 0);
                if (sec > 0 && sec <= 60 && sec != 3 && sec != 5 && sec != 10) {
                    lastCustomTimerSec = Integer.valueOf(sec);
                }
            }
        }

        Map<LocketPatchFeature, Boolean> features = new LinkedHashMap<>();
        JSONObject featObj = root.optJSONObject("features");
        if (featObj != null) {
            Iterator<String> keys = featObj.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                LocketPatchFeature feature = LocketPatchFeature.fromId(id);
                if (feature == null || !feature.isToggleable()) {
                    continue;
                }
                Object val = featObj.opt(id);
                if (val instanceof Boolean) {
                    features.put(feature, (Boolean) val);
                }
            }
        }

        Map<LocketPatchOption, Object> options = new LinkedHashMap<>();
        JSONObject optObj = root.optJSONObject("options");
        if (optObj != null) {
            Iterator<String> keys = optObj.keys();
            while (keys.hasNext()) {
                String id = keys.next();
                LocketPatchOption option = LocketPatchOption.fromId(id);
                if (option == null) {
                    continue;
                }
                Object raw = optObj.opt(id);
                if (raw == null || raw == JSONObject.NULL) {
                    continue;
                }
                Object sanitized = sanitizeOptionValue(option, raw);
                if (sanitized != null) {
                    options.put(option, sanitized);
                }
            }
        }

        Map<String, String> rcOverrides = new LinkedHashMap<>();
        JSONObject rcObj = root.optJSONObject("rcOverrides");
        boolean hasRcOverrides = rcObj != null;
        if (rcObj != null) {
            Iterator<String> keys = rcObj.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                if (key == null || key.trim().isEmpty()) {
                    continue;
                }
                Object val = rcObj.opt(key);
                if (val instanceof String) {
                    rcOverrides.put(key, (String) val);
                }
            }
        }

        String unsentVaultJson = null;
        JSONObject vaultObj = root.optJSONObject("unsentVault");
        if (vaultObj != null && vaultObj.optJSONObject("conversations") != null) {
            unsentVaultJson = vaultObj.toString();
        }

        String friendMutesJson = null;
        JSONObject friendMutesObj = root.optJSONObject("friendMutes");
        if (friendMutesObj != null && friendMutesObj.length() > 0) {
            friendMutesJson = friendMutesObj.toString();
        }

        if (features.isEmpty() && options.isEmpty() && !hasRcOverrides
                && prefsObj == null && unsentVaultJson == null && friendMutesJson == null) {
            throw new IllegalArgumentException("Backup contains no recognized Locket Patches settings.");
        }

        return new ImportPlan(
                version,
                bundleVersion,
                paused,
                logMode,
                viewfinderIconsVisible,
                lastCustomTimerSec,
                features,
                options,
                rcOverrides,
                hasRcOverrides,
                unsentVaultJson,
                friendMutesJson
        );
    }

    /** Atomically commits a validated {@link ImportPlan} and refreshes all live subsystems. */
    public static void applyImportPlan(Context context, ImportPlan plan) {
        if (context == null || plan == null) {
            throw new IllegalArgumentException("Missing context or import plan.");
        }
        LocketPatchesSettings.init(context);

        // 1. Atomic SharedPreferences replace for main settings.
        SharedPreferences prefs = LocketPatchesSettings.getSharedPreferencesForBackup();
        if (prefs != null) {
            SharedPreferences.Editor editor = prefs.edit().clear();
            if (plan.paused != null) {
                editor.putBoolean(LocketPatchesSettings.KEY_PAUSED, plan.paused.booleanValue());
            }
            if (plan.logMode != null) {
                editor.putString(LocketPatchesSettings.KEY_LOG_MODE, plan.logMode);
            }
            if (plan.viewfinderIconsVisible != null) {
                editor.putBoolean(
                        LocketPatchesSettings.KEY_VIEWFINDER_ICONS_VISIBLE,
                        plan.viewfinderIconsVisible.booleanValue()
                );
            }
            if (plan.lastCustomTimerSec != null) {
                editor.putInt(
                        LocketPatchesSettings.KEY_LAST_CUSTOM_TIMER_SEC,
                        plan.lastCustomTimerSec.intValue()
                );
            }
            for (Map.Entry<LocketPatchFeature, Boolean> e : plan.features.entrySet()) {
                editor.putBoolean(e.getKey().prefKey, e.getValue().booleanValue());
            }
            for (Map.Entry<LocketPatchOption, Object> e : plan.options.entrySet()) {
                LocketPatchOption opt = e.getKey();
                Object val = e.getValue();
                if (opt.isNumeric() && val instanceof Integer) {
                    editor.putInt(opt.prefKey, ((Integer) val).intValue());
                } else if (opt.type == LocketPatchOption.Type.BOOL && val instanceof Boolean) {
                    editor.putBoolean(opt.prefKey, ((Boolean) val).booleanValue());
                } else if (val instanceof String) {
                    editor.putString(opt.prefKey, (String) val);
                }
            }
            if (!editor.commit()) {
                throw new IllegalStateException("Failed committing restored SharedPreferences.");
            }
        }

        // 2. Atomic replace for Remote Config overrides (only when present in backup JSON).
        if (plan.hasRcOverrides) {
            LocketRemoteConfigStore.replaceAllOverrides(plan.rcOverrides);
        }

        // 3. Optional restore for Anti-unsend DM vault.
        if (plan.unsentVaultJson != null) {
            LocketUnsentStore.importRawVaultJson(plan.unsentVaultJson);
        }

        // 4. Optional restore for per-friend feed & notification mutes.
        if (plan.friendMutesJson != null) {
            LocketFriendMuteStore.importRawJson(context, plan.friendMutesJson);
        }

        // 5. Refresh all live subsystems and mark pending restart for JS-side options.
        LocketPatchesLogger.applyMode(LocketPatchesSettings.getLogMode());
        LocketGridDrawable.refreshAll();
        LocketBridgeDispatcher.cancelTimerCountdown();
        LocketWidgetController.rescheduleNow(context.getApplicationContext());
        LocketBridgeDispatcher.pushTimerConfigFromSettings();
        LocketAppLock.onSettingsChanged();
        LocketScreenFlash.restoreImmediate();
        LocketPatchesSettings.markPendingRestart();
        LocketPatchesLogger.info("Backup", "Restored backup (" + plan.summaryLine() + ")");
    }

    private static Object sanitizeOptionValue(LocketPatchOption option, Object raw) {
        if (option.isNumeric()) {
            if (raw instanceof Number) {
                return Integer.valueOf(option.clampInt(((Number) raw).intValue()));
            }
            if (raw instanceof String) {
                try {
                    return Integer.valueOf(option.clampInt(Integer.parseInt(((String) raw).trim())));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
            return null;
        }
        if (option.type == LocketPatchOption.Type.BOOL) {
            if (raw instanceof Boolean) {
                return raw;
            }
            if (raw instanceof String) {
                String trimmed = ((String) raw).trim();
                if ("true".equalsIgnoreCase(trimmed)) {
                    return Boolean.TRUE;
                }
                if ("false".equalsIgnoreCase(trimmed)) {
                    return Boolean.FALSE;
                }
                return null;
            }
            return null;
        }
        if (!(raw instanceof String)) {
            return null;
        }
        String str = (String) raw;
        if (option.type == LocketPatchOption.Type.PRESET_CHOICE) {
            for (LocketPatchOption.Preset p : option.presets) {
                if (str.equals(p.value)) {
                    return p.value;
                }
            }
            return option.defaultValue;
        }
        if (option.type == LocketPatchOption.Type.EMOJI_TEXT) {
            try {
                return LocketEmojiParser.toDisplayString(str);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        if (option.type == LocketPatchOption.Type.ZOOM_STOPS_TEXT) {
            try {
                return LocketZoomStopsParser.toEditableString(str);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return str;
    }

    private static String formatIsoUtc(long epochMs) {
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
        return fmt.format(new Date(epochMs));
    }
}
