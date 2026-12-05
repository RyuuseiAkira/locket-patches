// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketGridDrawable.java
// Java / Android API 26+ / ViewOverlay composition grid + bottom-right viewfinder quick-toggle button

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.SurfaceView;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Draws a live-configurable composition grid ({@code thirds}, {@code grid4}, {@code golden},
 * {@code crosshair}) and an optional bottom-right quick-toggle button inside {@code PreviewView}'s
 * {@link android.view.ViewOverlay}.
 *
 * <p>Attaching to {@code ViewOverlay} keeps both grid lines and button intact across CameraX
 * surface re-inits ({@code removeAllViews()}), hides them naturally behind post-capture previews
 * and sheets, and guarantees neither ever appears in captured photos or {@code PixelCopy} /
 * {@code getBitmap()} snapshots.
 *
 * <p>Touches on the quick button are intercepted from {@code MainActivity.dispatchTouchEvent}
 * (before {@code RNGestureHandlerRootView}) with visibility and sibling-occlusion guards so taps
 * toggle the grid immediately without triggering tap-to-focus or double-tap camera flip, and
 * holding cycles the grid style live.
 */
@SuppressWarnings("unused")
public final class LocketGridDrawable extends Drawable {

    public static final String STYLE_THIRDS = "thirds";
    public static final String STYLE_GRID4 = "grid4";
    public static final String STYLE_GOLDEN = "golden";
    public static final String STYLE_CROSSHAIR = "crosshair";

    private static final String[] STYLE_ORDER = {
            STYLE_THIRDS, STYLE_GRID4, STYLE_GOLDEN, STYLE_CROSSHAIR
    };
    private static final String[] TIMER_ORDER = {"0", "3", "5", "10"};

    private static final int BTN_NONE = 0;
    private static final int BTN_GRID = 1;
    private static final int BTN_TIMER = 2;

    /** Golden ratio conjugate: 1 / (1 + phi) = (3 - sqrt(5)) / 2 ~= 0.38196601. */
    static final float GOLDEN_LOWER = 0.38196601f;
    static final float GOLDEN_UPPER = 1.0f - GOLDEN_LOWER;

    /** Matches Locket's CameraOverlayButton (`34dp`, `left/right: 24dp`, aligned with bottom Photo/Video pill). */
    static final float BTN_SIZE_DP = 34f;
    static final float BTN_LEFT_DP = 24f;
    static final float BTN_RIGHT_DP = 24f;
    static final float BTN_BOTTOM_DP = 17f;
    static final float BTN_HIT_HALF_DP = 24f; // 48dp x 48dp touch target
    private static final long LONG_PRESS_MS = 450L;

    private static final int COLOR_BTN_BG_OFF = 0x80000000;
    private static final int COLOR_BTN_STROKE_OFF = 0x38FFFFFF;
    private static final int COLOR_BTN_ICON_OFF = 0xD9FFFFFF;
    private static final int COLOR_BTN_BG_ON = 0x991A1200;
    private static final int COLOR_BTN_STROKE_ON = 0xFFFFB800;
    private static final int COLOR_BTN_ICON_ON = 0xFFFFB800;

    private static final Object LOCK = new Object();
    private static final WeakHashMap<View, Attachment> ATTACHED = new WeakHashMap<>();

    // UI-thread touch tracking for viewfinder quick-toggle buttons (Grid / Timer).
    private static View trackingView;
    private static LocketGridDrawable trackingDrawable;
    private static int trackingButton = BTN_NONE;
    private static float downRawX;
    private static float downRawY;
    private static boolean longPressTriggered;
    private static Runnable pendingLongPress;

    // Self-timer countdown HUD state (monotonic uptimeMillis; 0 = inactive).
    private static volatile long timerStartMs;
    private static volatile long timerDurationMs;

    private final Paint linePaint;
    private final Paint shadowPaint;
    private final Paint btnFillPaint;
    private final Paint btnStrokePaint;
    private final Paint btnIconPaint;
    private final Paint btnTextPaint;
    private final Paint timerBgPaint;
    private final Paint timerTrackPaint;
    private final Paint timerRingPaint;
    private final Paint timerTextPaint;
    private final Paint timerTextShadowPaint;
    private final float density;
    private volatile int pressedButton = BTN_NONE;

    private static final class Attachment {
        final LocketGridDrawable drawable;
        final View.OnLayoutChangeListener layoutListener;

        Attachment(LocketGridDrawable drawable, View.OnLayoutChangeListener layoutListener) {
            this.drawable = drawable;
            this.layoutListener = layoutListener;
        }
    }

