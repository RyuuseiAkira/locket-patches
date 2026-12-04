// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesDialog.java
// Java / Android API 26+ / Locket-native bottom-sheet Settings GUI for toggling Locket Patches

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Process;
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
import java.util.List;

/**
 * Bottom-sheet modal styled after Locket's {@code AccountManagementSheet} using Locket's bundled
 * {@code ProximaSoft} fonts, surface palette ({@code #171717} / {@code #242326} / {@code #FFB800}),
 * bundled {@code ic_*} vector drawables, and custom animated {@link LocketToggleView} switches.
 */
final class LocketPatchesDialog extends Dialog {

    // Exact color tokens extracted from Locket's Hermes theme bundle.
    private static final int COLOR_BACKDROP = 0x99000000;          // BLACK60
    private static final int COLOR_SHEET_BG = 0xFF171717;          // BOTTOM_SHEET_SURFACE
    private static final int COLOR_CARD_BG = 0xFF242326;           // CARD / DARK_GRAY
    private static final int COLOR_GOLD = 0xFFFFB800;              // YELLOW / GOLD_PRIMARY
    private static final int COLOR_GOLD_LIGHT = 0xFFFFE399;        // GOLD_HIGHLIGHT_START
    private static final int COLOR_GOLD_TINT = 0x1AFFB800;         // GOLD_PRIMARY10
    private static final int COLOR_GOLD_STROKE = 0x4DFFB800;       // GOLD_PRIMARY30
    private static final int COLOR_GOLD_BANNER = 0xFF1A1200;       // GOLD_BANNER_BACKGROUND
    private static final int COLOR_WHITE = 0xFFFFFFFF;             // WHITE
    private static final int COLOR_WHITE_60 = 0x99FFFFFF;          // WHITE60
    private static final int COLOR_WHITE_50 = 0x80FFFFFF;          // WHITE50
    private static final int COLOR_WHITE_20 = 0x33FFFFFF;          // WHITE20
    private static final int COLOR_WHITE_08 = 0x14FFFFFF;          // WHITE08
    private static final int COLOR_WHITE_06 = 0x0FFFFFFF;          // WHITE06
    private static final int COLOR_LIVE_BG = 0x264ADE80;
    private static final int COLOR_LIVE_TEXT = 0xFF4ADE80;
    private static final int COLOR_DANGER = 0xFFFF453A;            // RED

    private enum ToggleMode {
        LIVE("LIVE", COLOR_LIVE_BG, COLOR_LIVE_TEXT, false),
        RESTART("RESTART", COLOR_GOLD_TINT, COLOR_GOLD, true),
        PATCH_TIME("PATCH-TIME", COLOR_WHITE_08, COLOR_WHITE_50, false);

        final String label;
        final int bgColor;
        final int textColor;
        final boolean needsRestart;

        ToggleMode(String label, int bgColor, int textColor, boolean needsRestart) {
            this.label = label;
            this.bgColor = bgColor;
            this.textColor = textColor;
            this.needsRestart = needsRestart;
        }
    }

    private final Activity hostActivity;
    private final Typeface fontBold;
    private final Typeface fontSemibold;
    private final Typeface fontMedium;
    private final List<View> pauseAffectedRows = new ArrayList<>();
    private View sheetContainer;
    private View restartBanner;
    private TextView headerPausedPill;
    private float dragStartRawY;
    private boolean isDraggingSheet;

    LocketPatchesDialog(Activity activity) {
        super(activity, android.R.style.Theme_Translucent_NoTitleBar);
        this.hostActivity = activity;
        this.fontBold = loadAssetFont("fonts/ProximaSoftBold.otf", Typeface.DEFAULT_BOLD);
        this.fontSemibold = loadAssetFont("fonts/ProximaSoftSemibold.otf", Typeface.DEFAULT_BOLD);
        this.fontMedium = loadAssetFont("fonts/ProximaSoftMedium.otf", Typeface.DEFAULT);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        buildUi();
    }

