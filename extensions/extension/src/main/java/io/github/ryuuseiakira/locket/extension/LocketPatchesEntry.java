// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesEntry.java
// Java / Android API 26+ / MainActivity deep-link interceptor opening LocketPatchesDialog

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.lang.ref.WeakReference;

/**
 * Intercepts {@code com.locket.locket://x/extras} from the inserted "Locket Patches" row in
 * Locket's Settings screen and opens {@link LocketPatchesDialog} over {@code MainActivity}.
 */
@SuppressWarnings("unused")
public final class LocketPatchesEntry {

    private static WeakReference<LocketPatchesDialog> dialogRef = new WeakReference<>(null);

    private LocketPatchesEntry() {
    }

    /** Called from {@code MainActivity.onResume} after {@code super.onResume()}. */
    public static void install(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        LocketPatchesSettings.init(activity);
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
        } catch (RuntimeException ignored) {
            dialogRef.clear();
        }
    }
}