    LocketGridDrawable(float density) {
        this.density = density > 0f ? density : 1f;
        this.linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.linePaint.setStyle(Paint.Style.STROKE);
        this.linePaint.setStrokeCap(Paint.Cap.SQUARE);

        this.shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.shadowPaint.setStyle(Paint.Style.STROKE);
        this.shadowPaint.setStrokeCap(Paint.Cap.SQUARE);

        this.btnFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.btnFillPaint.setStyle(Paint.Style.FILL);

        this.btnStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.btnStrokePaint.setStyle(Paint.Style.STROKE);

        this.btnIconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.btnIconPaint.setStyle(Paint.Style.STROKE);
        this.btnIconPaint.setStrokeCap(Paint.Cap.ROUND);

        this.btnTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.btnTextPaint.setTextAlign(Paint.Align.CENTER);
        this.btnTextPaint.setTypeface(Typeface.DEFAULT_BOLD);

        this.timerBgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.timerBgPaint.setStyle(Paint.Style.FILL);
        this.timerBgPaint.setColor(0x99000000);

        this.timerTrackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.timerTrackPaint.setStyle(Paint.Style.STROKE);
        this.timerTrackPaint.setColor(0x38FFFFFF);

        this.timerRingPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.timerRingPaint.setStyle(Paint.Style.STROKE);
        this.timerRingPaint.setStrokeCap(Paint.Cap.ROUND);
        this.timerRingPaint.setColor(0xFFFFB800);

        this.timerTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.timerTextPaint.setColor(0xFFFFFFFF);
        this.timerTextPaint.setTextAlign(Paint.Align.CENTER);
        this.timerTextPaint.setTypeface(Typeface.DEFAULT_BOLD);

        this.timerTextShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        this.timerTextShadowPaint.setColor(0x88000000);
        this.timerTextShadowPaint.setTextAlign(Paint.Align.CENTER);
        this.timerTextShadowPaint.setTypeface(Typeface.DEFAULT_BOLD);
    }

    /**
     * Attaches a {@link LocketGridDrawable} to [previewView]'s {@code ViewOverlay} (idempotent).
     * Called from the epilogue of {@code HybridPreviewViewManager.createViewInstance}.
     */
    public static void attach(View previewView) {
        if (previewView == null) {
            return;
        }
        synchronized (LOCK) {
            if (ATTACHED.containsKey(previewView)) {
                return;
            }
            float density = previewView.getResources() != null
                    ? previewView.getResources().getDisplayMetrics().density
                    : 1f;
            final LocketGridDrawable drawable = new LocketGridDrawable(density);
            drawable.setBounds(0, 0, previewView.getWidth(), previewView.getHeight());
            View.OnLayoutChangeListener listener = (v, l, t, r, b, ol, ot, or_, ob) -> {
                drawable.setBounds(0, 0, Math.max(0, r - l), Math.max(0, b - t));
                drawable.invalidateSelf();
            };
            previewView.addOnLayoutChangeListener(listener);
            previewView.getOverlay().add(drawable);
            ATTACHED.put(previewView, new Attachment(drawable, listener));
            LocketPatchesLogger.debug("Grid", "Attached LocketGridDrawable to PreviewView");
        }
    }

    /**
     * Reverse path: removes the grid overlay and layout listener when React Native drops the view.
     * Called from {@code HybridPreviewViewManager.onDropViewInstance}.
     */
    public static void detach(View previewView) {
        if (previewView == null) {
            return;
        }
        if (trackingView == previewView) {
            cancelTracking();
        }
        Attachment removed;
        synchronized (LOCK) {
            removed = ATTACHED.remove(previewView);
        }
        if (removed != null) {
            previewView.removeOnLayoutChangeListener(removed.layoutListener);
            previewView.getOverlay().remove(removed.drawable);
            LocketPatchesLogger.debug("Grid", "Detached LocketGridDrawable from PreviewView");
        }
    }

    /** Invalidates every attached preview overlay so live toggle/style/opacity edits apply at once. */
    public static void refreshAll() {
        List<View> views;
        List<LocketGridDrawable> drawables;
        synchronized (LOCK) {
            if (ATTACHED.isEmpty()) {
                return;
            }
            views = new ArrayList<>(ATTACHED.size());
            drawables = new ArrayList<>(ATTACHED.size());
            for (WeakHashMap.Entry<View, Attachment> entry : ATTACHED.entrySet()) {
                View v = entry.getKey();
                Attachment att = entry.getValue();
                if (v != null && att != null) {
                    views.add(v);
                    drawables.add(att.drawable);
                }
            }
        }
        for (int i = 0; i < views.size(); i++) {
            final View v = views.get(i);
            final LocketGridDrawable d = drawables.get(i);
            v.post(() -> {
                d.setBounds(0, 0, v.getWidth(), v.getHeight());
                d.invalidateSelf();
                v.invalidate();
            });
        }
    }

    /**
     * Starts a live self-timer countdown HUD over every attached viewfinder ({@code seconds <= 0}
     * cancels any active countdown). Works even when the composition grid itself is OFF.
     */
    public static void startTimerCountdown(int seconds) {
        if (seconds <= 0) {
            cancelTimerCountdown();
            return;
        }
        int clamped = Math.min(seconds, 60);
        timerDurationMs = clamped * 1000L;
        timerStartMs = SystemClock.uptimeMillis();
        scheduleTimerTickAll();
    }

    /** Immediately clears any active self-timer countdown overlay. */
    public static void cancelTimerCountdown() {
        timerStartMs = 0L;
        timerDurationMs = 0L;
        refreshAll();
    }

