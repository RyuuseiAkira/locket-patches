// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesDialog.java
// Java / Android API 26+ / Native dark modal Settings UI for toggling Locket Patches

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Process;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Full-screen dark modal dialog rendering runtime patch controls in Locket's visual palette.
 *
 * <p>Uses a {@link Dialog} over {@code MainActivity} so no manifest edits or extra activities
 * are required.
 */
final class LocketPatchesDialog extends Dialog {

    private static final int COLOR_BG = 0xFF0E0E10;
    private static final int COLOR_CARD = 0xFF1A1A1F;
    private static final int COLOR_BANNER = 0xFF2B220B;
    private static final int COLOR_DIVIDER = 0xFF282830;
    private static final int COLOR_ACCENT = 0xFFFFB000;
    private static final int COLOR_TEXT_PRIMARY = 0xFFF5F5F7;
    private static final int COLOR_TEXT_SECONDARY = 0xFF9E9EA8;
    private static final int COLOR_SWITCH_OFF = 0xFF3A3A44;
    private static final int COLOR_DANGER = 0xFFFF6B6B;

    private final Activity hostActivity;
    private View restartBanner;

    LocketPatchesDialog(Activity activity) {
        super(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        this.hostActivity = activity;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        buildUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window == null) {
            return;
        }
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        window.setBackgroundDrawable(new ColorDrawable(COLOR_BG));
        window.setStatusBarColor(COLOR_BG);
        window.setNavigationBarColor(COLOR_BG);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(lp);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.setDecorFitsSystemWindows(true);
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(
                        0,
                        WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                                | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
                );
            }
        }
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(hostActivity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COLOR_BG);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            int top;
            int bottom;
            int left;
            int right;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(WindowInsets.Type.systemBars());
                top = sys.top;
                bottom = sys.bottom;
                left = sys.left;
                right = sys.right;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
                left = insets.getSystemWindowInsetLeft();
                right = insets.getSystemWindowInsetRight();
            }
            v.setPadding(left, top, right, bottom);
            return insets;
        });

        root.addView(buildHeader());
        restartBanner = buildRestartBanner();
        restartBanner.setVisibility(View.GONE);
        root.addView(restartBanner);

        ScrollView scrollView = new ScrollView(hostActivity);
        scrollView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scrollView.setFillViewport(true);

        LinearLayout content = new LinearLayout(hostActivity);
        content.setOrientation(LinearLayout.VERTICAL);
        int hPad = dp(16);
        int vPad = dp(12);
        content.setPadding(hPad, vPad, hPad, dp(28));

        LinearLayout masterCard = buildCard();
        addToggleRow(
                masterCard,
                "Pause all patches",
                "Temporarily restore stock Locket behavior across all toggleable patches",
                LocketPatchesSettings.isPaused(),
                true,
                checked -> LocketPatchesSettings.setPaused(hostActivity, checked)
        );
        addSection(content, "MASTER CONTROL", masterCard);

        LinearLayout goldCameraCard = buildCard();
        if (LocketPatchesSettings.isUnlockGoldApplied()) {
            addToggleRow(
                    goldCameraCard,
                    "Unlock Gold",
                    "Enable client-side Locket Gold features",
                    LocketPatchesSettings.isUnlockGold(),
                    true,
                    checked -> LocketPatchesSettings.setUnlockGold(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isFastCameraApplied()) {
            addToggleRow(
                    goldCameraCard,
                    "Faster camera shutter (API 34+)",
                    "Use quick preview snapshot instead of full capture (trades low-light HDR quality)",
                    LocketPatchesSettings.isFastCamera(),
                    true,
                    checked -> LocketPatchesSettings.setFastCamera(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isDefaultBackCameraApplied()) {
            addToggleRow(
                    goldCameraCard,
                    "Default back camera",
                    "Start main camera on rear lens at launch (baked at patch time)",
                    LocketPatchesSettings.isDefaultBackCamera(),
                    false,
                    null
            );
        }
        if (LocketPatchesSettings.isRemoveWatermarksApplied()) {
            addToggleRow(
                    goldCameraCard,
                    "Remove share watermarks",
                    "Strip Locket overlays from shared images (live, instant)",
                    LocketPatchesSettings.isRemoveWatermarks(),
                    false,
                    checked -> LocketPatchesSettings.setRemoveWatermarks(hostActivity, checked)
            );
        }
        if (goldCameraCard.getChildCount() > 0) {
            addSection(content, "GOLD & CAMERA", goldCameraCard);
        }

        LinearLayout feedPrivacyCard = buildCard();
        if (LocketPatchesSettings.isRemoveAdsApplied()) {
            addToggleRow(
                    feedPrivacyCard,
                    "Remove ads",
                    "Disable History feed ads and ad SDK initialization",
                    LocketPatchesSettings.isRemoveAds(),
                    true,
                    checked -> LocketPatchesSettings.setRemoveAds(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isHideUpsellsApplied()) {
            addToggleRow(
                    feedPrivacyCard,
                    "Hide upgrade & invite prompts",
                    "Suppress Gold subscribe buttons and referral upsells",
                    LocketPatchesSettings.isHideUpsells(),
                    true,
                    checked -> LocketPatchesSettings.setHideUpsells(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isBypassUpdatesApplied()) {
            addToggleRow(
                    feedPrivacyCard,
                    "Bypass forced updates",
                    "Skip Play in-app update flows (live, instant)",
                    LocketPatchesSettings.isBypassUpdates(),
                    false,
                    checked -> LocketPatchesSettings.setBypassUpdates(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isDisableTrackingApplied()) {
            addToggleRow(
                    feedPrivacyCard,
                    "Disable tracking & analytics",
                    "Block native telemetry SDK events (live, instant)",
                    LocketPatchesSettings.isDisableTracking(),
                    false,
                    checked -> LocketPatchesSettings.setDisableTracking(hostActivity, checked)
            );
        }
        if (feedPrivacyCard.getChildCount() > 0) {
            addSection(content, "FEED & PRIVACY", feedPrivacyCard);
        }

        LinearLayout actionsCard = buildCard();
        addActionRow(
                actionsCard,
                "Restart Locket",
                "Apply pending JS configuration changes immediately",
                COLOR_ACCENT,
                this::restartApp
        );
        addActionRow(
                actionsCard,
                "Reset to defaults",
                "Restore all patch switches to their initial values",
                COLOR_DANGER,
                () -> {
                    LocketPatchesSettings.resetToDefaults(hostActivity);
                    dismiss();
                    LocketPatchesEntry.show(hostActivity);
                }
        );
        addSection(content, "ACTIONS", actionsCard);

        TextView footer = new TextView(hostActivity);
        footer.setText("Locket Patches v" + BuildConfig.BUNDLE_VERSION);
        footer.setTextColor(COLOR_TEXT_SECONDARY);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLp.topMargin = dp(18);
        footer.setLayoutParams(footerLp);
        content.addView(footer);

        scrollView.addView(content);
        root.addView(scrollView);
        setContentView(root);
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(hostActivity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(14), dp(14), dp(14));
        header.setBackgroundColor(COLOR_BG);

        TextView title = new TextView(hostActivity);
        title.setText("Locket Patches");
        title.setTextColor(COLOR_TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        TextView close = new TextView(hostActivity);
        close.setText("Done");
        close.setTextColor(COLOR_ACCENT);
        close.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        close.setTypeface(Typeface.DEFAULT_BOLD);
        close.setPadding(dp(12), dp(8), dp(12), dp(8));
        close.setOnClickListener(v -> dismiss());
        header.addView(close);

        return header;
    }

    private View buildRestartBanner() {
        LinearLayout banner = new LinearLayout(hostActivity);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setBackgroundColor(COLOR_BANNER);
        banner.setPadding(dp(16), dp(10), dp(16), dp(10));

        TextView label = new TextView(hostActivity);
        label.setText("Restart Locket to apply changes");
        label.setTextColor(COLOR_TEXT_PRIMARY);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        banner.addView(label);

        TextView btn = new TextView(hostActivity);
        btn.setText("Restart");
        btn.setTextColor(COLOR_BG);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setPadding(dp(14), dp(6), dp(14), dp(6));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_ACCENT);
        bg.setCornerRadius(dp(14));
        btn.setBackground(bg);
        btn.setOnClickListener(v -> restartApp());
        banner.addView(btn);

        return banner;
    }

    private LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(hostActivity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_CARD);
        bg.setCornerRadius(dp(16));
        card.setBackground(bg);
        return card;
    }

    private void addSection(LinearLayout parent, String titleText, LinearLayout card) {
        TextView label = new TextView(hostActivity);
        label.setText(titleText);
        label.setTextColor(COLOR_TEXT_SECONDARY);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        label.setTypeface(Typeface.DEFAULT_BOLD);
        label.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(14);
        lp.bottomMargin = dp(6);
        lp.leftMargin = dp(4);
        label.setLayoutParams(lp);
        parent.addView(label);
        parent.addView(card);
    }

    private void addDivider(LinearLayout card) {
        if (card.getChildCount() == 0) {
            return;
        }
        View divider = new View(hostActivity);
        divider.setBackgroundColor(COLOR_DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        divider.setLayoutParams(lp);
        card.addView(divider);
    }

    private interface ToggleListener {
        void onChanged(boolean checked);
    }

    private void addToggleRow(
            LinearLayout card,
            String titleText,
            String subtitleText,
            boolean initialChecked,
            boolean requiresRestart,
            ToggleListener listener
    ) {
        addDivider(card);

        LinearLayout row = new LinearLayout(hostActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(13), dp(16), dp(13));

        LinearLayout textCol = new LinearLayout(hostActivity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, dp(12), 0);

        TextView title = new TextView(hostActivity);
        title.setText(titleText);
        title.setTextColor(COLOR_TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        textCol.addView(title);

        TextView subtitle = new TextView(hostActivity);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(COLOR_TEXT_SECONDARY);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setPadding(0, dp(2), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);

        Switch toggle = new Switch(hostActivity);
        toggle.setChecked(initialChecked);
        ColorStateList thumbTint = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{COLOR_TEXT_PRIMARY, 0xFFD0D0D8}
        );
        ColorStateList trackTint = new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{COLOR_ACCENT, COLOR_SWITCH_OFF}
        );
        toggle.setThumbTintList(thumbTint);
        toggle.setTrackTintList(trackTint);

        if (listener == null) {
            toggle.setEnabled(false);
            toggle.setAlpha(0.5f);
        } else {
            toggle.setOnCheckedChangeListener((buttonView, isChecked) -> {
                listener.onChanged(isChecked);
                if (requiresRestart && restartBanner != null) {
                    restartBanner.setVisibility(View.VISIBLE);
                }
            });
            row.setOnClickListener(v -> toggle.toggle());
        }

        row.addView(toggle);
        card.addView(row);
    }

    private void addActionRow(
            LinearLayout card,
            String titleText,
            String subtitleText,
            int titleColor,
            Runnable action
    ) {
        addDivider(card);

        LinearLayout row = new LinearLayout(hostActivity);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(13), dp(16), dp(13));
        row.setOnClickListener(v -> action.run());

        TextView title = new TextView(hostActivity);
        title.setText(titleText);
        title.setTextColor(titleColor);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(title);

        TextView subtitle = new TextView(hostActivity);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(COLOR_TEXT_SECONDARY);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setPadding(0, dp(2), 0, 0);
        row.addView(subtitle);

        card.addView(row);
    }

    private void restartApp() {
        dismiss();
        Intent launch = hostActivity.getPackageManager()
                .getLaunchIntentForPackage(hostActivity.getPackageName());
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            hostActivity.startActivity(launch);
        }
        hostActivity.finishAffinity();
        Process.killProcess(Process.myPid());
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                hostActivity.getResources().getDisplayMetrics()
        ));
    }
}
