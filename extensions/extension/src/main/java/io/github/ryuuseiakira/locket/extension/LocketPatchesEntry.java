// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesEntry.java
// Java / Android API 26+ / MainActivity deep-link interceptor & launcher shortcut opening LocketPatchesDialog

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.drawable.Icon;
import android.net.Uri;

import java.lang.ref.WeakReference;
import java.util.Collections;

/**
 * Intercepts {@code com.locket.locket://x/extras} from the inserted "Locket Patches" row in
 * Locket's Settings screen (or the dynamic launcher shortcut) and opens {@link LocketPatchesDialog}
 * over {@code MainActivity}.
 */
@SuppressWarnings("unused")
public final class LocketPatchesEntry {

    private static final String SHORTCUT_ID = "locket_patches_settings";
    private static final String EXTRAS_URI = "com.locket.locket://x/extras";

    private static WeakReference<LocketPatchesDialog> dialogRef = new WeakReference<>(null);
    private static volatile boolean shortcutRegistered;

    private LocketPatchesEntry() {
    }

    /** Called from {@code MainActivity.onResume} after {@code super.onResume()}. */
    public static void install(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        LocketPatchesSettings.init(activity);
        registerLauncherShortcut(activity);
        handleIntent(activity, activity.getIntent());
    }

    /** Called from {@code MainActivity.onNewIntent} before {@code super.onNewIntent(Intent)}. */
    public static void handleIntent(Activity activity, Intent intent) {
        if (activity == null || intent == null) {
            return;
        }

        Uri data = intent.getData();
        boolean requested = data != null
                && "com.locket.locket".equals(data.getScheme())
                && "x".equals(data.getHost())
                && "/extras".equals(data.getPath());
        if (!requested) {
            return;
        }

        // Clear synthetic URI before super.onNewIntent so React Native Linking ignores it.
        intent.setData(null);
        intent.setAction(null);
        LocketPatchesLogger.info("Entry", "Intercepted " + EXTRAS_URI);
        show(activity);
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        LocketPatchesSettings.init(activity);

        LocketPatchesDialog current = dialogRef.get();
        if (current != null && current.isShowing()) {
            return;
        }

        LocketPatchesDialog dialog = new LocketPatchesDialog(activity);
        dialog.setOnDismissListener(ignored -> {
            if (dialogRef.get() == dialog) {
                dialogRef.clear();
            }
        });
        dialogRef = new WeakReference<>(dialog);
        try {
            dialog.show();
            LocketPatchesLogger.info("Entry", "Opened LocketPatchesDialog ("
                    + LocketPatchesSettings.getAppliedPatchCount() + " patches)");
        } catch (RuntimeException ex) {
            LocketPatchesLogger.error("Entry", "Failed to show LocketPatchesDialog", ex);
            dialogRef.clear();
        }
    }

    /**
     * Publishes a dynamic launcher shortcut (long-press Locket icon -> "Locket Patches") as a
     * resilient backup entry point if a future Locket update refactors Support settings.
     */
    private static void registerLauncherShortcut(Activity activity) {
        if (shortcutRegistered) {
            return;
        }
        shortcutRegistered = true;
        try {
            ShortcutManager manager = activity.getSystemService(ShortcutManager.class);
            if (manager == null) {
                return;
            }
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(EXTRAS_URI));
            intent.setPackage(activity.getPackageName());

            int iconResId = activity.getResources().getIdentifier(
                    "ic_locket_logomark", "drawable", activity.getPackageName());
            if (iconResId == 0) {
                iconResId = activity.getApplicationInfo().icon;
            }

            ShortcutInfo.Builder builder = new ShortcutInfo.Builder(activity, SHORTCUT_ID)
                    .setShortLabel("Locket Patches")
                    .setLongLabel("Locket Patches settings")
                    .setIntent(intent);
            if (iconResId != 0) {
                builder.setIcon(Icon.createWithResource(activity, iconResId));
            }
            manager.addDynamicShortcuts(Collections.singletonList(builder.build()));
        } catch (RuntimeException ignored) {
            // Ignore launchers or restricted profiles that disallow dynamic shortcuts.
        }
    }
}