    /**
     * Computes countdown display state {@code [remainingSecondsInt, progressFraction0to1]} for
     * {@code nowMs}, or empty array when inactive/expired. Pure helper for deterministic unit tests.
     */
    public static float[] computeCountdownState(long startMs, long durationMs, long nowMs) {
        if (startMs <= 0L || durationMs <= 0L) {
            return new float[0];
        }
        long elapsed = nowMs - startMs;
        if (elapsed < 0L) {
            elapsed = 0L;
        }
        long remaining = durationMs - elapsed;
        if (remaining <= 0L) {
            return new float[0];
        }
        int secCeil = (int) ((remaining + 999L) / 1000L);
        float fraction = (float) remaining / (float) durationMs;
        return new float[]{(float) secCeil, Math.max(0f, Math.min(1f, fraction))};
    }

    private static boolean isTimerActiveNow() {
        long start = timerStartMs;
        long dur = timerDurationMs;
        if (start <= 0L || dur <= 0L) {
            return false;
        }
        long elapsed = SystemClock.uptimeMillis() - start;
        if (elapsed >= dur) {
            timerStartMs = 0L;
            timerDurationMs = 0L;
            return false;
        }
        return true;
    }

    private static void scheduleTimerTickAll() {
        List<View> views;
        List<LocketGridDrawable> drawables;
        synchronized (LOCK) {
            if (ATTACHED.isEmpty()) {
                return;
            }
            views = new ArrayList<>(ATTACHED.size());
            drawables = new ArrayList<>(ATTACHED.size());
            for (WeakHashMap.Entry<View, Attachment> entry : ATTACHED.entrySet()) {
                View v = entry.getKey();
                Attachment att = entry.getValue();
                if (v != null && att != null) {
                    views.add(v);
                    drawables.add(att.drawable);
                }
            }
        }
        for (int i = 0; i < views.size(); i++) {
            final View v = views.get(i);
            final LocketGridDrawable d = drawables.get(i);
            v.postOnAnimation(new Runnable() {
                @Override
                public void run() {
                    d.setBounds(0, 0, v.getWidth(), v.getHeight());
                    d.invalidateSelf();
                    v.invalidate();
                    if (isTimerActiveNow() && v.isAttachedToWindow()) {
                        v.postOnAnimation(this);
                    }
                }
            });
        }
    }

