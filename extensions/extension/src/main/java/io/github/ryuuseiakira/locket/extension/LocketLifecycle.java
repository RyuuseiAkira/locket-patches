// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketLifecycle.java
// Java / Android API 26+ / Shared Application.ActivityLifecycleCallbacks dispatcher for Stage 1+ subsystems

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Registers a single {@link Application.ActivityLifecycleCallbacks} observer on the host
 * {@link Application} so pause/resume/background transitions flow to {@link LocketAppLock} and
 * {@link LocketScreenFlash} without adding per-patch DEX hooks on {@code MainActivity}.
 */
public final class LocketLifecycle implements Application.ActivityLifecycleCallbacks {

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static volatile String hostMainActivityClassName = "com.locket.Locket.MainActivity";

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
        if (context == null || REGISTERED.get()) {
            return;
        }
        Context app = context.getApplicationContext();
        if (!(app instanceof Application)) {
            return;
        }
        if (REGISTERED.compareAndSet(false, true)) {
            ((Application) app).registerActivityLifecycleCallbacks(new LocketLifecycle());
            LocketPatchesLogger.debug("Lifecycle", "Registered Application.ActivityLifecycleCallbacks");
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
        if (activity == null) {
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
        LocketFriendMuteStore.init(activity);
        if (LocketPatchesSettings.isApplied(LocketPatchFeature.VIDEO_PLAYBACK_CONTROL)) {
            LocketNetworkMonitor.init(activity);
        }
        LocketAppLock.onActivityResumed(activity);
    }

    @Override
    public void onActivityPaused(Activity activity) {
        if (!isHostMainActivity(activity)) {
            return;
        }
        LocketScreenFlash.onActivityPaused(activity);
        LocketAppLock.onActivityPaused(activity);
    }

    @Override
    public void onActivityStopped(Activity activity) {
        if (activity == null) {
            return;
        }
        if (startedCount > 0) {
            startedCount--;
        }
        if (startedCount == 0 && !activity.isChangingConfigurations()
                && !LocketResultActivity.isInFlightOrRecentlyCompleted()) {
            LocketAppLock.onAppBackgrounded();
        }
    }

    @Override
    public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
        if (isHostMainActivity(activity)) {
            LocketScreenFlash.onActivityPaused(activity);
            LocketAppLock.onActivityDestroyed(activity);
        }
    }
}