    @Override
    protected void onStart() {
        super.onStart();
        Window window = getWindow();
        if (window != null) {
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(COLOR_BACKDROP));
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                WindowManager.LayoutParams lp = window.getAttributes();
                lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                window.setAttributes(lp);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.setDecorFitsSystemWindows(false);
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
            sheetContainer.setTranslationY(dp(64));
            sheetContainer.setAlpha(0f);
            sheetContainer.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(220L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    @SuppressWarnings("deprecation")
    private static void applyLegacySystemBarColors(Window window) {
        window.setStatusBarColor(0x00000000);
        window.setNavigationBarColor(COLOR_SHEET_BG);
    }

    @SuppressWarnings("deprecation")
    private static int legacyTopInset(WindowInsets insets) {
        return insets.getSystemWindowInsetTop();
    }

    @SuppressWarnings("deprecation")
    private static int legacyBottomInset(WindowInsets insets) {
        return insets.getSystemWindowInsetBottom();
    }

    private void buildUi() {
        FrameLayout backdrop = new FrameLayout(hostActivity);
        backdrop.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setOnClickListener(v -> dismiss());

        LinearLayout sheet = new LinearLayout(hostActivity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setBackground(buildSheetBackground());
        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        sheetLp.topMargin = dp(48);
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
            lp.topMargin = topInset + dp(28);
            sheet.setLayoutParams(lp);
            sheet.setPadding(0, 0, 0, bottomInset);
            return insets;
        });

        LinearLayout dragHandle = new LinearLayout(hostActivity);
        dragHandle.setOrientation(LinearLayout.VERTICAL);
        dragHandle.addView(buildGrabber());
        dragHandle.addView(buildHeader());
        attachSwipeToDismiss(dragHandle);
        sheet.addView(dragHandle);

        restartBanner = buildRestartBanner();
        restartBanner.setVisibility(LocketPatchesSettings.isPendingRestart() ? View.VISIBLE : View.GONE);
        sheet.addView(restartBanner);

        ScrollView scrollView = new ScrollView(hostActivity);
        scrollView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(hostActivity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(4), dp(16), dp(28));

        // 1. Master control
        LinearLayout masterCard = buildCard();
        addToggleRow(
                masterCard,
                "ic_settings",
                COLOR_GOLD,
                COLOR_GOLD_TINT,
                "Pause all patches",
                "Temporarily restore stock Locket behavior across toggleable patches",
                ToggleMode.RESTART,
                LocketPatchesSettings.isPaused(),
                false,
                checked -> {
                    LocketPatchesSettings.setPaused(hostActivity, checked);
                    applyPausedVisualState(checked);
                }
        );
        addSection(content, "MASTER", masterCard);

        // 2. Gold & Appearance
        LinearLayout goldCard = buildCard();
        if (LocketPatchesSettings.isUnlockGoldApplied()) {
            addToggleRow(
                    goldCard,
                    "ic_gold_heart",
                    COLOR_GOLD,
                    COLOR_GOLD_TINT,
                    "Unlock Gold",
                    "Client-side Gold features, custom icon/frame persistence & Year of the Horse icon",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isUnlockGold(),
                    true,
                    checked -> LocketPatchesSettings.setUnlockGold(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isGoldRingApplied()) {
            addToggleRow(
                    goldCard,
                    "ic_sparkle",
                    COLOR_GOLD,
                    COLOR_GOLD_TINT,
                    "Gold avatar ring",
                    "Draws Locket's gold #FFB800 ring around avatars locally (preserves custom ring colors)",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isGoldRing(),
                    true,
                    checked -> LocketPatchesSettings.setGoldRing(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isGoldBadgeApplied()) {
            addToggleRow(
                    goldCard,
                    "ic_heart",
                    COLOR_GOLD,
                    COLOR_GOLD_TINT,
                    "Gold heart badge",
                    "Shows the Gold heart badge on your own Lockets & profile only (friends stay stock)",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isGoldBadge(),
                    true,
                    checked -> LocketPatchesSettings.setGoldBadge(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isBackgroundBlurApplied()) {
            addToggleRow(
                    goldCard,
                    "ic_moon_stars",
                    COLOR_WHITE,
                    COLOR_WHITE_08,
                    "Frosted background blur",
                    "Enables frosted glass blur across navigation bars, reply bars, and sheets",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isBackgroundBlur(),
                    true,
                    checked -> LocketPatchesSettings.setBackgroundBlur(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isDisableHapticsApplied()) {
            addToggleRow(
                    goldCard,
                    "ic_flash_small",
                    COLOR_WHITE,
                    COLOR_WHITE_08,
                    "Disable haptic feedback",
                    "Turns off vibration feedback on camera, tabs, and UI buttons",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isDisableHaptics(),
                    true,
                    checked -> LocketPatchesSettings.setDisableHaptics(hostActivity, checked)
            );
        }
        if (goldCard.getChildCount() > 0) {
            addSection(content, "GOLD & APPEARANCE", goldCard);
        }

        // 3. Camera & Media
        LinearLayout cameraCard = buildCard();
        if (LocketPatchesSettings.isFastCameraApplied()) {
            addToggleRow(
                    cameraCard,
                    "ic_photo_camera",
                    COLOR_GOLD,
                    COLOR_GOLD_TINT,
                    "Faster camera shutter",
                    "Uses quick preview snapshot on Android 14+ (trades HDR/low-light quality for speed)",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isFastCamera(),
                    true,
                    checked -> LocketPatchesSettings.setFastCamera(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isRemoveWatermarksApplied()) {
            addToggleRow(
                    cameraCard,
                    "ic_locket_watermark",
                    COLOR_WHITE,
                    COLOR_WHITE_08,
                    "Remove share watermarks",
                    "Strips Locket overlays when sharing images — takes effect immediately",
                    ToggleMode.LIVE,
                    LocketPatchesSettings.isRemoveWatermarks(),
                    true,
                    checked -> LocketPatchesSettings.setRemoveWatermarks(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isVideoUploadApplied()) {
            addToggleRow(
                    cameraCard,
                    "ic_videocam",
                    COLOR_WHITE_60,
                    COLOR_WHITE_08,
                    "Upload videos from camera roll",
                    "Gallery video picker — size limit configured at patch time",
                    ToggleMode.PATCH_TIME,
                    true,
                    false,
                    null
            );
        }
        if (LocketPatchesSettings.isDefaultBackCameraApplied()) {
            addToggleRow(
                    cameraCard,
                    "ic_camera_flip",
                    COLOR_WHITE_60,
                    COLOR_WHITE_08,
                    "Default back camera",
                    "Starts main camera on the rear lens — baked at patch time",
                    ToggleMode.PATCH_TIME,
                    true,
                    false,
                    null
            );
        }
        if (cameraCard.getChildCount() > 0) {
            addSection(content, "CAMERA & MEDIA", cameraCard);
        }

        // 4. Feed & Privacy
        LinearLayout privacyCard = buildCard();
        if (LocketPatchesSettings.isGhostModeApplied()) {
            addToggleRow(
                    privacyCard,
                    "ic_eye_slash",
                    COLOR_GOLD,
                    COLOR_GOLD_TINT,
                    "Ghost mode",
                    "Prevents Locket from marking viewed History moments as seen",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isGhostMode(),
                    true,
                    checked -> LocketPatchesSettings.setGhostMode(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isRemoveAdsApplied()) {
            addToggleRow(
                    privacyCard,
                    "ic_block",
                    COLOR_WHITE,
                    COLOR_WHITE_08,
                    "Remove ads",
                    "Disables History feed ads, ad reporting, eligibility gates, and Nimbus SDK startup",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isRemoveAds(),
                    true,
                    checked -> LocketPatchesSettings.setRemoveAds(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isHideUpsellsApplied()) {
            addToggleRow(
                    privacyCard,
                    "ic_sparkle",
                    COLOR_WHITE,
                    COLOR_WHITE_08,
                    "Hide upgrade & invite prompts",
                    "Hides Gold subscribe buttons, discovery popups, upsells, and referral prompts",
                    ToggleMode.RESTART,
                    LocketPatchesSettings.isHideUpsells(),
                    true,
                    checked -> LocketPatchesSettings.setHideUpsells(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isBypassUpdatesApplied()) {
            addToggleRow(
                    privacyCard,
                    "ic_shield_verified",
                    COLOR_WHITE,
                    COLOR_WHITE_08,
                    "Bypass forced updates",
                    "Skips Play in-app update flows — native guard toggles live",
                    ToggleMode.LIVE,
                    LocketPatchesSettings.isBypassUpdates(),
                    true,
                    checked -> LocketPatchesSettings.setBypassUpdates(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isDisableTrackingApplied()) {
            addToggleRow(
                    privacyCard,
                    "ic_shield_locked",
                    COLOR_WHITE,
                    COLOR_WHITE_08,
                    "Disable tracking & analytics",
                    "Blocks native telemetry dispatchers live (manifest startup flags stay disabled)",
                    ToggleMode.LIVE,
                    LocketPatchesSettings.isDisableTracking(),
                    true,
                    checked -> LocketPatchesSettings.setDisableTracking(hostActivity, checked)
            );
        }
        if (LocketPatchesSettings.isFixHistoryReactionsApplied()) {
            addToggleRow(
                    privacyCard,
                    "ic_heart",
                    COLOR_WHITE_60,
                    COLOR_WHITE_08,
                    "Fix reactions in History",
                    "Adds from_memory: true to History reactions — baked at patch time",
                    ToggleMode.PATCH_TIME,
                    true,
                    false,
                    null
            );
        }
        if (privacyCard.getChildCount() > 0) {
            addSection(content, "FEED & PRIVACY", privacyCard);
        }

        // 5. Actions
        LinearLayout actionsCard = buildCard();
        addActionRow(
                actionsCard,
                "ic_refresh",
                COLOR_GOLD,
                COLOR_GOLD_TINT,
                "Restart Locket",
                "Apply pending JS toggle changes immediately",
                COLOR_GOLD,
                this::restartApp
        );
        addActionRow(
                actionsCard,
                "ic_nav_share",
                COLOR_WHITE,
                COLOR_WHITE_08,
                "Export log",
                "Save & share diagnostic log, toggle states, crash history, and recent logcat",
                COLOR_WHITE,
                () -> LocketPatchesLogger.exportLog(hostActivity)
        );
        addActionRow(
                actionsCard,
                "ic_copy",
                COLOR_WHITE,
                COLOR_WHITE_08,
                "Copy debug info",
                "Copy Locket version, patch version, and toggle states for issue reports",
                COLOR_WHITE,
                this::copyDebugInfo
        );
        addActionRow(
                actionsCard,
                "ic_close_v2",
                COLOR_DANGER,
                0x1AFF453A,
                "Reset to defaults",
                "Restore all switches back to their default state",
                COLOR_DANGER,
                () -> {
                    LocketPatchesSettings.resetToDefaults(hostActivity);
                    dismiss();
                    LocketPatchesEntry.show(hostActivity);
                }
        );
        addSection(content, "ACTIONS", actionsCard);

        applyPausedVisualState(LocketPatchesSettings.isPaused());

        TextView legend = new TextView(hostActivity);
        legend.setText("LIVE = instant  •  RESTART = tap Restart  •  PATCH-TIME = baked into APK");
        legend.setTextColor(COLOR_WHITE_50);
        legend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        legend.setTypeface(fontMedium);
        legend.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams legendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        legendLp.topMargin = dp(18);
        legend.setLayoutParams(legendLp);
        content.addView(legend);

        TextView footer = new TextView(hostActivity);
        footer.setText(
                "Locket Patches v" + BuildConfig.BUNDLE_VERSION
                        + "  •  Locket " + LocketPatchesSettings.getLocketVersion(hostActivity)
                        + "  •  " + LocketPatchesSettings.getAppliedPatchCount() + " patches"
        );
        footer.setTextColor(COLOR_WHITE_50);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.setTypeface(fontSemibold);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLp.topMargin = dp(6);
        footer.setLayoutParams(footerLp);
        content.addView(footer);

        scrollView.addView(content);
        sheet.addView(scrollView);
        backdrop.addView(sheet);
        setContentView(backdrop);
    }

    private void attachSwipeToDismiss(View handle) {
        final int dismissThreshold = dp(110);
        handle.setOnTouchListener((v, event) -> {
            if (sheetContainer == null) {
                return false;
            }
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    dragStartRawY = event.getRawY();
                    isDraggingSheet = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dy = event.getRawY() - dragStartRawY;
                    if (dy > dp(6)) {
                        isDraggingSheet = true;
                    }
                    if (isDraggingSheet) {
                        sheetContainer.setTranslationY(Math.max(0f, dy));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    if (!isDraggingSheet) {
                        return false;
                    }
                    float dy = Math.max(0f, event.getRawY() - dragStartRawY);
                    isDraggingSheet = false;
                    if (dy >= dismissThreshold) {
                        sheetContainer.animate()
                                .translationY(sheetContainer.getHeight())
                                .alpha(0f)
                                .setDuration(180L)
                                .setInterpolator(new DecelerateInterpolator())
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
                }
                default:
                    return false;
            }
        });
    }

    private void applyPausedVisualState(boolean paused) {
        if (headerPausedPill != null) {
            headerPausedPill.setVisibility(paused ? View.VISIBLE : View.GONE);
        }
        float targetAlpha = paused ? 0.45f : 1.0f;
        for (View row : pauseAffectedRows) {
            row.setAlpha(targetAlpha);
        }
    }

    private GradientDrawable buildSheetBackground() {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_SHEET_BG);
        float r = dp(28);
        bg.setCornerRadii(new float[]{r, r, r, r, 0f, 0f, 0f, 0f});
        bg.setStroke(dp(1), COLOR_WHITE_08);
        return bg;
    }

    private View buildGrabber() {
        FrameLayout wrapper = new FrameLayout(hostActivity);
        wrapper.setPadding(0, dp(10), 0, dp(4));
        View pill = new View(hostActivity);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_WHITE_20);
        bg.setCornerRadius(dp(3));
        pill.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(38), dp(5));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        pill.setLayoutParams(lp);
        wrapper.addView(pill);
        return wrapper;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(hostActivity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(10), dp(16), dp(14));

        View logoBadge = buildIconBadge("ic_locket_logomark", COLOR_GOLD, COLOR_GOLD_TINT, dp(34), dp(19));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(34), dp(34));
        logoLp.rightMargin = dp(12);
        logoBadge.setLayoutParams(logoLp);
        header.addView(logoBadge);

        TextView title = new TextView(hostActivity);
        title.setText("Locket Patches");
        title.setTextColor(COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        title.setTypeface(fontBold);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        headerPausedPill = buildPill("PAUSED", COLOR_GOLD_TINT, COLOR_GOLD);
        LinearLayout.LayoutParams pausedLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pausedLp.rightMargin = dp(10);
        headerPausedPill.setLayoutParams(pausedLp);
        headerPausedPill.setVisibility(LocketPatchesSettings.isPaused() ? View.VISIBLE : View.GONE);
        header.addView(headerPausedPill);

        View closeBtn = buildIconBadge("ic_close_v2", COLOR_WHITE, COLOR_WHITE_08, dp(34), dp(16));
        closeBtn.setOnClickListener(v -> dismiss());
        header.addView(closeBtn);

        return header;
    }

    private View buildRestartBanner() {
        LinearLayout banner = new LinearLayout(hostActivity);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_GOLD_BANNER);
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), COLOR_GOLD_STROKE);
        banner.setBackground(bg);
        banner.setPadding(dp(14), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(16);
        lp.rightMargin = dp(16);
        lp.bottomMargin = dp(8);
        banner.setLayoutParams(lp);

        TextView label = new TextView(hostActivity);
        label.setText("Restart Locket to apply changes");
        label.setTextColor(COLOR_GOLD_LIGHT);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setTypeface(fontSemibold);
        label.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        banner.addView(label);

        TextView btn = new TextView(hostActivity);
        btn.setText("Restart");
        btn.setTextColor(COLOR_SHEET_BG);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(fontBold);
        btn.setPadding(dp(16), dp(7), dp(16), dp(7));
        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{COLOR_GOLD_LIGHT, COLOR_GOLD}
        );
        btnBg.setCornerRadius(dp(18));
        btn.setBackground(btnBg);
        btn.setOnClickListener(v -> restartApp());
        banner.addView(btn);

        return banner;
    }

    private LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(hostActivity);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(COLOR_CARD_BG);
        bg.setCornerRadius(dp(20));
        bg.setStroke(dp(1), COLOR_WHITE_06);
        card.setBackground(bg);
        return card;
    }

    private Drawable buildRowRipple() {
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(0xFFFFFFFF);
        mask.setCornerRadius(dp(16));
        return new RippleDrawable(ColorStateList.valueOf(COLOR_WHITE_08), null, mask);
    }

    private void addSection(LinearLayout parent, String titleText, LinearLayout card) {
        TextView label = new TextView(hostActivity);
        label.setText(titleText);
        label.setTextColor(COLOR_WHITE_50);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setTypeface(fontBold);
        label.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(16);
        lp.bottomMargin = dp(8);
        lp.leftMargin = dp(8);
        label.setLayoutParams(lp);
        parent.addView(label);
        parent.addView(card);
    }

    private void addDivider(LinearLayout card) {
        if (card.getChildCount() == 0) {
            return;
        }
        View divider = new View(hostActivity);
        divider.setBackgroundColor(COLOR_WHITE_08);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(64);
        lp.rightMargin = dp(16);
        divider.setLayoutParams(lp);
        card.addView(divider);
    }

    private View buildIconBadge(String drawableName, int tintColor, int bgColor, int containerSize, int iconSize) {
        FrameLayout badge = new FrameLayout(hostActivity);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(bgColor);
        badge.setBackground(circle);
        badge.setLayoutParams(new LinearLayout.LayoutParams(containerSize, containerSize));

        Drawable drawable = loadLocketDrawable(drawableName);
        if (drawable != null) {
            ImageView iv = new ImageView(hostActivity);
            Drawable mutated = drawable.mutate();
            mutated.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
            iv.setImageDrawable(mutated);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(iconSize, iconSize);
            ivLp.gravity = Gravity.CENTER;
            iv.setLayoutParams(ivLp);
            badge.addView(iv);
        } else {
            View dot = new View(hostActivity);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(tintColor);
            dot.setBackground(dotBg);
            FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dp(8), dp(8));
            dotLp.gravity = Gravity.CENTER;
            dot.setLayoutParams(dotLp);
            badge.addView(dot);
        }
        return badge;
    }

    private TextView buildPill(String text, int bgColor, int textColor) {
        TextView pill = new TextView(hostActivity);
        pill.setText(text);
        pill.setTextColor(textColor);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
        pill.setTypeface(fontBold);
        pill.setLetterSpacing(0.05f);
        pill.setPadding(dp(7), dp(2), dp(7), dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(dp(8));
        pill.setBackground(bg);
        return pill;
    }

    private TextView buildModePill(ToggleMode mode) {
        TextView pill = buildPill(mode.label, mode.bgColor, mode.textColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(8);
        pill.setLayoutParams(lp);
        return pill;
    }

    private interface ToggleListener {
        void onChanged(boolean checked);
    }

    private void addToggleRow(
            LinearLayout card,
            String iconName,
            int iconTint,
            int iconBg,
            String titleText,
            String subtitleText,
            ToggleMode mode,
            boolean initialChecked,
            boolean affectedByPause,
            ToggleListener listener
    ) {
        addDivider(card);

        LinearLayout row = new LinearLayout(hostActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(13), dp(14), dp(13));
        if (listener != null) {
            row.setBackground(buildRowRipple());
        }

        View badge = buildIconBadge(iconName, iconTint, iconBg, dp(36), dp(18));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        badgeLp.rightMargin = dp(14);
        badge.setLayoutParams(badgeLp);
        row.addView(badge);

        LinearLayout textCol = new LinearLayout(hostActivity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, dp(10), 0);

        LinearLayout titleRow = new LinearLayout(hostActivity);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(hostActivity);
        title.setText(titleText);
        title.setTextColor(listener == null ? COLOR_WHITE_60 : COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(fontSemibold);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);
        titleRow.addView(buildModePill(mode));
        textCol.addView(titleRow);

        TextView subtitle = new TextView(hostActivity);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(COLOR_WHITE_60);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setTypeface(fontMedium);
        subtitle.setPadding(0, dp(3), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);

        LocketToggleView toggle = new LocketToggleView(hostActivity, initialChecked);
        if (listener == null) {
            toggle.setEnabled(false);
            toggle.setAlpha(0.45f);
        } else {
            toggle.setOnToggleListener(isChecked -> {
                listener.onChanged(isChecked);
                if (mode.needsRestart) {
                    LocketPatchesSettings.markPendingRestart();
                    if (restartBanner != null) {
                        restartBanner.setVisibility(View.VISIBLE);
                    }
                }
            });
            row.setOnClickListener(v -> toggle.toggle());
        }
        row.addView(toggle);
        if (affectedByPause) {
            pauseAffectedRows.add(row);
        }
        card.addView(row);
    }

    private void addActionRow(
            LinearLayout card,
            String iconName,
            int iconTint,
            int iconBg,
            String titleText,
            String subtitleText,
            int titleColor,
            Runnable action
    ) {
        addDivider(card);

        LinearLayout row = new LinearLayout(hostActivity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(13), dp(14), dp(13));
        row.setBackground(buildRowRipple());
        row.setOnClickListener(v -> action.run());

        View badge = buildIconBadge(iconName, iconTint, iconBg, dp(36), dp(18));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        badgeLp.rightMargin = dp(14);
        badge.setLayoutParams(badgeLp);
        row.addView(badge);

        LinearLayout textCol = new LinearLayout(hostActivity);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(hostActivity);
        title.setText(titleText);
        title.setTextColor(titleColor);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(fontSemibold);
        textCol.addView(title);

        TextView subtitle = new TextView(hostActivity);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(COLOR_WHITE_60);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setTypeface(fontMedium);
        subtitle.setPadding(0, dp(2), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);
        card.addView(row);
    }

    private void copyDebugInfo() {
        try {
            ClipboardManager clipboard = (ClipboardManager) hostActivity
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(
                        "Locket Patches Debug Info",
                        LocketPatchesSettings.buildDebugSummary(hostActivity)
                ));
                Toast.makeText(hostActivity, "Copied debug info", Toast.LENGTH_SHORT).show();
            }
        } catch (RuntimeException ignored) {
            // Clipboard unavailable in restricted context.
        }
    }

    private Typeface loadAssetFont(String assetPath, Typeface fallback) {
        try {
            return Typeface.createFromAsset(hostActivity.getAssets(), assetPath);
        } catch (RuntimeException ignored) {
            return fallback;
        }
    }

    private Drawable loadLocketDrawable(String name) {
        try {
            int resId = hostActivity.getResources().getIdentifier(
                    name, "drawable", hostActivity.getPackageName());
            if (resId == 0) {
                return null;
            }
            return hostActivity.getDrawable(resId);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private void restartApp() {
        LocketPatchesLogger.info("Dialog", "User triggered Restart Locket");
        LocketPatchesSettings.clearPendingRestart();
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
