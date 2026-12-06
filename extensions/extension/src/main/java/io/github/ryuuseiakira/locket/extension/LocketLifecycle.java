// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketLifecycle.java
// Java / Android API 26+ / Shared Application.ActivityLifecycleCallbacks dispatcher for Stage 1+ subsystems

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Window;
import android.view.WindowManager;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Registers a single {@link Application.ActivityLifecycleCallbacks} observer on the host
 * {@link Application} so pause/resume/background transitions flow to {@link LocketAppLock},
 * {@link LocketScreenFlash}, {@link LocketMicrophone}, {@link LocketGridDrawable},
 * {@link LocketDisplayRefresh}, {@link LocketAppIconManager}, {@link LocketBulkSaveManager},
 * Recents Privacy Shield (API 33+), Keep Screen Awake, and Camera Brightness Boost without adding
 * per-patch DEX hooks on {@code MainActivity}.
 *
 * <p>Recents privacy, keep-screen-awake, and display refresh window hooks adapted from
 * {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
public final class LocketLifecycle implements Application.ActivityLifecycleCallbacks {

    private static final long VIP_AUTO_SYNC_DELAY_MS = 2_000L;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static volatile Context appContext;
    private static volatile Handler mainHandler;
    private static volatile String hostMainActivityClassName = "com.locket.Locket.MainActivity";
    private static volatile WeakReference<Activity> resumedActivityRef = new WeakReference<>(null);
    private static volatile WeakReference<Activity> keepScreenOnOwnerRef = new WeakReference<>(null);
    private static volatile WeakReference<Activity> brightnessBoostOwnerRef = new WeakReference<>(null);
    private static volatile boolean recentsMethodLookedUp;
    private static volatile Method setRecentsScreenshotEnabledMethod;

    private static final Runnable VIP_AUTO_SYNC_TASK = () -> {
        if (getResumedActivity() != null
                && LocketPatchesSettings.isApplied(LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS)) {
            LocketBulkSaveManager.maybeAutoSyncForVip();
        }
    };

    private int startedCount;

    private LocketLifecycle() {
    }

    /** Records the host MainActivity class name so SDK/library activities are ignored by lifecycle hooks. */
    static void registerHostMainActivity(Activity activity) {
        if (activity != null && !(activity instanceof LocketResultActivity)) {
            hostMainActivityClassName = activity.getClass().getName();
        }
    }

    /** Idempotently attaches {@link LocketLifecycle} to the host {@link Application}. */
    public static void ensureRegistered(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        Context effective = app != null ? app : context;
        if (appContext == null) {
            appContext = effective;
        }
        if (REGISTERED.get() || !(app instanceof Application)) {
            return;
        }
        if (REGISTERED.compareAndSet(false, true)) {
            ((Application) app).registerActivityLifecycleCallbacks(new LocketLifecycle());
            LocketPatchesLogger.debug("Lifecycle", "Registered Application.ActivityLifecycleCallbacks");
        }
    }

    /** Returns the cached host application {@link Context}, falling back to {@link LocketJsChannel}. */
    public static Context getAppContext() {
        Context ctx = appContext;
        if (ctx != null) {
            return ctx;
        }
        return LocketJsChannel.resolveAppContext();
    }

    /** Returns the currently resumed host {@link Activity}, or {@code null} if unavailable. */
    public static Activity getResumedActivity() {
        Activity activity = resumedActivityRef.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return null;
        }
        return activity;
    }

    /**
     * Applies Recents Privacy Shield ({@link LocketPatchFeature#RECENTS_PRIVACY_SHIELD}) using
     * Android 13+ (API 33+) {@code Activity.setRecentsScreenshotEnabled(!active)} so Recent Apps
     * thumbnails stay blank without touching {@code FLAG_SECURE} (preserving in-app screenshots and
     * avoiding conflicts on API 26–32).
     */
    public static void applyRecentsPrivacy(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.RECENTS_PRIVACY_SHIELD)) {
            return;
        }
        boolean active = LocketPatchesSettings.isActive(LocketPatchFeature.RECENTS_PRIVACY_SHIELD);
        if (Build.VERSION.SDK_INT >= 33) {
            invokeSetRecentsScreenshotEnabled(activity, !active);
        } else if (active) {
            LocketPatchesLogger.debug("RecentsPrivacy",
                    "API " + Build.VERSION.SDK_INT + " < 33: skipping FLAG_SECURE to avoid conflicts");
        }
    }

    /**
     * Applies or clears {@link WindowManager.LayoutParams#FLAG_KEEP_SCREEN_ON} for
     * {@link LocketPatchFeature#KEEP_SCREEN_AWAKE} without disturbing flags owned by other flows.
     */
    public static void applyKeepScreenAwake(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.KEEP_SCREEN_AWAKE)) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            boolean active = LocketPatchesSettings.isActive(LocketPatchFeature.KEEP_SCREEN_AWAKE);
            if (active) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                keepScreenOnOwnerRef = new WeakReference<>(activity);
                LocketPatchesLogger.debug("KeepScreenAwake", "Applied FLAG_KEEP_SCREEN_ON");
            } else if (keepScreenOnOwnerRef.get() == activity) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                keepScreenOnOwnerRef = new WeakReference<>(null);
                LocketPatchesLogger.debug("KeepScreenAwake", "Cleared FLAG_KEEP_SCREEN_ON");
            }
        } catch (Throwable ex) {
            LocketPatchesLogger.warn("KeepScreenAwake", "Failed updating window flag: " + ex.getMessage());
        }
    }

    /**
     * Applies or restores the window {@code screenBrightness = 1.0f} override for
     * {@link LocketPatchFeature#CAMERA_BRIGHTNESS_BOOST} without clobbering an active
     * {@link LocketScreenFlash} capture burst.
     */
    public static void applyBrightnessBoost(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.CAMERA_BRIGHTNESS_BOOST)) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            WindowManager.LayoutParams lp = window.getAttributes();
            if (lp == null) {
                return;
            }
            boolean active = LocketPatchesSettings.isActive(LocketPatchFeature.CAMERA_BRIGHTNESS_BOOST);
            if (active) {
                lp.screenBrightness = 1.0f;
                window.setAttributes(lp);
                brightnessBoostOwnerRef = new WeakReference<>(activity);
                LocketPatchesLogger.debug("BrightnessBoost", "Applied screenBrightness=1.0");
            } else if (brightnessBoostOwnerRef.get() == activity) {
                brightnessBoostOwnerRef = new WeakReference<>(null);
                if (!LocketScreenFlash.isBoosted()) {
                    lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                    window.setAttributes(lp);
                    LocketPatchesLogger.debug("BrightnessBoost", "Restored screenBrightness=system");
                }
            }
        } catch (Throwable ex) {
            LocketPatchesLogger.warn("BrightnessBoost", "Failed updating screenBrightness: " + ex.getMessage());
        }
    }

    private static void clearBrightnessBoostOnLeave(Activity activity) {
        if (brightnessBoostOwnerRef.get() != activity) {
            return;
        }
        brightnessBoostOwnerRef = new WeakReference<>(null);
        if (activity == null || activity.isDestroyed() || LocketScreenFlash.isBoosted()) {
            return;
        }
        try {
            Window window = activity.getWindow();
            if (window == null) {
                return;
            }
            WindowManager.LayoutParams lp = window.getAttributes();
            if (lp != null) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                window.setAttributes(lp);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * Re-applies Recents Privacy Shield, Keep Screen Awake, Camera Brightness Boost, and
     * High Refresh Rate live to the currently resumed host activity when settings change.
     */
    public static void refreshWindowFlags() {
        final Activity activity = getResumedActivity();
        if (activity == null) {
            return;
        }
        Runnable task = () -> {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            applyRecentsPrivacy(activity);
            applyKeepScreenAwake(activity);
            applyBrightnessBoost(activity);
            LocketDisplayRefresh.applyTo(activity);
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            activity.runOnUiThread(task);
        }
    }

    private static Handler resolveMainHandler() {
        Handler h = mainHandler;
        if (h == null) {
            Looper main = Looper.getMainLooper();
            if (main == null) {
                return null;
            }
            h = new Handler(main);
            mainHandler = h;
        }
        return h;
    }

    private static void invokeSetRecentsScreenshotEnabled(Activity activity, boolean enabled) {
        try {
            if (!recentsMethodLookedUp) {
                recentsMethodLookedUp = true;
                setRecentsScreenshotEnabledMethod = Activity.class.getMethod(
                        "setRecentsScreenshotEnabled", boolean.class);
            }
            Method m = setRecentsScreenshotEnabledMethod;
            if (m != null) {
                m.invoke(activity, Boolean.valueOf(enabled));
                LocketPatchesLogger.debug("RecentsPrivacy", "setRecentsScreenshotEnabled(" + enabled + ")");
            }
        } catch (Throwable ex) {
            LocketPatchesLogger.warn("RecentsPrivacy", "setRecentsScreenshotEnabled failed: " + ex.getMessage());
        }
    }

    private static boolean isHostMainActivity(Activity activity) {
        if (activity == null || activity instanceof LocketResultActivity) {
            return false;
        }
        String expected = hostMainActivityClassName;
        return expected == null || expected.equals(activity.getClass().getName());
    }

    @Override
    public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
    }

    @Override
    public void onActivityStarted(Activity activity) {
        if (activity == null || activity instanceof LocketResultActivity) {
            return;
        }
        boolean wasBackground = startedCount == 0;
        startedCount++;
        if (wasBackground && isHostMainActivity(activity)) {
            LocketAppLock.onAppForegrounded(activity);
        }
    }

    @Override
    public void onActivityResumed(Activity activity) {
        if (!isHostMainActivity(activity)) {
            return;
        }
        resumedActivityRef = new WeakReference<>(activity);
        LocketFriendMuteStore.init(activity);
        if (LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_PLAYBACK_CONTROL)) {
            LocketNetworkMonitor.init(activity);
        }
        if (LocketPatchesSettings.isApplied(LocketPatchFeature.NOTIFICATION_PRIVACY_SHIELD)) {
            LocketNotificationPrivacy.ensureScreenOffReceiverIfNeeded(activity);
        }
        LocketAppLock.onActivityResumed(activity);
        applyRecentsPrivacy(activity);
        applyKeepScreenAwake(activity);
        applyBrightnessBoost(activity);
        LocketDisplayRefresh.applyTo(activity);
        if (LocketPatchesSettings.isApplied(LocketPatchFeature.MICROPHONE_AUDIO)) {
            LocketGridDrawable.refreshAll();
        }
        if (LocketPatchesSettings.isApplied(LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS)) {
            Handler h = resolveMainHandler();
            if (h != null) {
                h.removeCallbacks(VIP_AUTO_SYNC_TASK);
                h.postDelayed(VIP_AUTO_SYNC_TASK, VIP_AUTO_SYNC_DELAY_MS);
            }
        }
    }

    @Override
    public void onActivityPaused(Activity activity) {
        if (!isHostMainActivity(activity)) {
            return;
        }
        if (resumedActivityRef.get() == activity) {
            resumedActivityRef = new WeakReference<>(null);
        }
        Handler h = mainHandler;
        if (h != null) {
            h.removeCallbacks(VIP_AUTO_SYNC_TASK);
        }
        clearBrightnessBoostOnLeave(activity);
        LocketScreenFlash.onActivityPaused(activity);
        LocketAppLock.onActivityPaused(activity);
        if (!LocketResultActivity.isInFlight()) {
            LocketAppIconManager.flushPendingIconChange(activity);
        }
    }

    @Override
    public void onActivityStopped(Activity activity) {
        if (activity == null || activity instanceof LocketResultActivity) {
            return;
        }
        if (startedCount > 0) {
            startedCount--;
        }
        if (startedCount == 0 && !activity.isChangingConfigurations()) {
            LocketAppIconManager.flushPendingIconChange(activity);
            if (!LocketResultActivity.isKeyguardAuthInFlightOrRecentlyCompleted()) {
                LocketAppLock.onAppBackgrounded();
            }
        }
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
        if (isHostMainActivity(activity)) {
            if (resumedActivityRef.get() == activity) {
                resumedActivityRef = new WeakReference<>(null);
            }
            if (keepScreenOnOwnerRef.get() == activity) {
                keepScreenOnOwnerRef = new WeakReference<>(null);
            }
            clearBrightnessBoostOnLeave(activity);
            LocketScreenFlash.onActivityPaused(activity);
            LocketAppLock.onActivityDestroyed(activity);
        }
    }
}