    /**
     * Intercepts taps/holds on viewfinder quick-toggle buttons (Grid bottom-right, Timer bottom-left)
     * from {@code MainActivity.dispatchTouchEvent} before {@code RNGestureHandlerRootView} sees them.
     */
    public static boolean dispatchActivityTouch(Activity activity, MotionEvent event) {
        if (event == null) {
            return false;
        }
        int action = event.getActionMasked();
        boolean gridVisible = isGridButtonVisible();
        boolean timerVisible = isTimerButtonVisible();
        if (!gridVisible && !timerVisible) {
            if (trackingView != null) {
                cancelTracking();
            }
            return false;
        }

        float rawX = event.getRawX();
        float rawY = event.getRawY();

        if (action == MotionEvent.ACTION_DOWN) {
            cancelTracking();
            View hitView = null;
            LocketGridDrawable hitDrawable = null;
            int hitButton = BTN_NONE;
            synchronized (LOCK) {
                for (WeakHashMap.Entry<View, Attachment> entry : ATTACHED.entrySet()) {
                    View v = entry.getKey();
                    Attachment att = entry.getValue();
                    if (v == null || att == null) {
                        continue;
                    }
                    if (gridVisible && isPointOnUnobstructedButton(v, att.drawable, BTN_GRID, rawX, rawY)) {
                        hitView = v;
                        hitDrawable = att.drawable;
                        hitButton = BTN_GRID;
                        break;
                    }
                    if (timerVisible && isPointOnUnobstructedButton(v, att.drawable, BTN_TIMER, rawX, rawY)) {
                        hitView = v;
                        hitDrawable = att.drawable;
                        hitButton = BTN_TIMER;
                        break;
                    }
                }
            }
            if (hitView == null || hitButton == BTN_NONE) {
                return false;
            }

            final View targetView = hitView;
            final LocketGridDrawable targetDrawable = hitDrawable;
            final int targetButton = hitButton;
            trackingView = targetView;
            trackingDrawable = targetDrawable;
            trackingButton = targetButton;
            downRawX = rawX;
            downRawY = rawY;
            longPressTriggered = false;
            targetDrawable.pressedButton = targetButton;
            targetDrawable.invalidateSelf();
            targetView.invalidate();

            Runnable lp = () -> {
                if (trackingView != targetView || targetDrawable.pressedButton != targetButton) {
                    return;
                }
                longPressTriggered = true;
                if (targetButton == BTN_GRID) {
                    String current = LocketPatchesSettings.getOptionString(LocketPatchOption.GRID_STYLE);
                    String next = cycleNextStyle(current);
                    LocketPatchesSettings.setOptionString(targetView.getContext(), LocketPatchOption.GRID_STYLE, next);
                    if (!LocketPatchesSettings.isEnabled(LocketPatchFeature.CAMERA_GRID_OVERLAY)) {
                        LocketPatchesSettings.setEnabled(targetView.getContext(), LocketPatchFeature.CAMERA_GRID_OVERLAY, true);
                    }
                    LocketPatchesLogger.debug("Grid", "Viewfinder hold cycled grid style -> " + next);
                } else if (targetButton == BTN_TIMER) {
                    cancelTimerCountdown();
                    String current = normalizeTimerSec(
                            LocketPatchesSettings.getOptionString(LocketPatchOption.CAMERA_SELF_TIMER_SEC));
                    String next = "0".equals(current) ? "3" : "0";
                    LocketPatchesSettings.setOptionString(
                            targetView.getContext(), LocketPatchOption.CAMERA_SELF_TIMER_SEC, next);
                    LocketPatchesLogger.debug("Timer", "Viewfinder hold set self-timer -> " + next + "s");
                }
                performSafeHaptic(targetView, HapticFeedbackConstants.LONG_PRESS);
                targetDrawable.pressedButton = BTN_NONE;
                targetDrawable.invalidateSelf();
                targetView.invalidate();
            };
            pendingLongPress = lp;
            targetView.postDelayed(lp, LONG_PRESS_MS);
            return true;
        }

        if (trackingView == null || trackingDrawable == null || trackingButton == BTN_NONE) {
            return false;
        }

        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            cancelTracking();
            return false;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float slop = 12f * trackingDrawable.density;
            float dx = rawX - downRawX;
            float dy = rawY - downRawY;
            if ((dx * dx + dy * dy) > (slop * slop)
                    || !isPointInsideButtonHitZone(trackingView, trackingDrawable, trackingButton, rawX, rawY)) {
                if (pendingLongPress != null) {
                    trackingView.removeCallbacks(pendingLongPress);
                    pendingLongPress = null;
                }
                if (trackingDrawable.pressedButton != BTN_NONE) {
                    trackingDrawable.pressedButton = BTN_NONE;
                    trackingDrawable.invalidateSelf();
                    trackingView.invalidate();
                }
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP) {
            View v = trackingView;
            LocketGridDrawable d = trackingDrawable;
            int btn = trackingButton;
            boolean shouldTap = !longPressTriggered && d.pressedButton == btn
                    && isPointInsideButtonHitZone(v, d, btn, rawX, rawY);
            cancelTracking();
            if (shouldTap) {
                if (btn == BTN_GRID) {
                    boolean nextEnabled = !LocketPatchesSettings.isEnabled(LocketPatchFeature.CAMERA_GRID_OVERLAY);
                    LocketPatchesSettings.setEnabled(v.getContext(), LocketPatchFeature.CAMERA_GRID_OVERLAY, nextEnabled);
                    performSafeHaptic(v, HapticFeedbackConstants.KEYBOARD_TAP);
                    LocketPatchesLogger.debug("Grid", "Viewfinder tap toggled grid -> " + nextEnabled);
                } else if (btn == BTN_TIMER) {
                    if (isTimerActiveNow()) {
                        cancelTimerCountdown();
                    }
                    String current = LocketPatchesSettings.getOptionString(LocketPatchOption.CAMERA_SELF_TIMER_SEC);
                    String next = cycleNextTimerSec(current);
                    LocketPatchesSettings.setOptionString(v.getContext(), LocketPatchOption.CAMERA_SELF_TIMER_SEC, next);
                    performSafeHaptic(v, HapticFeedbackConstants.KEYBOARD_TAP);
                    LocketPatchesLogger.debug("Timer", "Viewfinder tap cycled self-timer -> " + next + "s");
                }
            }
            return true;
        }

        if (action == MotionEvent.ACTION_CANCEL) {
            cancelTracking();
            return true;
        }

        return true;
    }

    private static void cancelTracking() {
        if (trackingView != null && pendingLongPress != null) {
            trackingView.removeCallbacks(pendingLongPress);
        }
        pendingLongPress = null;
        if (trackingDrawable != null && trackingDrawable.pressedButton != BTN_NONE) {
            trackingDrawable.pressedButton = BTN_NONE;
            trackingDrawable.invalidateSelf();
            if (trackingView != null) {
                trackingView.invalidate();
            }
        }
        trackingView = null;
        trackingDrawable = null;
        trackingButton = BTN_NONE;
        longPressTriggered = false;
    }

