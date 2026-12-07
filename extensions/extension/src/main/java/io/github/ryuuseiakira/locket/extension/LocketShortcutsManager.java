// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketShortcutsManager.java
// Java / Android API 26+ / Dynamic Android launcher app-icon shortcuts & deep-link target router
//
// Upstream concept & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (4 dynamic launcher shortcuts concept)

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Publishes 4 dynamic Android launcher app-icon shortcuts ({@code Quick Camera}, {@code History},
 * {@code Chat}, and {@code Akira Patches Settings}) via {@link ShortcutManager} and handles
 * incoming {@link #EXTRA_SHORTCUT_TARGET} launch intents.
 */
@SuppressWarnings("unused")
public final class LocketShortcutsManager {

    public static final String EXTRA_SHORTCUT_TARGET = "lp_shortcut_target";
    public static final String TARGET_CAMERA = "camera";
    public static final String TARGET_HISTORY = "history";
    public static final String TARGET_CHAT = "chat";
    public static final String TARGET_SETTINGS = "settings";

    private static final String SHORTCUT_CAMERA = "lp_sc_camera";
    private static final String SHORTCUT_HISTORY = "lp_sc_history";
    private static final String SHORTCUT_CHAT = "lp_sc_chat";
    private static final String SHORTCUT_SETTINGS = "lp_sc_settings";

    private LocketShortcutsManager() {
    }

    /** Registers or clears dynamic launcher shortcuts based on current Settings state. */
    public static void syncShortcuts(Context context) {
        if (context == null) {
            return;
        }
        try {
            ShortcutManager sm = context.getSystemService(ShortcutManager.class);
            if (sm == null) {
                return;
            }
            boolean enabled = !LocketPatchesSettings.isPaused()
                    && LocketPatchesSettings.isApplied(LocketPatchFeature.QUICK_TILE_SHORTCUTS)
                    && LocketPatchesSettings.isActive(LocketPatchFeature.QUICK_TILE_SHORTCUTS);
            if (!enabled) {
                sm.removeDynamicShortcuts(Arrays.asList(
                        SHORTCUT_CAMERA, SHORTCUT_HISTORY, SHORTCUT_CHAT, SHORTCUT_SETTINGS
                ));
                return;
            }
            Icon icon = resolveShortcutIcon(context);
            List<ShortcutInfo> shortcuts = Arrays.asList(
                    buildInfo(context, SHORTCUT_CAMERA, "Quick Camera", "Open Locket Camera", TARGET_CAMERA, icon, 0),
                    buildInfo(context, SHORTCUT_HISTORY, "History", "Open Moments History", TARGET_HISTORY, icon, 1),
                    buildInfo(context, SHORTCUT_CHAT, "Chat", "Open Locket Chat", TARGET_CHAT, icon, 2),
                    buildInfo(context, SHORTCUT_SETTINGS, "Akira Patches", "Open Patch Settings", TARGET_SETTINGS, icon, 3)
            );
            sm.setDynamicShortcuts(shortcuts);
        } catch (Throwable t) {
            LocketPatchesLogger.debug("Shortcuts", "Shortcut sync skipped: " + t.getMessage());
        }
    }

    /** Builds a launch intent targeting {@code com.locket.Locket.MainActivity} with shortcut extra. */
    public static Intent buildShortcutIntent(Context context, String target) {
        if (context == null) {
            return null;
        }
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
        if (intent == null) {
            intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_LAUNCHER);
            intent.setPackage(context.getPackageName());
        }
        intent.setAction(Intent.ACTION_VIEW);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        intent.putExtra(EXTRA_SHORTCUT_TARGET, target);
        return intent;
    }

    /** Routes any shortcut extra present on {@code MainActivity}'s launch intent. */
    public static void handleLaunchIntent(final Activity activity, Intent intent) {
        if (activity == null || intent == null) {
            return;
        }
        final String target = intent.getStringExtra(EXTRA_SHORTCUT_TARGET);
        if (target == null || target.isEmpty()) {
            return;
        }
        intent.removeExtra(EXTRA_SHORTCUT_TARGET);
        if (TARGET_SETTINGS.equals(target)) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        LocketPatchesEntry.show(activity);
                    }
                }
            }, 350L);
            return;
        }
        if (TARGET_CAMERA.equals(target) || TARGET_HISTORY.equals(target) || TARGET_CHAT.equals(target)) {
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    LocketJsChannel.emit("navigate", target, 1.0d);
                }
            }, 450L);
        }
    }

    private static ShortcutInfo buildInfo(
            Context context,
            String id,
            String shortLabel,
            String longLabel,
            String target,
            Icon icon,
            int rank
    ) {
        ShortcutInfo.Builder b = new ShortcutInfo.Builder(context, id)
                .setShortLabel(shortLabel)
                .setLongLabel(longLabel)
                .setIntent(buildShortcutIntent(context, target))
                .setRank(rank);
        if (icon != null) {
            b.setIcon(icon);
        }
        return b.build();
    }

    private static Icon resolveShortcutIcon(Context context) {
        int resId = context.getResources().getIdentifier("ic_locket_logomark", "drawable", context.getPackageName());
        if (resId != 0) {
            return Icon.createWithResource(context, resId);
        }
        int appIcon = context.getApplicationInfo().icon;
        return appIcon != 0 ? Icon.createWithResource(context, appIcon) : null;
    }
}
