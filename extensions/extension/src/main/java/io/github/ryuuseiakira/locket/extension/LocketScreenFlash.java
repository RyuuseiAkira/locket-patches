// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketScreenFlash.java
// Java / Android API 26+ / Peak screen brightness boost & guaranteed restore for front-camera selfie flash

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

/**
 * Temporarily boosts {@link WindowManager.LayoutParams#screenBrightness} to {@code 1.0f} while
 * Locket's front-camera {@code HomeFauxFlash} overlay is active, with guaranteed idempotent restore
 * back to the prior window brightness (usually {@link WindowManager.LayoutParams#BRIGHTNESS_OVERRIDE_NONE})
 * on {@code locket:flash:0}, {@code onActivityPaused}, camera {@code detach}, and a 2.5 s watchdog.
 */
@SuppressWarnings("unused")
public final class LocketScreenFlash {

    public static final String TONE_WHITE = "white";
    public static final String TONE_WARM = "warm";
    public static final String TONE_ROSE = "rose";
    public static final String TONE_GOLD = "gold";

    public static final String HEX_WHITE = "#FFFFFF";
    public static final String HEX_WARM = "#FFF3DC";
    public static final String HEX_ROSE = "#FFE6EE";
    public static final String HEX_GOLD = "#FFE0B2";

    static final long WATCHDOG_TIMEOUT_MS = 2500L;
    static final long FADE_TAIL_RESTORE_DELAY_MS = 650L;

    private static final Object LOCK = new Object();
    private static volatile Handler mainHandler;
    private static boolean boosted;
    private static float savedBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
    private static WeakReference<Activity> boostedActivityRef = new WeakReference<>(null);
    private static Runnable watchdogTask;
    private static Runnable delayedRestoreTask;

    private LocketScreenFlash() {
    }

    /** Resolves a persisted tone preset ID to its RGB hex string for {@code HomeFauxFlash}. */
    public static String resolveToneHex(String toneId) {
        if (TONE_WARM.equals(toneId)) {
            return HEX_WARM;
        }
        if (TONE_ROSE.equals(toneId)) {
            return HEX_ROSE;
        }
        if (TONE_GOLD.equals(toneId)) {
            return HEX_GOLD;
        }
        return HEX_WHITE;
    }

    /**
     * Handles {@code locket:flash:1} (faux flash ON) and {@code locket:flash:0} (capture complete)
     * from Hermes {@code Home} capture handlers.
     */
    public static void onFlashSignal(final boolean active) {
        if (active) {
            if (!LocketPatchesSettings.isApplied(LocketPatchFeature.SELFIE_SCREEN_FLASH)
                    || !LocketPatchesSettings.isActive(LocketPatchFeature.SELFIE_SCREEN_FLASH)
                    || !LocketPatchesSettings.getOptionBoolean(LocketPatchOption.SELFIE_FLASH_PEAK_BRIGHTNESS)) {
                return;
            }
            postMain(LocketScreenFlash::applyPeakBrightnessOnUi);
        } else {
            if (!isBoosted()) {
                return;
            }
            postMain(LocketScreenFlash::scheduleFadeTailRestoreOnUi);
        }
    }

    /** Reverse hook called from {@link LocketLifecycle#onActivityPaused(Activity)}. */
    public static void onActivityPaused(Activity activity) {
        if (!isBoosted()) {
            return;
        }
        postMain(() -> restoreOnUi(activity, "onActivityPaused"));
    }

    /** Reverse hook called from {@link LocketGridDrawable#detach(android.view.View)} or live toggle OFF. */
    public static void restoreImmediate() {
        if (!isBoosted()) {
            return;
        }
        postMain(() -> restoreOnUi(null, "immediate"));
    }

    public static boolean isBoosted() {
        synchronized (LOCK) {
            return boosted;
        }
    }

    private static void applyPeakBrightnessOnUi() {
        Activity activity = LocketPatchesEntry.getCurrentActivity();
        if (activity == null) {
            return;
        }
        Window window = activity.getWindow();
        if (window == null) {
            return;
        }
        Handler h = resolveMainHandler();
        synchronized (LOCK) {
            cancelPendingTasksLocked(h);
            WindowManager.LayoutParams lp = window.getAttributes();
            if (!boosted) {
                savedBrightness = lp != null
                        ? lp.screenBrightness
                        : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            }
            if (lp != null) {
                lp.screenBrightness = 1.0f;
                window.setAttributes(lp);
            }
            boosted = true;
            boostedActivityRef = new WeakReference<>(activity);
            watchdogTask = () -> restoreOnUi(null, "watchdog");
            if (h != null) {
                h.postDelayed(watchdogTask, WATCHDOG_TIMEOUT_MS);
            }
        }
        LocketPatchesLogger.debug("ScreenFlash", "Boosted window screenBrightness to 1.0");
    }

    private static void scheduleFadeTailRestoreOnUi() {
        Handler h = resolveMainHandler();
        synchronized (LOCK) {
            if (!boosted) {
                return;
            }
            if (delayedRestoreTask != null && h != null) {
                h.removeCallbacks(delayedRestoreTask);
            }
            delayedRestoreTask = () -> restoreOnUi(null, "flash_end");
            if (h != null) {
                h.postDelayed(delayedRestoreTask, FADE_TAIL_RESTORE_DELAY_MS);
            } else {
                restoreOnUi(null, "flash_end");
            }
        }
    }

    private static void restoreOnUi(Activity preferredActivity, String reason) {
        Activity target;
        float restoreValue;
        Handler h = resolveMainHandler();
        synchronized (LOCK) {
            cancelPendingTasksLocked(h);
            if (!boosted) {
                return;
            }
            boosted = false;
            restoreValue = savedBrightness;
            savedBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            target = preferredActivity != null ? preferredActivity : boostedActivityRef.get();
            boostedActivityRef = new WeakReference<>(null);
        }
        if (target == null) {
            target = LocketPatchesEntry.getCurrentActivity();
        }
        if (target == null || target.isDestroyed()) {
            return;
        }
        try {
            Window window = target.getWindow();
            if (window != null) {
                WindowManager.LayoutParams lp = window.getAttributes();
                if (lp != null) {
                    lp.screenBrightness = restoreValue;
                    window.setAttributes(lp);
                }
            }
            LocketPatchesLogger.debug("ScreenFlash", "Restored screenBrightness=" + restoreValue + " (" + reason + ")");
        } catch (RuntimeException ex) {
            LocketPatchesLogger.warn("ScreenFlash", "Failed restoring screenBrightness: " + ex.getMessage());
        }
    }

    private static void cancelPendingTasksLocked(Handler h) {
        if (watchdogTask != null) {
            if (h != null) {
                h.removeCallbacks(watchdogTask);
            }
            watchdogTask = null;
        }
        if (delayedRestoreTask != null) {
            if (h != null) {
                h.removeCallbacks(delayedRestoreTask);
            }
            delayedRestoreTask = null;
        }
    }

    private static Handler resolveMainHandler() {
        Handler h = mainHandler;
        if (h == null) {
            Looper looper = Looper.getMainLooper();
            if (looper == null) {
                return null;
            }
            h = new Handler(looper);
            mainHandler = h;
        }
        return h;
    }

    private static void postMain(Runnable r) {
        Handler h = resolveMainHandler();
        if (h == null) {
            return;
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            h.post(r);
        }
    }
}
