// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketAppIconDialog.java
// Java / Android API 26+ / Interactive 35-icon visual App Icon Studio bottom sheet

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Locket-styled bottom sheet rendering all 35 built-in {@code MainActivity*} launcher icons
 * discovered from the installed APK manifest with live 1-tap switching & anti-reset lock.
 *
 * <p>Adapted from {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
final class LocketAppIconDialog extends Dialog {

    private final Activity hostActivity;
    private final LocketTheme theme;
    private final LocketSheetComponents ui;
    private final Runnable onChanged;

    private View sheetContainer;
    private float dragStartRawY;
    private boolean isDraggingSheet;

    private LinearLayout listContainer;
    private TextView currentSummaryView;

    /** Convenience static launcher for callers outside the dialog theme scope. */
    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new LocketAppIconDialog(activity, new LocketTheme(activity), null).show();
    }

    LocketAppIconDialog(Activity activity, LocketTheme theme) {
        this(activity, theme, null);
    }

    LocketAppIconDialog(Activity activity, LocketTheme theme, Runnable onChanged) {
        super(activity, android.R.style.Theme_Translucent_NoTitleBar);
        this.hostActivity = activity;
        this.theme = theme != null ? theme : new LocketTheme(activity);
        this.ui = new LocketSheetComponents(this.theme);
        this.onChanged = onChanged;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        buildUi();
        populateIcons();
    }

    @Override
    public void show() {
        if (hostActivity == null || hostActivity.isFinishing() || hostActivity.isDestroyed()) {
            return;
        }
        super.show();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(LocketTheme.COLOR_BACKDROP));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                window.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                applyEdgeToEdge(window);
                window.getDecorView();
                WindowInsetsController controller = window.getInsetsController();
                if (controller != null) {
                    controller.setSystemBarsAppearance(
                            0,
                            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                    );
                }
            } else {
                applyLegacySystemBarColors(window);
            }
        }
        if (sheetContainer != null) {
            sheetContainer.setTranslationY(theme.dp(48));
            sheetContainer.setAlpha(0f);
            sheetContainer.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(190L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    private void buildUi() {
        FrameLayout backdrop = new FrameLayout(hostActivity);
        backdrop.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setOnClickListener(v -> dismiss());

        LinearLayout sheet = new LinearLayout(hostActivity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setBackground(theme.buildSheetBackground());
        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.BOTTOM);
        sheetLp.topMargin = theme.dp(72);
        sheet.setLayoutParams(sheetLp);
        this.sheetContainer = sheet;

        backdrop.setOnApplyWindowInsetsListener((v, insets) -> {
            int topInset;
            int bottomInset;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                topInset = sys.top;
                bottomInset = sys.bottom;
            } else {
                topInset = legacyTopInset(insets);
                bottomInset = legacyBottomInset(insets);
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
            lp.topMargin = topInset + theme.dp(40);
            sheet.setLayoutParams(lp);
            sheet.setPadding(0, 0, 0, Math.max(bottomInset, theme.dp(16)));
            return insets;
        });

        LinearLayout dragHandle = new LinearLayout(hostActivity);
        dragHandle.setOrientation(LinearLayout.VERTICAL);
        dragHandle.addView(ui.buildGrabber());

        LinearLayout header = new LinearLayout(hostActivity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(theme.dp(20), theme.dp(4), theme.dp(16), theme.dp(10));

        TextView title = new TextView(hostActivity);
        title.setText(LocketI18n.t("App Icon Studio (35 Icons)", "Studio Bi\u1EC3u T\u01B0\u1EE3ng (35 Icon)"));
        title.setTextColor(LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setTypeface(theme.fontBold);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        View closeBtn = ui.buildIconBadge(
                "ic_close_v2", LocketTheme.COLOR_WHITE, LocketTheme.COLOR_WHITE_08, theme.dp(32), theme.dp(15));
        closeBtn.setOnClickListener(v -> dismiss());
        header.addView(closeBtn);
        dragHandle.addView(header);
        attachSwipeToDismiss(dragHandle);
        sheet.addView(dragHandle);

        ScrollView scroll = new ScrollView(hostActivity);
        scroll.setVerticalScrollBarEnabled(false);

        listContainer = new LinearLayout(hostActivity);
        listContainer.setOrientation(LinearLayout.VERTICAL);
        listContainer.setPadding(theme.dp(16), theme.dp(4), theme.dp(16), theme.dp(28));

        LinearLayout summaryCard = ui.buildCard();
        summaryCard.setPadding(theme.dp(16), theme.dp(12), theme.dp(16), theme.dp(12));

        LinearLayout summaryTopRow = new LinearLayout(hostActivity);
        summaryTopRow.setOrientation(LinearLayout.HORIZONTAL);
        summaryTopRow.setGravity(Gravity.CENTER_VERTICAL);

        currentSummaryView = new TextView(hostActivity);
        currentSummaryView.setTextColor(LocketTheme.COLOR_GOLD);
        currentSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        currentSummaryView.setTypeface(theme.fontBold);
        currentSummaryView.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        summaryTopRow.addView(currentSummaryView);

        TextView resetBtn = new TextView(hostActivity);
        resetBtn.setText(LocketI18n.t("Reset Default", "M\u1EB7c \u0111\u1ECBnh"));
        resetBtn.setTextColor(LocketTheme.COLOR_WHITE);
        resetBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        resetBtn.setTypeface(theme.fontSemibold);
        resetBtn.setPadding(theme.dp(10), theme.dp(5), theme.dp(10), theme.dp(5));
        resetBtn.setBackground(theme.buildValueChipBackground());
        resetBtn.setOnClickListener(v -> {
            LocketAppIconManager.resetToDefaultIcon(hostActivity);
            Toast.makeText(
                    hostActivity,
                    LocketI18n.t("Icon reset to Default (applies on exit)", "\u0110\u00E3 \u0111\u1EB7t l\u1EA1i bi\u1EC3u t\u01B0\u1EE3ng m\u1EB7c \u0111\u1ECBnh (\u0111\u1ED5i khi tho\u00E1t app)"),
                    Toast.LENGTH_SHORT
            ).show();
            populateIcons();
            if (onChanged != null) {
                onChanged.run();
            }
        });
        summaryTopRow.addView(resetBtn);
        summaryCard.addView(summaryTopRow);

        TextView hint = new TextView(hostActivity);
        hint.setText(LocketI18n.t(
                "Tap any icon to switch your home-screen launcher icon cleanly when leaving the app "
                        + "(100% non-root, protected against automatic JS resets).",
                "Ch\u1EA1m v\u00E0o bi\u1EC3u t\u01B0\u1EE3ng b\u1EA5t k\u1EF3 \u0111\u1EC3 \u0111\u1ED5i icon m\u00E0n h\u00ECnh ch\u00EDnh an to\u00E0n khi tho\u00E1t app "
                        + "(100% kh\u00F4ng c\u1EA7n root, ch\u1ED1ng t\u1EF1 reset)."
        ));
        hint.setTextColor(LocketTheme.COLOR_WHITE_60);
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        hint.setTypeface(theme.fontMedium);
        hint.setPadding(0, theme.dp(4), 0, 0);
        summaryCard.addView(hint);
        listContainer.addView(summaryCard);

        scroll.addView(listContainer);
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        backdrop.addView(sheet);
        setContentView(backdrop);
    }

    private void populateIcons() {
        while (listContainer.getChildCount() > 1) {
            listContainer.removeViewAt(1);
        }
        List<LocketAppIconManager.IconItem> icons = LocketAppIconManager.discoverAvailableIcons(hostActivity);
        String activeName = LocketAppIconManager.getActiveIconName(hostActivity);
        currentSummaryView.setText(LocketI18n.t(
                "Active: " + LocketAppIconManager.formatDisplayLabel(activeName)
                        + "  \u2022  " + icons.size() + " icons",
                "\u0110ang d\u00F9ng: " + LocketAppIconManager.formatDisplayLabel(activeName)
                        + "  \u2022  " + icons.size() + " icon"
        ));

        Map<String, List<LocketAppIconManager.IconItem>> grouped = new LinkedHashMap<>();
        for (LocketAppIconManager.IconItem item : icons) {
            List<LocketAppIconManager.IconItem> bucket = grouped.get(item.category);
            if (bucket == null) {
                bucket = new ArrayList<>();
                grouped.put(item.category, bucket);
            }
            bucket.add(item);
        }

        for (Map.Entry<String, List<LocketAppIconManager.IconItem>> entry : grouped.entrySet()) {
            LinearLayout card = ui.buildCard();
            card.setPadding(theme.dp(10), theme.dp(12), theme.dp(10), theme.dp(8));

            List<LocketAppIconManager.IconItem> groupItems = entry.getValue();
            int cols = 4;
            for (int i = 0; i < groupItems.size(); i += cols) {
                LinearLayout row = new LinearLayout(hostActivity);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setPadding(0, 0, 0, theme.dp(10));
                for (int c = 0; c < cols; c++) {
                    int idx = i + c;
                    if (idx < groupItems.size()) {
                        row.addView(buildIconTile(groupItems.get(idx)));
                    } else {
                        View spacer = new View(hostActivity);
                        row.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
                    }
                }
                card.addView(row);
            }
            ui.addSection(listContainer, entry.getKey().toUpperCase(Locale.US), card);
        }
    }

    private View buildIconTile(final LocketAppIconManager.IconItem item) {
        LinearLayout tile = new LinearLayout(hostActivity);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(theme.dp(4), theme.dp(6), theme.dp(4), theme.dp(6));
        tile.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        GradientDrawable tileBg = new GradientDrawable();
        tileBg.setCornerRadius(theme.dp(14));
        tileBg.setColor(item.active ? LocketTheme.COLOR_GOLD_TINT : Color.TRANSPARENT);
        if (item.active) {
            tileBg.setStroke(theme.dp(1), LocketTheme.COLOR_GOLD);
        }
        tile.setBackground(tileBg);

        FrameLayout iconWrap = new FrameLayout(hostActivity);
        int iconPx = theme.dp(52);
        FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(iconPx, iconPx);
        ivLp.gravity = Gravity.CENTER;

        ImageView iv = new ImageView(hostActivity);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        if (item.iconDrawable != null) {
            iv.setImageDrawable(item.iconDrawable);
        } else {
            iv.setImageDrawable(theme.loadLocketDrawable("ic_gold_heart"));
        }
        iconWrap.addView(iv, ivLp);
        tile.addView(iconWrap, new LinearLayout.LayoutParams(iconPx, iconPx));

        TextView lbl = new TextView(hostActivity);
        lbl.setText(item.displayLabel);
        lbl.setTextColor(item.active ? LocketTheme.COLOR_GOLD : LocketTheme.COLOR_WHITE_60);
        lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        lbl.setTypeface(item.active ? theme.fontBold : theme.fontMedium);
        lbl.setGravity(Gravity.CENTER);
        lbl.setMaxLines(2);
        lbl.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lblLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lblLp.topMargin = theme.dp(5);
        tile.addView(lbl, lblLp);

        tile.setOnClickListener(v -> {
            if (LocketAppIconManager.applyIcon(hostActivity, item.iconName)) {
                Toast.makeText(
                        hostActivity,
                        LocketI18n.t(
                                "Icon set: " + item.displayLabel + " (applies on exit)",
                                "\u0110\u00E3 ch\u1ECDn icon: " + item.displayLabel + " (\u0111\u1ED5i khi tho\u00E1t app)"
                        ),
                        Toast.LENGTH_SHORT
                ).show();
                populateIcons();
                if (onChanged != null) {
                    onChanged.run();
                }
            }
        });
        return tile;
    }

    @SuppressWarnings("deprecation")
    private static void applyEdgeToEdge(Window window) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(false);
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyLegacySystemBarColors(Window window) {
        window.setStatusBarColor(0x00000000);
        window.setNavigationBarColor(LocketTheme.COLOR_SHEET_BG);
    }

    @SuppressWarnings("deprecation")
    private static int legacyTopInset(WindowInsets insets) {
        return insets.getSystemWindowInsetTop();
    }

    @SuppressWarnings("deprecation")
    private static int legacyBottomInset(WindowInsets insets) {
        return insets.getSystemWindowInsetBottom();
    }

    private void attachSwipeToDismiss(View handle) {
        final int dismissThreshold = theme.dp(96);
        handle.setOnTouchListener((v, event) -> {
            if (sheetContainer == null) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartRawY = event.getRawY();
                    isDraggingSheet = true;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (!isDraggingSheet) {
                        return false;
                    }
                    float dy = Math.max(0f, event.getRawY() - dragStartRawY);
                    sheetContainer.setTranslationY(dy);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    if (!isDraggingSheet) {
                        return false;
                    }
                    isDraggingSheet = false;
                    float dragged = sheetContainer.getTranslationY();
                    if (dragged >= dismissThreshold) {
                        sheetContainer.animate()
                                .translationY(sheetContainer.getHeight())
                                .setDuration(160L)
                                .withEndAction(this::dismiss)
                                .start();
                    } else {
                        sheetContainer.animate()
                                .translationY(0f)
                                .setDuration(180L)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                    }
                    return true;
                default:
                    return false;
            }
        });
    }
}