    private static boolean isGridButtonVisible() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.CAMERA_GRID_OVERLAY)
                && !LocketPatchesSettings.isPaused()
                && LocketPatchesSettings.isViewfinderIconsVisible()
                && LocketPatchesSettings.getOptionBoolean(LocketPatchOption.GRID_QUICK_TOGGLE);
    }

    private static boolean isTimerButtonVisible() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.VOLUME_ZOOM_AND_TIMER)
                && LocketPatchesSettings.isActive(LocketPatchFeature.VOLUME_ZOOM_AND_TIMER)
                && LocketPatchesSettings.isViewfinderIconsVisible()
                && LocketPatchesSettings.getOptionBoolean(LocketPatchOption.TIMER_QUICK_TOGGLE);
    }

    private static float[] computeButtonRect(int button, float width, float height, float density) {
        if (button == BTN_TIMER) {
            return computeTimerButtonRect(width, height, density);
        }
        if (button == BTN_GRID) {
            return computeQuickButtonRect(width, height, density);
        }
        return new float[0];
    }

    private static void performSafeHaptic(View view, int feedbackConstant) {
        if (LocketPatchesSettings.isApplied(LocketPatchFeature.DISABLE_HAPTICS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.DISABLE_HAPTICS)) {
            return;
        }
        try {
            view.performHapticFeedback(feedbackConstant);
        } catch (RuntimeException ignored) {
            // Haptics unavailable.
        }
    }

    private static boolean isPointOnUnobstructedButton(
            View previewView,
            LocketGridDrawable drawable,
            int button,
            float rawX,
            float rawY
    ) {
        if (!previewView.isAttachedToWindow()
                || !previewView.isShown()
                || previewView.getWidth() <= 0
                || previewView.getHeight() <= 0) {
            return false;
        }
        if (!isPointInsideButtonHitZone(previewView, drawable, button, rawX, rawY)) {
            return false;
        }
        int[] loc = new int[2];
        previewView.getLocationOnScreen(loc);
        float[] btn = computeButtonRect(button, previewView.getWidth(), previewView.getHeight(), drawable.density);
        if (btn.length < 4) {
            return false;
        }
        float cxScreen = loc[0] + (btn[0] + btn[2]) * 0.5f;
        float cyScreen = loc[1] + (btn[1] + btn[3]) * 0.5f;

        Rect vis = new Rect();
        if (!previewView.getGlobalVisibleRect(vis) || !vis.contains(Math.round(cxScreen), Math.round(cyScreen))) {
            return false;
        }
        return !isCoveredByHigherSibling(previewView, cxScreen, cyScreen);
    }

    private static boolean isPointInsideButtonHitZone(
            View previewView,
            LocketGridDrawable drawable,
            int button,
            float rawX,
            float rawY
    ) {
        int w = previewView.getWidth();
        int h = previewView.getHeight();
        if (w <= 0 || h <= 0) {
            return false;
        }
        float[] btn = computeButtonRect(button, w, h, drawable.density);
        if (btn.length < 4) {
            return false;
        }
        int[] loc = new int[2];
        previewView.getLocationOnScreen(loc);
        float cx = loc[0] + (btn[0] + btn[2]) * 0.5f;
        float cy = loc[1] + (btn[1] + btn[3]) * 0.5f;
        float half = BTN_HIT_HALF_DP * drawable.density;
        return Math.abs(rawX - cx) <= half && Math.abs(rawY - cy) <= half;
    }

    /**
     * Checks whether any visible sibling view painted *above* [previewView] in z-order renders an
     * opaque surface or media view (e.g. {@code PostcaptureMediaPreview} or an in-window sheet)
     * over {@code (screenX, screenY)}. Transparent overlay containers are ignored.
     */
    private static boolean isCoveredByHigherSibling(View previewView, float screenX, float screenY) {
        int[] loc = new int[2];
        View curr = previewView;
        ViewParent parent = curr.getParent();
        while (parent instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) parent;
            int idx = vg.indexOfChild(curr);
            int count = vg.getChildCount();
            for (int i = idx + 1; i < count; i++) {
                View sib = vg.getChildAt(i);
                if (sib != null && hasOpaqueCoverAt(sib, screenX, screenY, loc)) {
                    return true;
                }
            }
            curr = vg;
            parent = vg.getParent();
        }
        return false;
    }

    private static boolean hasOpaqueCoverAt(View view, float screenX, float screenY, int[] loc) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() <= 0.05f
                || view.getWidth() <= 0 || view.getHeight() <= 0) {
            return false;
        }
        view.getLocationOnScreen(loc);
        if (screenX < loc[0] || screenX > loc[0] + view.getWidth()
                || screenY < loc[1] || screenY > loc[1] + view.getHeight()) {
            return false;
        }
        if (view instanceof ImageView || view instanceof TextureView || view instanceof SurfaceView) {
            return true;
        }
        Drawable bg = view.getBackground();
        if (bg != null) {
            if (bg instanceof ColorDrawable) {
                int alpha = (((ColorDrawable) bg).getColor() >>> 24) & 0xff;
                if (alpha >= 40) {
                    return true;
                }
            } else if (bg.getAlpha() >= 40) {
                return true;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                View child = vg.getChildAt(i);
                if (child != null && hasOpaqueCoverAt(child, screenX, screenY, loc)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Computes the bottom-right grid quick-toggle button bounds {@code [left, top, right, bottom]}
     * in viewfinder-local pixels. Pure helper for deterministic unit testing.
     */
    public static float[] computeQuickButtonRect(float width, float height, float density) {
        float d = density > 0f ? density : 1f;
        float size = BTN_SIZE_DP * d;
        if (width < size * 2f || height < size * 2f) {
            return new float[0];
        }
        float right = width - BTN_RIGHT_DP * d;
        float bottom = height - BTN_BOTTOM_DP * d;
        return new float[]{right - size, bottom - size, right, bottom};
    }

    /**
     * Computes the bottom-left self-timer quick-toggle button bounds {@code [left, top, right, bottom]}
     * in viewfinder-local pixels, mirroring {@link #computeQuickButtonRect}. Pure helper for unit tests.
     */
    public static float[] computeTimerButtonRect(float width, float height, float density) {
        float d = density > 0f ? density : 1f;
        float size = BTN_SIZE_DP * d;
        if (width < size * 4f || height < size * 2f) {
            return new float[0];
        }
        float left = BTN_LEFT_DP * d;
        float bottom = height - BTN_BOTTOM_DP * d;
        return new float[]{left, bottom - size, left + size, bottom};
    }

    /** Cycles self-timer presets in order: {@code 0 -> 3 -> 5 -> 10 -> 0}. */
    public static String cycleNextTimerSec(String current) {
        String normalized = normalizeTimerSec(current);
        for (int i = 0; i < TIMER_ORDER.length; i++) {
            if (TIMER_ORDER[i].equals(normalized)) {
                return TIMER_ORDER[(i + 1) % TIMER_ORDER.length];
            }
        }
        return "0";
    }

    public static String normalizeTimerSec(String raw) {
        if ("3".equals(raw) || "5".equals(raw) || "10".equals(raw)) {
            return raw;
        }
        return "0";
    }

    /** Cycles composition grid styles in order: {@code thirds -> grid4 -> golden -> crosshair -> thirds}. */
    public static String cycleNextStyle(String current) {
        String normalized = normalizeStyle(current);
        for (int i = 0; i < STYLE_ORDER.length; i++) {
            if (STYLE_ORDER[i].equals(normalized)) {
                return STYLE_ORDER[(i + 1) % STYLE_ORDER.length];
            }
        }
        return STYLE_THIRDS;
    }

    /**
     * Computes line segment endpoints {@code [x0, y0, x1, y1, ...]} for [style] inside a
     * {@code width x height} viewport. Pure math helper for deterministic unit testing.
     */
    public static float[] computeGuideSegments(String style, float width, float height) {
        if (width <= 0f || height <= 0f) {
            return new float[0];
        }
        String resolved = normalizeStyle(style);
        if (STYLE_GRID4.equals(resolved)) {
            return new float[]{
                    width * 0.25f, 0f, width * 0.25f, height,
                    width * 0.50f, 0f, width * 0.50f, height,
                    width * 0.75f, 0f, width * 0.75f, height,
                    0f, height * 0.25f, width, height * 0.25f,
                    0f, height * 0.50f, width, height * 0.50f,
                    0f, height * 0.75f, width, height * 0.75f,
            };
        }
        if (STYLE_GOLDEN.equals(resolved)) {
            float x1 = width * GOLDEN_LOWER;
            float x2 = width * GOLDEN_UPPER;
            float y1 = height * GOLDEN_LOWER;
            float y2 = height * GOLDEN_UPPER;
            return new float[]{
                    x1, 0f, x1, height,
                    x2, 0f, x2, height,
                    0f, y1, width, y1,
                    0f, y2, width, y2,
            };
        }
        if (STYLE_CROSSHAIR.equals(resolved)) {
            float cx = width * 0.5f;
            float cy = height * 0.5f;
            float arm = Math.min(width, height) * 0.14f;
            float gap = Math.min(width, height) * 0.025f;
            return new float[]{
                    cx - arm, cy, cx - gap, cy,
                    cx + gap, cy, cx + arm, cy,
                    cx, cy - arm, cx, cy - gap,
                    cx, cy + gap, cx, cy + arm,
            };
        }
        // Default: Rule of thirds (3x3)
        float x1 = width / 3f;
        float x2 = width * 2f / 3f;
        float y1 = height / 3f;
        float y2 = height * 2f / 3f;
        return new float[]{
                x1, 0f, x1, height,
                x2, 0f, x2, height,
                0f, y1, width, y1,
                0f, y2, width, y2,
        };
    }

    public static String normalizeStyle(String raw) {
        if (STYLE_GRID4.equals(raw) || STYLE_GOLDEN.equals(raw) || STYLE_CROSSHAIR.equals(raw)) {
            return raw;
        }
        return STYLE_THIRDS;
    }

    @Override
    public void draw(Canvas canvas) {
        if (LocketPatchesSettings.isPaused()) {
            return;
        }
        Rect bounds = getBounds();
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) {
            return;
        }

        boolean gridApplied = LocketPatchesSettings.isApplied(LocketPatchFeature.CAMERA_GRID_OVERLAY);
        boolean gridEnabled = gridApplied
                && LocketPatchesSettings.isEnabled(LocketPatchFeature.CAMERA_GRID_OVERLAY);
        boolean showGridButton = isGridButtonVisible();
        boolean showTimerButton = isTimerButtonVisible();
        float[] timerState = computeCountdownState(timerStartMs, timerDurationMs, SystemClock.uptimeMillis());
        boolean showCountdown = timerState.length == 2;
        if (!gridEnabled && !showGridButton && !showTimerButton && !showCountdown) {
            return;
        }

        String style = gridApplied
                ? LocketPatchesSettings.getOptionString(LocketPatchOption.GRID_STYLE)
                : STYLE_THIRDS;

        canvas.save();
        canvas.translate(bounds.left, bounds.top);

        if (gridEnabled) {
            int opacityPct = LocketPatchesSettings.getOptionInt(LocketPatchOption.GRID_OPACITY_PCT);
            int whiteAlpha = Math.max(20, Math.min(255, Math.round(opacityPct * 2.55f)));
            int shadowAlpha = Math.max(12, Math.round(whiteAlpha * 0.45f));

            float[] lines = computeGuideSegments(style, (float) w, (float) h);
            if (lines.length >= 4) {
                shadowPaint.setColor((shadowAlpha << 24));
                shadowPaint.setStrokeWidth(Math.max(2f, 2.0f * density));
                linePaint.setColor((whiteAlpha << 24) | 0x00FFFFFF);
                linePaint.setStrokeWidth(Math.max(1f, 1.0f * density));
                canvas.drawLines(lines, shadowPaint);
                canvas.drawLines(lines, linePaint);
            }
        }

        if (showGridButton) {
            drawQuickToggleButton(canvas, (float) w, (float) h, gridEnabled, style);
        }

        if (showTimerButton) {
            String timerSec = normalizeTimerSec(
                    LocketPatchesSettings.getOptionString(LocketPatchOption.CAMERA_SELF_TIMER_SEC));
            drawTimerButton(canvas, (float) w, (float) h, timerSec);
        }

        if (showCountdown) {
            drawTimerCountdown(canvas, (float) w, (float) h, Math.round(timerState[0]), timerState[1]);
        }

        canvas.restore();
    }

    private void drawTimerCountdown(
            Canvas canvas,
            float width,
            float height,
            int remainingSec,
            float fraction
    ) {
        float cx = width * 0.5f;
        float cy = height * 0.5f;
        float radius = Math.min(Math.min(width, height) * 0.20f, 54f * density);
        float stroke = Math.max(3.5f * density, radius * 0.11f);

        canvas.drawCircle(cx, cy, radius, timerBgPaint);

        RectF arc = new RectF(
                cx - radius + stroke * 0.5f,
                cy - radius + stroke * 0.5f,
                cx + radius - stroke * 0.5f,
                cy + radius - stroke * 0.5f
        );
        timerTrackPaint.setStrokeWidth(stroke);
        canvas.drawOval(arc, timerTrackPaint);

        timerRingPaint.setStrokeWidth(stroke);
        canvas.drawArc(arc, -90f, 360f * fraction, false, timerRingPaint);

        String label = Integer.toString(Math.max(1, remainingSec));
        float textSize = radius * 1.05f;
        timerTextPaint.setTextSize(textSize);
        timerTextShadowPaint.setTextSize(textSize);
        Paint.FontMetrics fm = timerTextPaint.getFontMetrics();
        float baseline = cy - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(label, cx, baseline + 2f * density, timerTextShadowPaint);
        canvas.drawText(label, cx, baseline, timerTextPaint);
    }

    private void drawQuickToggleButton(
            Canvas canvas,
            float width,
            float height,
            boolean gridEnabled,
            String style
    ) {
        float[] rect = computeQuickButtonRect(width, height, density);
        if (rect.length < 4) {
            return;
        }
        float cx = (rect[0] + rect[2]) * 0.5f;
        float cy = (rect[1] + rect[3]) * 0.5f;
        float radius = (rect[2] - rect[0]) * 0.5f;

        canvas.save();
        if (pressedButton == BTN_GRID) {
            canvas.scale(0.90f, 0.90f, cx, cy);
        }

        btnFillPaint.setColor(gridEnabled ? COLOR_BTN_BG_ON : COLOR_BTN_BG_OFF);
        canvas.drawCircle(cx, cy, radius, btnFillPaint);

        btnStrokePaint.setColor(gridEnabled ? COLOR_BTN_STROKE_ON : COLOR_BTN_STROKE_OFF);
        btnStrokePaint.setStrokeWidth((gridEnabled ? 1.25f : 1.0f) * density);
        canvas.drawCircle(cx, cy, radius - btnStrokePaint.getStrokeWidth() * 0.5f, btnStrokePaint);

        // Crisp 15dp vector glyph inside the 34dp pill, reflecting active style.
        float halfIcon = 7.2f * density;
        float left = cx - halfIcon;
        float top = cy - halfIcon;
        float right = cx + halfIcon;
        float bottom = cy + halfIcon;

        btnIconPaint.setColor(gridEnabled ? COLOR_BTN_ICON_ON : COLOR_BTN_ICON_OFF);
        btnIconPaint.setStrokeWidth(1.35f * density);

        String resolved = normalizeStyle(style);
        if (STYLE_CROSSHAIR.equals(resolved)) {
            float gap = 2.2f * density;
            canvas.drawLine(left, cy, cx - gap, cy, btnIconPaint);
            canvas.drawLine(cx + gap, cy, right, cy, btnIconPaint);
            canvas.drawLine(cx, top, cx, cy - gap, btnIconPaint);
            canvas.drawLine(cx, cy + gap, cx, bottom, btnIconPaint);
        } else {
            // Rounded outer frame + inner guide lines (3x3, 4x4, or golden)
            float r = 2.2f * density;
            canvas.drawRoundRect(new RectF(left, top, right, bottom), r, r, btnIconPaint);
            float span = right - left;
            if (STYLE_GRID4.equals(resolved)) {
                for (int i = 1; i <= 3; i++) {
                    float f = i * 0.25f;
                    canvas.drawLine(left + span * f, top, left + span * f, bottom, btnIconPaint);
                    canvas.drawLine(left, top + span * f, right, top + span * f, btnIconPaint);
                }
            } else if (STYLE_GOLDEN.equals(resolved)) {
                float p1 = GOLDEN_LOWER;
                float p2 = GOLDEN_UPPER;
                canvas.drawLine(left + span * p1, top, left + span * p1, bottom, btnIconPaint);
                canvas.drawLine(left + span * p2, top, left + span * p2, bottom, btnIconPaint);
                canvas.drawLine(left, top + span * p1, right, top + span * p1, btnIconPaint);
                canvas.drawLine(left, top + span * p2, right, top + span * p2, btnIconPaint);
            } else {
                float t1 = span / 3f;
                float t2 = span * 2f / 3f;
                canvas.drawLine(left + t1, top, left + t1, bottom, btnIconPaint);
                canvas.drawLine(left + t2, top, left + t2, bottom, btnIconPaint);
                canvas.drawLine(left, top + t1, right, top + t1, btnIconPaint);
                canvas.drawLine(left, top + t2, right, top + t2, btnIconPaint);
            }
        }

        canvas.restore();
    }

    private void drawTimerButton(
            Canvas canvas,
            float width,
            float height,
            String timerSec
    ) {
        float[] rect = computeTimerButtonRect(width, height, density);
        if (rect.length < 4) {
            return;
        }
        float cx = (rect[0] + rect[2]) * 0.5f;
        float cy = (rect[1] + rect[3]) * 0.5f;
        float radius = (rect[2] - rect[0]) * 0.5f;
        boolean active = !"0".equals(timerSec);

        canvas.save();
        if (pressedButton == BTN_TIMER) {
            canvas.scale(0.90f, 0.90f, cx, cy);
        }

        btnFillPaint.setColor(active ? COLOR_BTN_BG_ON : COLOR_BTN_BG_OFF);
        canvas.drawCircle(cx, cy, radius, btnFillPaint);

        btnStrokePaint.setColor(active ? COLOR_BTN_STROKE_ON : COLOR_BTN_STROKE_OFF);
        btnStrokePaint.setStrokeWidth((active ? 1.25f : 1.0f) * density);
        canvas.drawCircle(cx, cy, radius - btnStrokePaint.getStrokeWidth() * 0.5f, btnStrokePaint);

        if (active) {
            // Bold duration label ("3s", "5s", "10s") matching stock Zoom pill typography.
            String label = timerSec + "s";
            btnTextPaint.setColor(COLOR_BTN_ICON_ON);
            btnTextPaint.setTextSize((label.length() >= 3 ? 10.5f : 11.5f) * density);
            Paint.FontMetrics fm = btnTextPaint.getFontMetrics();
            float baseline = cy - (fm.ascent + fm.descent) * 0.5f;
            canvas.drawText(label, cx, baseline, btnTextPaint);
        } else {
            // Crisp anti-aliased stopwatch glyph (face + top crown + diagonal hand).
            btnIconPaint.setColor(COLOR_BTN_ICON_OFF);
            btnIconPaint.setStrokeWidth(1.45f * density);
            float faceR = 6.2f * density;
            float faceCy = cy + 1.1f * density;
            canvas.drawCircle(cx, faceCy, faceR, btnIconPaint);
            // Top crown cap & stem
            float crownY = faceCy - faceR - 2.4f * density;
            canvas.drawLine(cx - 2.3f * density, crownY, cx + 2.3f * density, crownY, btnIconPaint);
            canvas.drawLine(cx, crownY, cx, faceCy - faceR, btnIconPaint);
            // Stopwatch hand (pointing toward ~1:30)
            canvas.drawLine(cx, faceCy, cx + 3.0f * density, faceCy - 2.6f * density, btnIconPaint);
        }

        canvas.restore();
    }

    @Override
    public void setAlpha(int alpha) {
        // Opacity is controlled live by LocketPatchOption.GRID_OPACITY_PCT.
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        linePaint.setColorFilter(colorFilter);
    }

    @Override
    @SuppressWarnings("deprecation")
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
