// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketGridDrawable.java
// Java / Android API 26+ / Non-interactive ViewOverlay composition grid drawn over CameraX PreviewView

package io.github.ryuuseiakira.locket.extension;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

/**
 * Draws a live-configurable composition grid ({@code thirds}, {@code grid4}, {@code golden},
 * {@code crosshair}) inside {@code PreviewView}'s {@link android.view.ViewOverlay}.
 *
 * <p>Attaching to {@code ViewOverlay} keeps the grid intact across CameraX surface re-inits
 * ({@code removeAllViews()}), prevents touch interception, and guarantees the lines never appear in
 * captured photos or {@code PixelCopy} / {@code getBitmap()} snapshots.
 */
@SuppressWarnings("unused")
public final class LocketGridDrawable extends Drawable {

    public static final String STYLE_THIRDS = "thirds";
    public static final String STYLE_GRID4 = "grid4";
    public static final String STYLE_GOLDEN = "golden";
    public static final String STYLE_CROSSHAIR = "crosshair";

    /** Golden ratio conjugate: 1 / (1 + phi) = (3 - sqrt(5)) / 2 ~= 0.38196601. */
    static final float GOLDEN_LOWER = 0.38196601f;
    static final float GOLDEN_UPPER = 1.0f - GOLDEN_LOWER;

    private static final Object LOCK = new Object();
    private static final WeakHashMap<View, Attachment> ATTACHED = new WeakHashMap<>();

    private final Paint linePaint;
    private final Paint shadowPaint;
    private final float density;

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
        if (!LocketPatchesSettings.isApplied(LocketPatchFeature.CAMERA_GRID_OVERLAY)
                || !LocketPatchesSettings.isActive(LocketPatchFeature.CAMERA_GRID_OVERLAY)) {
            return;
        }
        Rect bounds = getBounds();
        int w = bounds.width();
        int h = bounds.height();
        if (w <= 0 || h <= 0) {
            return;
        }

        String style = LocketPatchesSettings.getOptionString(LocketPatchOption.GRID_STYLE);
        int opacityPct = LocketPatchesSettings.getOptionInt(LocketPatchOption.GRID_OPACITY_PCT);
        int whiteAlpha = Math.max(20, Math.min(255, Math.round(opacityPct * 2.55f)));
        int shadowAlpha = Math.max(12, Math.round(whiteAlpha * 0.45f));

        float[] lines = computeGuideSegments(style, (float) w, (float) h);
        if (lines.length < 4) {
            return;
        }

        shadowPaint.setColor((shadowAlpha << 24));
        shadowPaint.setStrokeWidth(Math.max(2f, 2.0f * density));
        linePaint.setColor((whiteAlpha << 24) | 0x00FFFFFF);
        linePaint.setStrokeWidth(Math.max(1f, 1.0f * density));

        canvas.save();
        canvas.translate(bounds.left, bounds.top);
        canvas.drawLines(lines, shadowPaint);
        canvas.drawLines(lines, linePaint);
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
