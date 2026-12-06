// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesDialog.java
// Java / Android API 26+ / Data-driven Locket-native bottom-sheet Settings GUI

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.PorterDuff;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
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
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bottom-sheet modal styled after Locket's {@code AccountManagementSheet}, rendering toggle
 * sections directly from {@link LocketPatchFeature} via {@link LocketTheme} and
 * {@link LocketSheetComponents}.
 */
final class LocketPatchesDialog extends Dialog {

    static final String GITHUB_REPO_URL = "https://github.com/RyuuseiAkira/locket-patches";
    static final String GITHUB_REPO_LABEL = "RyuuseiAkira/locket-patches";
    static final String DISCORD_USERNAME = "_4k1ra1310";
    static final String DISCORD_APP_URI = "discord://-/channels/@me";
    static final String KAZEXOR_REPO_URL = "https://github.com/k4z3x0r/kazexor-patches";
    static final String KAZEXOR_REPO_LABEL = "k4z3x0r/kazexor-patches";
    static final String TOIDICAKHIA_REPO_URL = "https://github.com/toidicakhia/morphe-app-patches";
    static final String TOIDICAKHIA_REPO_LABEL = "toidicakhia/morphe-app-patches";

    private interface RowGate {
        boolean isAllowed();
    }

    private static final class SearchEntry {
        final View rowView;
        final LocketSheetComponents.OptionGroupViews optionGroup;
        final String primaryText;
        final String subOptionsText;
        final RowGate gate;

        SearchEntry(
                View rowView,
                LocketSheetComponents.OptionGroupViews optionGroup,
                String primaryText,
                String subOptionsText,
                RowGate gate
        ) {
            this.rowView = rowView;
            this.optionGroup = optionGroup;
            this.primaryText = primaryText;
            this.subOptionsText = subOptionsText;
            this.gate = gate;
        }
    }

    private static final class SearchSection {
        final TextView headerView;
        final LinearLayout card;

        SearchSection(TextView headerView, LinearLayout card) {
            this.headerView = headerView;
            this.card = card;
        }
    }

    private final Activity hostActivity;
    private final LocketTheme theme;
    private final LocketSheetComponents ui;
    private final List<View> pauseAffectedRows = new ArrayList<>();
    private final Map<LocketPatchFeature, LocketSheetComponents.OptionGroupViews> featureOptionGroups =
            new EnumMap<>(LocketPatchFeature.class);
    private final List<SearchEntry> searchEntries = new ArrayList<>();
    private final List<SearchSection> searchSections = new ArrayList<>();

    private View sheetContainer;
    private View restartBanner;
    private ScrollView contentScrollView;
    private EditText searchInput;
    private View searchClearBtn;
    private View emptySearchView;
    private TextView legendView;
    private TextView headerPausedPill;
    private TextView logModeChip;
    private TextView rcExplorerSubtitle;
    private TextView clearUnsentSubtitle;
    private TextView friendMuteSubtitle;
    private TextView bulkSaveSubtitle;
    private TextView chatExportSubtitle;
    private TextView appIconStudioSubtitle;
    private TextView vipAutoSaveSubtitle;
    private TextView spooferStudioSubtitle;
    private TextView customCaptionsSubtitle;
    private TextView exportLogSubtitle;
    private View exportLogRow;
    private TextView clearLogsSubtitle;
    private float dragStartRawY;
    private boolean isDraggingSheet;

    LocketPatchesDialog(Activity activity) {
        super(activity, android.R.style.Theme_Translucent_NoTitleBar);
        this.hostActivity = activity;
        this.theme = new LocketTheme(activity);
        this.ui = new LocketSheetComponents(theme);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        buildUi();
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
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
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
            sheetContainer.setTranslationY(theme.dp(64));
            sheetContainer.setAlpha(0f);
            sheetContainer.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(220L)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            if (friendMuteSubtitle != null) {
                friendMuteSubtitle.setText(buildFriendMuteSubtitle());
            }
            if (bulkSaveSubtitle != null) {
                bulkSaveSubtitle.setText(buildBulkSaveSubtitle());
            }
            if (appIconStudioSubtitle != null) {
                appIconStudioSubtitle.setText(buildAppIconStudioSubtitle());
            }
            if (vipAutoSaveSubtitle != null) {
                vipAutoSaveSubtitle.setText(buildVipAutoSaveSubtitle());
            }
            if (spooferStudioSubtitle != null) {
                spooferStudioSubtitle.setText(buildSpooferStudioSubtitle());
                LocketSheetComponents.OptionGroupViews spoofGroup =
                        featureOptionGroups.get(LocketPatchFeature.WEATHER_LOCATION_SPOOFER);
                if (spoofGroup != null) {
                    spoofGroup.refreshSummary(
                            LocketPatchesSettings.formatFeatureOptionsSummary(LocketPatchFeature.WEATHER_LOCATION_SPOOFER));
                }
            }
            if (customCaptionsSubtitle != null) {
                customCaptionsSubtitle.setText(buildCustomCaptionsSubtitle());
            }
            if (restartBanner != null && LocketPatchesSettings.isPendingRestart()) {
                restartBanner.setVisibility(View.VISIBLE);
            }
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

    private void buildUi() {
        String preservedQuery = (searchInput != null && searchInput.getText() != null)
                ? searchInput.getText().toString()
                : "";
        pauseAffectedRows.clear();
        featureOptionGroups.clear();
        searchEntries.clear();
        searchSections.clear();
        rcExplorerSubtitle = null;
        clearUnsentSubtitle = null;
        friendMuteSubtitle = null;
        bulkSaveSubtitle = null;
        chatExportSubtitle = null;
        appIconStudioSubtitle = null;
        vipAutoSaveSubtitle = null;
        spooferStudioSubtitle = null;
        customCaptionsSubtitle = null;
        exportLogSubtitle = null;
        exportLogRow = null;
        clearLogsSubtitle = null;

        FrameLayout backdrop = new FrameLayout(hostActivity);
        backdrop.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setOnClickListener(v -> dismiss());

        LinearLayout sheet = new LinearLayout(hostActivity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setFocusable(true);
        sheet.setFocusableInTouchMode(true);
        sheet.setBackground(theme.buildSheetBackground());
        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        sheetLp.topMargin = theme.dp(48);
        sheet.setLayoutParams(sheetLp);
        this.sheetContainer = sheet;

        backdrop.setOnApplyWindowInsetsListener((v, insets) -> {
            int topInset;
            int bottomInset;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                android.graphics.Insets sys = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                topInset = sys.top;
                bottomInset = sys.bottom;
            } else {
                topInset = legacyTopInset(insets);
                bottomInset = legacyBottomInset(insets);
            }
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
            lp.topMargin = topInset + theme.dp(28);
            sheet.setLayoutParams(lp);
            sheet.setPadding(0, 0, 0, bottomInset);
            return insets;
        });

        LinearLayout dragHandle = new LinearLayout(hostActivity);
        dragHandle.setOrientation(LinearLayout.VERTICAL);
        dragHandle.addView(ui.buildGrabber());
        dragHandle.addView(buildHeader());
        attachSwipeToDismiss(dragHandle);
        sheet.addView(dragHandle);

        sheet.addView(buildSearchBar());

        restartBanner = buildRestartBanner();
        restartBanner.setVisibility(LocketPatchesSettings.isPendingRestart() ? View.VISIBLE : View.GONE);
        sheet.addView(restartBanner);

        ScrollView scrollView = new ScrollView(hostActivity);
        scrollView.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        scrollView.setFillViewport(true);
        scrollView.setVerticalScrollBarEnabled(false);
        this.contentScrollView = scrollView;

        LinearLayout content = new LinearLayout(hostActivity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(theme.dp(16), theme.dp(4), theme.dp(16), theme.dp(28));

        // 1. Master control
        LinearLayout masterCard = ui.buildCard();
        final View[] pauseRowRef = new View[1];
        View pauseRow = ui.addToggleRow(
                masterCard,
                "ic_settings",
                LocketTheme.COLOR_GOLD,
                LocketTheme.COLOR_GOLD_TINT,
                LocketI18n.t("Pause all patches", "Tạm dừng tất cả bản vá"),
                LocketI18n.t(
                        "Temporarily restore stock Locket behavior across toggleable patches",
                        "Tạm khôi phục hành vi Locket gốc cho mọi bản vá có thể bật/tắt"
                ),
                LocketPatchFeature.ToggleMode.RESTART,
                LocketPatchesSettings.isPaused(),
                checked -> {
                    if (checked && LocketAppLock.isActionAuthRequired(hostActivity)) {
                        LocketToggleView toggle = findToggleView(pauseRowRef[0]);
                        if (toggle != null) {
                            toggle.setChecked(false, false);
                        }
                        LocketAppLock.authenticateAction(
                                hostActivity,
                                LocketI18n.t("Pause all patches", "Tạm dừng tất cả bản vá"),
                                () -> {
                                    if (toggle != null) {
                                        toggle.setChecked(true, true);
                                    }
                                    LocketPatchesSettings.setPaused(hostActivity, true);
                                    applyPausedVisualState(true);
                                    showRestartBanner();
                                }
                        );
                        return;
                    }
                    LocketPatchesSettings.setPaused(hostActivity, checked);
                    applyPausedVisualState(checked);
                    showRestartBanner();
                },
                null
        );
        pauseRowRef[0] = pauseRow;
        registerSearchEntry(
                pauseRow,
                null,
                "master pause all patches stock restore restart tam dung tat ca ban va khoi phuc goc",
                ""
        );
        if (LocketPatchesSettings.hasAnyViewfinderIconFeatureApplied()) {
            View vfRow = ui.addToggleRow(
                    masterCard,
                    "ic_photo_camera",
                    LocketTheme.COLOR_WHITE,
                    LocketTheme.COLOR_WHITE_08,
                    LocketI18n.t("Viewfinder icons", "Biểu tượng trên khung ngắm"),
                    LocketI18n.t(
                            "Show overlay buttons on the camera viewfinder (grid, timer, mic, EV, filter, brightness)",
                            "Hiển thị các nút nhanh trên khung ngắm camera (lưới, hẹn giờ, mic, EV, bộ lọc, độ sáng)"
                    ),
                    LocketPatchFeature.ToggleMode.LIVE,
                    LocketPatchesSettings.isViewfinderIconsVisible(),
                    checked -> LocketPatchesSettings.setViewfinderIconsVisible(hostActivity, checked),
                    null
            );
            pauseAffectedRows.add(vfRow);
            registerSearchEntry(
                    vfRow,
                    null,
                    "master viewfinder icons overlay buttons camera grid timer mic microphone ev exposure filter brightness live bieu tuong khung ngam luoi hen gio bo loc",
                    ""
            );
        }
        registerSearchSection(ui.addSection(content, LocketI18n.t("MASTER", "ĐIỀU KHIỂN CHÍNH"), masterCard), masterCard);

        // 2. Data-driven feature sections from LocketPatchFeature registry
        final LocketPatchFeature friendMuteAnchor =
                LocketPatchesSettings.isApplied(LocketPatchFeature.LOCAL_FRIEND_MUTE)
                        ? LocketPatchFeature.LOCAL_FRIEND_MUTE
                        : (LocketPatchesSettings.isApplied(LocketPatchFeature.FRIEND_NOTIF_MUTE)
                        ? LocketPatchFeature.FRIEND_NOTIF_MUTE
                        : null);
        for (LocketPatchFeature.Section section : LocketPatchFeature.Section.values()) {
            LinearLayout card = ui.buildCard();
            for (LocketPatchFeature feature : LocketPatchFeature.values()) {
                if (feature.section != section || !LocketPatchesSettings.isApplied(feature)) {
                    continue;
                }
                int iconTint;
                int iconBg;
                if (!feature.isToggleable()) {
                    iconTint = LocketTheme.COLOR_WHITE_60;
                    iconBg = LocketTheme.COLOR_WHITE_08;
                } else if (feature.goldAccent) {
                    iconTint = LocketTheme.COLOR_GOLD;
                    iconBg = LocketTheme.COLOR_GOLD_TINT;
                } else {
                    iconTint = LocketTheme.COLOR_WHITE;
                    iconBg = LocketTheme.COLOR_WHITE_08;
                }

                final LocketPatchFeature currentFeature = feature;
                final View[] featureRowRef = new View[1];
                LocketSheetComponents.ToggleListener listener = feature.isToggleable()
                        ? checked -> {
                            if (currentFeature == LocketPatchFeature.APP_CHAT_LOCK
                                    && !checked
                                    && LocketAppLock.isActionAuthRequired(hostActivity)) {
                                LocketToggleView toggle = findToggleView(featureRowRef[0]);
                                if (toggle != null) {
                                    toggle.setChecked(true, false);
                                }
                                LocketAppLock.authenticateAction(
                                        hostActivity,
                                        "Disable App & chat lock",
                                        () -> {
                                            if (toggle != null) {
                                                toggle.setChecked(false, true);
                                            }
                                            LocketPatchesSettings.setEnabled(hostActivity, currentFeature, false);
                                            updateFeatureOptionRowStates(currentFeature);
                                        }
                                );
                                return;
                            }
                            LocketPatchesSettings.setEnabled(hostActivity, currentFeature, checked);
                            updateFeatureOptionRowStates(currentFeature);
                            if (currentFeature == LocketPatchFeature.MICROPHONE_AUDIO && checked) {
                                LocketMicrophone.requestIfNeeded(hostActivity);
                            }
                            if (currentFeature == LocketPatchFeature.LOCAL_FRIEND_MUTE
                                    || currentFeature == LocketPatchFeature.FRIEND_NOTIF_MUTE
                                    || currentFeature == LocketPatchFeature.BULK_SAVE_MOMENTS
                                    || currentFeature == LocketPatchFeature.CHAT_EXPORT
                                    || currentFeature == LocketPatchFeature.APP_ICON_STUDIO
                                    || currentFeature == LocketPatchFeature.LOCKET_WRAPPED_STATS
                                    || currentFeature == LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS
                                    || currentFeature == LocketPatchFeature.WEATHER_LOCATION_SPOOFER
                                    || currentFeature == LocketPatchFeature.PRO_CAMERA_STUDIO
                                    || currentFeature == LocketPatchFeature.VIETNAMESE_CAPTION_PRESETS) {
                                refreshConditionalActionRows();
                            }
                            if (currentFeature == LocketPatchFeature.APP_CHAT_LOCK
                                    && checked
                                    && !LocketAppLock.isDeviceSecure(hostActivity)) {
                                Toast.makeText(
                                        hostActivity,
                                        LocketI18n.t(
                                                "No device screen lock set — App & chat lock stays bypassed until you add a PIN or biometric",
                                                "Chưa cài khóa màn hình — Khóa ứng dụng & chat sẽ tạm bỏ qua cho đến khi bạn thêm mã PIN hoặc sinh trắc học"
                                        ),
                                        Toast.LENGTH_LONG
                                ).show();
                            } else if (currentFeature == LocketPatchFeature.SELFIE_SCREEN_FLASH
                                    && LocketPatchesSettings.isPendingRestart()) {
                                showRestartBanner();
                            }
                        }
                        : null;

                String featTitle = LocketI18n.featureTitle(feature);
                String featSubtitle = LocketI18n.featureSubtitle(feature);
                View row = ui.addToggleRow(
                        card,
                        feature.iconDrawable,
                        iconTint,
                        iconBg,
                        featTitle,
                        featSubtitle,
                        feature.mode,
                        LocketPatchesSettings.isEnabled(feature),
                        listener,
                        this::showRestartBanner
                );
                featureRowRef[0] = row;
                if (feature.isToggleable()) {
                    pauseAffectedRows.add(row);
                }

                LocketSheetComponents.OptionGroupViews group = null;
                StringBuilder optionKeywords = new StringBuilder();
                List<LocketPatchOption> options = LocketPatchOption.forFeature(feature);
                if (!options.isEmpty()) {
                    // Tighten parent bottom padding so the nested summary strip groups cleanly with its owner.
                    row.setPadding(theme.dp(14), theme.dp(13), theme.dp(14), theme.dp(8));

                    final LocketSheetComponents.OptionGroupViews createdGroup = ui.addCollapsibleOptionGroup(
                            card,
                            LocketPatchesSettings.formatFeatureOptionsSummary(currentFeature)
                    );
                    group = createdGroup;
                    for (final LocketPatchOption option : options) {
                        String optTitle = LocketI18n.optionTitle(option);
                        String optSubtitle = LocketI18n.optionSubtitle(option);
                        String viOptTitle = LocketI18n.vietnameseOptionTitle(option);
                        String viOptSubtitle = LocketI18n.vietnameseOptionSubtitle(option);
                        optionKeywords.append(' ').append(option.title)
                                .append(' ').append(option.subtitle)
                                .append(' ').append(optTitle)
                                .append(' ').append(optSubtitle);
                        if (viOptTitle != null) {
                            optionKeywords.append(' ').append(viOptTitle);
                        }
                        if (viOptSubtitle != null) {
                            optionKeywords.append(' ').append(viOptSubtitle);
                        }
                        for (LocketPatchOption.Preset p : option.presets) {
                            optionKeywords.append(' ').append(p.label).append(' ').append(p.value);
                        }
                        Runnable restartHook = option.isLive() ? null : this::showRestartBanner;
                        if (option.type == LocketPatchOption.Type.BOOL) {
                            ui.addOptionToggleRow(
                                    createdGroup.trayContainer,
                                    optTitle,
                                    optSubtitle,
                                    LocketPatchesSettings.getOptionBoolean(option),
                                    checked -> {
                                        LocketPatchesSettings.setOptionBoolean(hostActivity, option, checked);
                                        createdGroup.refreshSummary(LocketPatchesSettings.formatFeatureOptionsSummary(currentFeature));
                                    },
                                    restartHook
                            );
                        } else {
                            final TextView[] chipRef = new TextView[1];
                            boolean isEmoji = option.type == LocketPatchOption.Type.EMOJI_TEXT;
                            TextView chip = ui.addOptionValueRow(
                                    createdGroup.trayContainer,
                                    optTitle,
                                    LocketPatchesSettings.formatOptionValue(option),
                                    isEmoji,
                                    () -> new LocketOptionPickerDialog(
                                            hostActivity,
                                            theme,
                                            option,
                                            () -> {
                                                if (chipRef[0] != null) {
                                                    chipRef[0].setText(LocketPatchesSettings.formatOptionValue(option));
                                                }
                                                createdGroup.refreshSummary(LocketPatchesSettings.formatFeatureOptionsSummary(currentFeature));
                                                if (currentFeature == LocketPatchFeature.ANTI_UNSEND && clearUnsentSubtitle != null) {
                                                    clearUnsentSubtitle.setText(buildClearUnsentSubtitle());
                                                }
                                                if (restartHook != null) {
                                                    restartHook.run();
                                                }
                                            }
                                    ).show()
                            );
                            chipRef[0] = chip;
                        }
                    }
                    featureOptionGroups.put(currentFeature, createdGroup);
                }

                String sectionHeaderText = LocketI18n.sectionHeader(section);
                String viFeatTitle = LocketI18n.vietnameseFeatureTitle(feature);
                String viFeatSubtitle = LocketI18n.vietnameseFeatureSubtitle(feature);
                registerSearchEntry(
                        row,
                        group,
                        section.header + " " + sectionHeaderText
                                + " " + feature.title + " " + feature.subtitle
                                + " " + (viFeatTitle != null ? viFeatTitle : "")
                                + " " + (viFeatSubtitle != null ? viFeatSubtitle : "")
                                + " " + featTitle + " " + featSubtitle
                                + " " + feature.mode.label + " " + LocketI18n.toggleModeLabel(feature.mode),
                        optionKeywords.toString()
                );

                if (feature == LocketPatchFeature.ANTI_UNSEND) {
                    clearUnsentSubtitle = ui.addActionRow(
                            card,
                            "ic_delete",
                            LocketTheme.COLOR_WHITE,
                            LocketTheme.COLOR_WHITE_08,
                            "Clear saved unsent messages",
                            buildClearUnsentSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            this::confirmClearSavedUnsent
                    );
                    View clearUnsentRow = (View) clearUnsentSubtitle.getParent().getParent();
                    registerSearchEntry(
                            clearUnsentRow,
                            null,
                            section.header + " " + feature.title + " clear saved unsent messages erase disk vault",
                            ""
                    );
                }
                if (feature == friendMuteAnchor) {
                    LocketFriendMuteStore.init(hostActivity);
                    friendMuteSubtitle = ui.addActionRow(
                            card,
                            "ic_eye_slash",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            "Manage muted friends",
                            buildFriendMuteSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            this::openFriendMuteDialog
                    );
                    View friendMuteRow = (View) friendMuteSubtitle.getParent().getParent();
                    registerSearchEntry(
                            friendMuteRow,
                            null,
                            section.header + " local friend feed mute per-friend notification mute manage muted friends hide silence uid",
                            "",
                            this::isFriendMuteLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.BULK_SAVE_MOMENTS) {
                    bulkSaveSubtitle = ui.addActionRow(
                            card,
                            "ic_save",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            "Open bulk moment downloader",
                            buildBulkSaveSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            () -> LocketBulkSaveDialog.show(hostActivity)
                    );
                    View bulkSaveRow = (View) bulkSaveSubtitle.getParent().getParent();
                    registerSearchEntry(
                            bulkSaveRow,
                            null,
                            section.header + " " + feature.title + " open bulk moment downloader batch save photos videos dcim gallery",
                            "",
                            this::isBulkSaveLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.CHAT_EXPORT) {
                    chatExportSubtitle = ui.addActionRow(
                            card,
                            "ic_nav_share",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            "Export chat conversations",
                            "Select 1-on-1 DM and Group Chat threads to export as .txt or .json",
                            LocketTheme.COLOR_WHITE,
                            () -> LocketAppLock.authenticateAction(
                                    hostActivity,
                                    "Export chat conversations",
                                    () -> LocketChatExportDialog.show(hostActivity)
                            )
                    );
                    View chatExportRow = (View) chatExportSubtitle.getParent().getParent();
                    registerSearchEntry(
                            chatExportRow,
                            null,
                            section.header + " " + feature.title + " export chat conversations dm direct messages group chats txt json unsent",
                            "",
                            this::isChatExportLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.REMOTE_CONFIG_EXPLORER) {
                    rcExplorerSubtitle = ui.addActionRow(
                            card,
                            "ic_admin_panel_settings",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            "Open Remote Config explorer",
                            buildRcExplorerSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            () -> new LocketRemoteConfigDialog(
                                    hostActivity,
                                    theme,
                                    () -> {
                                        if (rcExplorerSubtitle != null) {
                                            rcExplorerSubtitle.setText(buildRcExplorerSubtitle());
                                        }
                                        showRestartBanner();
                                    }
                            ).show()
                    );
                    View rcRow = (View) rcExplorerSubtitle.getParent().getParent();
                    registerSearchEntry(
                            rcRow,
                            null,
                            section.header + " " + feature.title + " open remote config explorer firebase override keys",
                            ""
                    );
                }
                if (feature == LocketPatchFeature.APP_ICON_STUDIO) {
                    appIconStudioSubtitle = ui.addActionRow(
                            card,
                            "ic_gold_heart",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            "Open App Icon Studio (35 icons)",
                            buildAppIconStudioSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            () -> LocketAppIconDialog.show(hostActivity)
                    );
                    View iconRow = (View) appIconStudioSubtitle.getParent().getParent();
                    registerSearchEntry(
                            iconRow,
                            null,
                            section.header + " " + feature.title + " open app icon studio 35 icons launcher picker gold pastel neon waves flowers horse",
                            "",
                            this::isAppIconStudioLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.WEATHER_LOCATION_SPOOFER) {
                    spooferStudioSubtitle = ui.addActionRow(
                            card,
                            "ic_search",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            "Configure Weather & Location spoofer",
                            buildSpooferStudioSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            () -> LocketOverlaySpooferDialog.show(hostActivity)
                    );
                    View spoofRow = (View) spooferStudioSubtitle.getParent().getParent();
                    registerSearchEntry(
                            spoofRow,
                            null,
                            section.header + " " + feature.title + " configure weather location spoofer custom city place tokyo paris temperature",
                            "",
                            this::isWeatherSpooferLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS) {
                    LocketVipStore.init(hostActivity);
                    vipAutoSaveSubtitle = ui.addActionRow(
                            card,
                            "ic_sparkle",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            "Manage VIP auto-save friends",
                            buildVipAutoSaveSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            () -> LocketVipDialog.show(hostActivity)
                    );
                    View vipRow = (View) vipAutoSaveSubtitle.getParent().getParent();
                    registerSearchEntry(
                            vipRow,
                            null,
                            section.header + " " + feature.title + " manage vip auto-save friends star archive incoming moments dcim subfolder",
                            "",
                            this::isVipAutoSaveLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.PRO_CAMERA_STUDIO) {
                    TextView photoSub = ui.addActionRow(
                            card,
                            "ic_photo_library",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            LocketI18n.t("Open Photobooth Collage Studio", "Mở Studio ghép ảnh Photobooth"),
                            LocketI18n.t(
                                    "Craft 2–4 photo 1440×1440px collages saved straight to DCIM/Locket",
                                    "Ghép 2–4 ảnh vuông 1440×1440px lưu thẳng vào DCIM/Locket để đăng ngay"
                            ),
                            LocketTheme.COLOR_WHITE,
                            () -> LocketPhotoboothDialog.show(hostActivity)
                    );
                    View photoRow = (View) photoSub.getParent().getParent();
                    registerSearchEntry(
                            photoRow,
                            null,
                            section.header + " " + featTitle + " open photobooth collage studio ghep anh 2x2 4 strip polaroid leica",
                            "",
                            this::isProCameraStudioLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.VIETNAMESE_CAPTION_PRESETS) {
                    customCaptionsSubtitle = ui.addActionRow(
                            card,
                            "ic_text",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            LocketI18n.t("Manage custom caption presets", "Quản lý mẫu caption tùy chỉnh"),
                            buildCustomCaptionsSubtitle(),
                            LocketTheme.COLOR_WHITE,
                            () -> LocketCustomCaptionsDialog.show(hostActivity, () -> {
                                if (customCaptionsSubtitle != null) {
                                    customCaptionsSubtitle.setText(buildCustomCaptionsSubtitle());
                                }
                                showRestartBanner();
                            })
                    );
                    View customCapRow = (View) customCaptionsSubtitle.getParent().getParent();
                    registerSearchEntry(
                            customCapRow,
                            null,
                            section.header + " " + featTitle + " manage custom caption presets gradient emoji trend vn mau chu thich tuy chinh",
                            "",
                            this::isCustomCaptionsLauncherActive
                    );
                }
                if (feature == LocketPatchFeature.LOCKET_WRAPPED_STATS) {
                    TextView statsSub = ui.addActionRow(
                            card,
                            "ic_sparkle",
                            LocketTheme.COLOR_GOLD,
                            LocketTheme.COLOR_GOLD_TINT,
                            LocketI18n.t("Open Locket Wrapped stats", "Mở thống kê Locket Wrapped"),
                            LocketI18n.t(
                                    "View Top 10 Friends leaderboard, streak, peak hour & export 1080×1080 card",
                                    "Xem Top 10 bạn bè, chuỗi ngày, khung giờ vàng & xuất ảnh thẻ 1080×1080"
                            ),
                            LocketTheme.COLOR_WHITE,
                            () -> LocketStatsDialog.show(hostActivity)
                    );
                    View statsRow = (View) statsSub.getParent().getParent();
                    registerSearchEntry(
                            statsRow,
                            null,
                            section.header + " " + feature.title + " open locket wrapped stats analytics top friends leaderboard streak peak hour export card thong ke",
                            "",
                            this::isWrappedStatsLauncherActive
                    );
                }
            }
            if (card.getChildCount() > 0) {
                registerSearchSection(ui.addSection(content, LocketI18n.sectionHeader(section), card), card);
            }
        }

        // 3. Diagnostics
        LinearLayout diagCard = ui.buildCard();
        logModeChip = ui.addModeChoiceRow(
                diagCard,
                "ic_text",
                LocketTheme.COLOR_GOLD,
                LocketTheme.COLOR_GOLD_TINT,
                LocketI18n.t("Diagnostic logging", "Nhật ký chẩn đoán"),
                LocketI18n.t(
                        "Turn off bug logs completely or enable detailed runtime traces",
                        "Tắt hoàn toàn nhật ký lỗi hoặc bật dấu vết runtime chi tiết"
                ),
                LocketPatchFeature.ToggleMode.LIVE,
                LocketI18n.logModeLabel(LocketPatchesSettings.getLogMode()),
                () -> LocketOptionPickerDialog.forLogMode(
                        hostActivity,
                        theme,
                        this::refreshLoggingUi
                ).show()
        );
        registerSearchEntry(
                (View) logModeChip.getParent(),
                null,
                "diagnostics diagnostic logging bug logs detailed runtime traces live nhat ky chan doan loi chi tiet",
                ""
        );
        exportLogSubtitle = ui.addActionRow(
                diagCard,
                "ic_nav_share",
                LocketTheme.COLOR_WHITE,
                LocketTheme.COLOR_WHITE_08,
                LocketI18n.t("Export log", "Xuất nhật ký"),
                buildExportLogSubtitle(),
                LocketTheme.COLOR_WHITE,
                () -> LocketPatchesLogger.exportLog(hostActivity)
        );
        exportLogRow = (View) exportLogSubtitle.getParent().getParent();
        registerSearchEntry(exportLogRow, null, "diagnostics export log share crash history logcat xuat nhat ky chia se su co", "");
        clearLogsSubtitle = ui.addActionRow(
                diagCard,
                "ic_delete",
                LocketTheme.COLOR_WHITE,
                LocketTheme.COLOR_WHITE_08,
                LocketI18n.t("Clear saved logs", "Xóa nhật ký đã lưu"),
                buildClearLogsSubtitle(),
                LocketTheme.COLOR_WHITE,
                this::clearSavedLogs
        );
        registerSearchEntry(
                (View) clearLogsSubtitle.getParent().getParent(),
                null,
                "diagnostics clear saved logs erase diagnostic history xoa nhat ky da luu",
                ""
        );
        TextView copyDebugSubtitle = ui.addActionRow(
                diagCard,
                "ic_copy",
                LocketTheme.COLOR_WHITE,
                LocketTheme.COLOR_WHITE_08,
                LocketI18n.t("Copy debug info", "Sao chép thông tin gỡ lỗi"),
                LocketI18n.t(
                        "Copy Locket version, patch version, and toggle states for issue reports",
                        "Sao chép phiên bản Locket, bản vá và trạng thái nút bật để báo lỗi"
                ),
                LocketTheme.COLOR_WHITE,
                this::copyDebugInfo
        );
        registerSearchEntry(
                (View) copyDebugSubtitle.getParent().getParent(),
                null,
                "diagnostics copy debug info version toggle states issue reports sao chep thong tin go loi phien ban",
                ""
        );
        registerSearchSection(ui.addSection(content, LocketI18n.t("DIAGNOSTICS", "CHẨN ĐOÁN"), diagCard), diagCard);
        refreshLoggingUi();

        // 4. Actions
        LinearLayout actionsCard = ui.buildCard();
        TextView backupSubtitle = ui.addActionRow(
                actionsCard,
                "ic_save",
                LocketTheme.COLOR_WHITE,
                LocketTheme.COLOR_WHITE_08,
                LocketI18n.t("Backup & restore settings", "Sao lưu & khôi phục cài đặt"),
                LocketI18n.t(
                        "Export or import toggles, options, VIP & muted friends, and Remote Config overrides as JSON",
                        "Xuất hoặc nhập công tắc, tùy chọn, danh sách VIP & tắt tiếng bạn bè và Remote Config dạng JSON"
                ),
                LocketTheme.COLOR_WHITE,
                () -> {
                    try {
                        new LocketBackupDialog(hostActivity, theme, () -> {
                            dismiss();
                            LocketPatchesEntry.show(hostActivity);
                        }).show();
                    } catch (RuntimeException ex) {
                        LocketPatchesLogger.error("Backup", "Failed to open Backup & restore dialog", ex);
                        Toast.makeText(
                                hostActivity,
                                LocketI18n.t("Unable to open Backup & restore settings", "Không thể mở Sao lưu & khôi phục cài đặt"),
                                Toast.LENGTH_SHORT
                        ).show();
                    }
                }
        );
        registerSearchEntry(
                (View) backupSubtitle.getParent().getParent(),
                null,
                "actions backup restore export import settings json file clipboard share unsent vault friend mutes vip sao luu khoi phuc cai dat xuat nhap",
                ""
        );
        TextView cacheManagerSubtitle = ui.addActionRow(
                actionsCard,
                "ic_delete",
                LocketTheme.COLOR_GOLD,
                LocketTheme.COLOR_GOLD_TINT,
                LocketI18n.t("Manage cache & storage", "Quản lý bộ nhớ đệm & dung lượng"),
                LocketI18n.t(
                        "Inspect Glide image cache, video cache, and camera temp files with 1-tap safe cleanup",
                        "Xem và dọn an toàn bộ nhớ đệm ảnh Glide, video và tệp tạm camera bằng 1 chạm"
                ),
                LocketTheme.COLOR_WHITE,
                () -> LocketCacheDialog.show(hostActivity)
        );
        registerSearchEntry(
                (View) cacheManagerSubtitle.getParent().getParent(),
                null,
                "actions manage cache storage clear clean disk glide temp image video quan ly bo nho dem dung luong don rac",
                ""
        );
        TextView restartSubtitle = ui.addActionRow(
                actionsCard,
                "ic_refresh",
                LocketTheme.COLOR_GOLD,
                LocketTheme.COLOR_GOLD_TINT,
                LocketI18n.t("Restart Locket", "Khởi động lại Locket"),
                LocketI18n.t("Apply pending JS toggle changes immediately", "Áp dụng ngay các công tắc cần khởi động lại"),
                LocketTheme.COLOR_GOLD,
                this::restartApp
        );
        registerSearchEntry(
                (View) restartSubtitle.getParent().getParent(),
                null,
                "actions restart locket apply pending toggle changes khoi dong lai",
                ""
        );
        TextView resetSubtitle = ui.addActionRow(
                actionsCard,
                "ic_close_v2",
                LocketTheme.COLOR_DANGER,
                LocketTheme.COLOR_DANGER_TINT,
                LocketI18n.t("Reset to defaults", "Khôi phục mặc định"),
                LocketI18n.t(
                        "Restore all switches and options back to their default state",
                        "Đưa toàn bộ công tắc và tùy chọn về trạng thái mặc định ban đầu"
                ),
                LocketTheme.COLOR_DANGER,
                () -> LocketAppLock.authenticateAction(
                        hostActivity,
                        LocketI18n.t("Reset to defaults", "Khôi phục mặc định"),
                        () -> {
                            LocketPatchesSettings.resetToDefaults(hostActivity);
                            dismiss();
                            LocketPatchesEntry.show(hostActivity);
                        }
                )
        );
        registerSearchEntry(
                (View) resetSubtitle.getParent().getParent(),
                null,
                "actions reset to defaults restore switches options default khoi phuc mac dinh dat lai",
                ""
        );
        registerSearchSection(ui.addSection(content, LocketI18n.t("ACTIONS", "THAO TÁC"), actionsCard), actionsCard);

        // 5. Credits
        LinearLayout creditsCard = ui.buildCard();
        View githubRow = ui.addCreditRow(
                creditsCard,
                LocketBrandIcons.buildGitHubDrawable(LocketTheme.COLOR_GOLD),
                LocketTheme.COLOR_GOLD_TINT,
                "GitHub",
                GITHUB_REPO_LABEL + " — source code, releases & issues",
                "ic_chevron_right",
                () -> openExternalUrl(GITHUB_REPO_URL, "GitHub URL"),
                () -> copyTextWithToast("Locket Patches GitHub", GITHUB_REPO_URL, "Copied GitHub URL")
        );
        registerSearchEntry(
                githubRow,
                null,
                "credits about author github repo repository source code releases issues ryuuseiakira locket-patches",
                ""
        );
        View discordRow = ui.addCreditRow(
                creditsCard,
                LocketBrandIcons.buildDiscordDrawable(LocketTheme.COLOR_WHITE),
                LocketTheme.COLOR_WHITE_08,
                "Discord",
                "@" + DISCORD_USERNAME + " — tap to copy username",
                "ic_copy",
                this::copyAndOpenDiscord,
                () -> copyTextWithToast(
                        "Discord username",
                        DISCORD_USERNAME,
                        "Copied Discord username: " + DISCORD_USERNAME
                )
        );
        registerSearchEntry(
                discordRow,
                null,
                "credits about author contact discord username " + DISCORD_USERNAME + " 4k1ra1310 akira",
                ""
        );
        View kazexorRow = ui.addCreditRow(
                creditsCard,
                LocketBrandIcons.buildGitHubDrawable(LocketTheme.COLOR_WHITE),
                LocketTheme.COLOR_WHITE_08,
                KAZEXOR_REPO_LABEL,
                "Community Locket patches, hardening & research (GPL-3.0)",
                "ic_chevron_right",
                () -> openExternalUrl(KAZEXOR_REPO_URL, KAZEXOR_REPO_LABEL),
                () -> copyTextWithToast(KAZEXOR_REPO_LABEL, KAZEXOR_REPO_URL, "Copied " + KAZEXOR_REPO_LABEL + " URL")
        );
        registerSearchEntry(
                kazexorRow,
                null,
                "credits kazexor k4z3x0r toidicakhia morphe-app-patches github gpl hardening",
                ""
        );
        View toidicakhiaRow = ui.addCreditRow(
                creditsCard,
                LocketBrandIcons.buildGitHubDrawable(LocketTheme.COLOR_WHITE),
                LocketTheme.COLOR_WHITE_08,
                TOIDICAKHIA_REPO_LABEL,
                LocketI18n.t(
                        "Keep Deleted Lockets, Music & Holiday Captions, Gold Colour, Custom Font, Mic, 10 MiB video & @username research (GPL-3.0)",
                        "Gi\u1EEF Locket \u0111\u00E3 x\u00F3a, Ch\u00FA th\u00EDch Nh\u1EA1c & D\u1ECBp l\u1EC5, M\u00E0u Gold, Ph\u00F4ng ch\u1EEF, Mic, 10 MiB & @username (GPL-3.0)"
                ),
                "ic_chevron_right",
                () -> openExternalUrl(TOIDICAKHIA_REPO_URL, TOIDICAKHIA_REPO_LABEL),
                () -> copyTextWithToast(
                        TOIDICAKHIA_REPO_LABEL,
                        TOIDICAKHIA_REPO_URL,
                        "Copied " + TOIDICAKHIA_REPO_LABEL + " URL"
                )
        );
        registerSearchEntry(
                toidicakhiaRow,
                null,
                "credits kazexor k4z3x0r toidicakhia morphe-app-patches github gpl mic video 10mib username fhd zsl deleted lockets holiday music caption gold color custom font",
                ""
        );
        registerSearchSection(ui.addSection(content, "CREDITS", creditsCard), creditsCard);

        applyPausedVisualState(LocketPatchesSettings.isPaused());

        emptySearchView = buildEmptySearchState();
        emptySearchView.setVisibility(View.GONE);
        content.addView(emptySearchView);

        TextView legend = new TextView(hostActivity);
        legend.setText(LocketI18n.t(
                "LIVE = instant  •  RESTART = tap Restart  •  PATCH-TIME = baked into APK",
                "LIVE = tức thì  •  RESTART = bấm Khởi động lại  •  PATCH-TIME = gắn sẵn vào APK"
        ));
        legend.setTextColor(LocketTheme.COLOR_WHITE_50);
        legend.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        legend.setTypeface(theme.fontMedium);
        legend.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams legendLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        legendLp.topMargin = theme.dp(18);
        legend.setLayoutParams(legendLp);
        this.legendView = legend;
        content.addView(legend);

        TextView footer = new TextView(hostActivity);
        footer.setText(
                "Locket Patches v" + BuildConfig.BUNDLE_VERSION
                        + "  •  Locket " + LocketPatchesSettings.getLocketVersion(hostActivity)
                        + "  •  " + LocketPatchesSettings.getAppliedPatchCount()
                        + LocketI18n.t(" patches", " bản vá")
        );
        footer.setTextColor(LocketTheme.COLOR_WHITE_50);
        footer.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        footer.setTypeface(theme.fontSemibold);
        footer.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams footerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        footerLp.topMargin = theme.dp(6);
        footer.setLayoutParams(footerLp);
        content.addView(footer);

        scrollView.addView(content);
        sheet.addView(scrollView);
        backdrop.addView(sheet);
        setContentView(backdrop);
        backdrop.requestApplyInsets();
        if (!preservedQuery.isEmpty() && searchInput != null) {
            searchInput.setText(preservedQuery);
            searchInput.setSelection(preservedQuery.length());
        }
    }

    private View buildSearchBar() {
        LinearLayout bar = new LinearLayout(hostActivity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(theme.dp(12), theme.dp(2), theme.dp(8), theme.dp(2));
        final GradientDrawable barBg = new GradientDrawable();
        barBg.setColor(LocketTheme.COLOR_CARD_BG);
        barBg.setCornerRadius(theme.dp(14));
        barBg.setStroke(theme.dp(1), LocketTheme.COLOR_WHITE_08);
        bar.setBackground(barBg);

        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.leftMargin = theme.dp(16);
        barLp.rightMargin = theme.dp(16);
        barLp.bottomMargin = theme.dp(10);
        bar.setLayoutParams(barLp);

        final ImageView searchIcon = ui.buildTintedIcon("ic_search", LocketTheme.COLOR_WHITE_50, theme.dp(16));
        if (searchIcon != null) {
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(theme.dp(16), theme.dp(16));
            iconLp.rightMargin = theme.dp(10);
            searchIcon.setLayoutParams(iconLp);
            bar.addView(searchIcon);
        }

        final EditText input = new EditText(hostActivity);
        input.setHint(LocketI18n.t(
                "Search patches, options, or actions...",
                "Tìm bản vá, tùy chọn hoặc thao tác..."
        ));
        input.setHintTextColor(LocketTheme.COLOR_WHITE_50);
        input.setTextColor(LocketTheme.COLOR_WHITE);
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        input.setTypeface(theme.fontMedium);
        input.setSingleLine(true);
        input.setBackground(null);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setPadding(0, theme.dp(9), theme.dp(6), theme.dp(9));
        input.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        input.setOnFocusChangeListener((v, hasFocus) -> {
            barBg.setStroke(theme.dp(1), hasFocus ? LocketTheme.COLOR_GOLD_STROKE : LocketTheme.COLOR_WHITE_08);
            if (searchIcon != null) {
                Drawable d = searchIcon.getDrawable();
                if (d != null) {
                    d.mutate().setColorFilter(
                            hasFocus ? LocketTheme.COLOR_GOLD : LocketTheme.COLOR_WHITE_50,
                            PorterDuff.Mode.SRC_IN
                    );
                }
            }
        });
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                hideSoftKeyboard(v);
                return true;
            }
            return false;
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                applySearchFilter(s == null ? "" : s.toString());
            }
        });
        this.searchInput = input;
        bar.addView(input);

        View clearBtn = ui.buildIconBadge(
                "ic_close_v2", LocketTheme.COLOR_WHITE_60, LocketTheme.COLOR_WHITE_08, theme.dp(24), theme.dp(11));
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(v -> clearSearch(true));
        this.searchClearBtn = clearBtn;
        bar.addView(clearBtn);

        return bar;
    }

    private View buildEmptySearchState() {
        LinearLayout card = ui.buildCard();
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(theme.dp(20), theme.dp(26), theme.dp(20), theme.dp(24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = theme.dp(14);
        card.setLayoutParams(lp);

        View badge = ui.buildIconBadge(
                "ic_search", LocketTheme.COLOR_GOLD, LocketTheme.COLOR_GOLD_TINT, theme.dp(42), theme.dp(20));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(theme.dp(42), theme.dp(42));
        badgeLp.bottomMargin = theme.dp(12);
        badge.setLayoutParams(badgeLp);
        card.addView(badge);

        TextView title = new TextView(hostActivity);
        title.setText(LocketI18n.t("No matching settings", "Không tìm thấy cài đặt phù hợp"));
        title.setTextColor(LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        title.setTypeface(theme.fontBold);
        title.setGravity(Gravity.CENTER_HORIZONTAL);
        card.addView(title);

        TextView subtitle = new TextView(hostActivity);
        subtitle.setText(LocketI18n.t(
                "Try searching for another feature, option, or keyword",
                "Thử tìm bằng tên tính năng, tùy chọn hoặc từ khóa khác"
        ));
        subtitle.setTextColor(LocketTheme.COLOR_WHITE_60);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        subtitle.setTypeface(theme.fontMedium);
        subtitle.setGravity(Gravity.CENTER_HORIZONTAL);
        subtitle.setPadding(0, theme.dp(4), 0, theme.dp(14));
        card.addView(subtitle);

        TextView clearBtn = new TextView(hostActivity);
        clearBtn.setText(LocketI18n.t("Clear search", "Xóa tìm kiếm"));
        clearBtn.setTextColor(LocketTheme.COLOR_SHEET_BG);
        clearBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        clearBtn.setTypeface(theme.fontBold);
        clearBtn.setPadding(theme.dp(18), theme.dp(8), theme.dp(18), theme.dp(8));
        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{LocketTheme.COLOR_GOLD_LIGHT, LocketTheme.COLOR_GOLD}
        );
        btnBg.setCornerRadius(theme.dp(18));
        clearBtn.setBackground(btnBg);
        clearBtn.setOnClickListener(v -> clearSearch(true));
        card.addView(clearBtn);

        return card;
    }

    private void registerSearchEntry(
            View rowView,
            LocketSheetComponents.OptionGroupViews optionGroup,
            String primaryText,
            String subOptionsText
    ) {
        registerSearchEntry(rowView, optionGroup, primaryText, subOptionsText, null);
    }

    private void registerSearchEntry(
            View rowView,
            LocketSheetComponents.OptionGroupViews optionGroup,
            String primaryText,
            String subOptionsText,
            RowGate gate
    ) {
        if (rowView == null) {
            return;
        }
        String normPrimary = LocketI18n.normalizeForSearch(primaryText);
        String normSub = LocketI18n.normalizeForSearch(subOptionsText);
        searchEntries.add(new SearchEntry(rowView, optionGroup, normPrimary, normSub, gate));
    }

    private void registerSearchSection(TextView headerView, LinearLayout card) {
        if (headerView != null && card != null) {
            searchSections.add(new SearchSection(headerView, card));
        }
    }

    private void clearSearch(boolean dismissKeyboard) {
        if (searchInput != null) {
            searchInput.setText("");
            searchInput.clearFocus();
            if (dismissKeyboard) {
                hideSoftKeyboard(searchInput);
            }
        }
        if (sheetContainer != null) {
            sheetContainer.requestFocus();
        }
    }

    private void hideSoftKeyboard(View view) {
        try {
            InputMethodManager imm = (InputMethodManager) hostActivity
                    .getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && view != null) {
                imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
            }
        } catch (RuntimeException ignored) {
            // Soft keyboard unavailable.
        }
    }

    private void refreshConditionalActionRows() {
        String currentQuery = (searchInput != null && searchInput.getText() != null)
                ? searchInput.getText().toString()
                : "";
        applySearchFilter(currentQuery, false);
    }

    private void applySearchFilter(String rawQuery) {
        applySearchFilter(rawQuery, true);
    }

    private void applySearchFilter(String rawQuery, boolean resetScroll) {
        String trimmed = LocketI18n.normalizeForSearch(rawQuery);
        boolean filtering = !trimmed.isEmpty();
        if (searchClearBtn != null) {
            searchClearBtn.setVisibility(filtering ? View.VISIBLE : View.GONE);
        }

        String[] tokens = tokenizeQuery(trimmed);
        int visibleCount = 0;

        for (SearchEntry entry : searchEntries) {
            if (entry.gate != null && !entry.gate.isAllowed()) {
                entry.rowView.setVisibility(View.GONE);
                if (entry.optionGroup != null) {
                    entry.optionGroup.setSearchExpanded(false);
                    entry.optionGroup.setGroupVisible(false);
                }
                continue;
            }
            if (!filtering) {
                entry.rowView.setVisibility(View.VISIBLE);
                if (entry.optionGroup != null) {
                    entry.optionGroup.setSearchExpanded(false);
                    entry.optionGroup.setGroupVisible(true);
                }
                visibleCount++;
                continue;
            }
            boolean matchesCombined = matchesAllTokens(entry.primaryText, entry.subOptionsText, tokens);
            if (matchesCombined) {
                entry.rowView.setVisibility(View.VISIBLE);
                if (entry.optionGroup != null) {
                    boolean expandForSubOption = !entry.subOptionsText.isEmpty()
                            && matchesAnyToken(entry.subOptionsText, tokens);
                    entry.optionGroup.setGroupVisible(true);
                    entry.optionGroup.setSearchExpanded(expandForSubOption);
                }
                visibleCount++;
            } else {
                entry.rowView.setVisibility(View.GONE);
                if (entry.optionGroup != null) {
                    entry.optionGroup.setSearchExpanded(false);
                    entry.optionGroup.setGroupVisible(false);
                }
            }
        }

        for (SearchSection section : searchSections) {
            boolean hasVisible = ui.syncCardDividers(section.card);
            int vis = hasVisible ? View.VISIBLE : View.GONE;
            section.headerView.setVisibility(vis);
            section.card.setVisibility(vis);
        }

        if (emptySearchView != null) {
            emptySearchView.setVisibility(filtering && visibleCount == 0 ? View.VISIBLE : View.GONE);
        }
        if (legendView != null) {
            legendView.setVisibility(filtering ? View.GONE : View.VISIBLE);
        }
        if (resetScroll && contentScrollView != null) {
            contentScrollView.scrollTo(0, 0);
        }
    }

    /** Pure multi-token search matcher shared with deterministic JVM unit tests. */
    static String[] tokenizeQuery(String normalizedQuery) {
        if (normalizedQuery == null) {
            return new String[0];
        }
        String trimmed = normalizedQuery.trim();
        if (trimmed.isEmpty()) {
            return new String[0];
        }
        return trimmed.split("\\s+");
    }

    static boolean matchesAllTokens(String primaryText, String subOptionsText, String[] tokens) {
        if (tokens == null || tokens.length == 0) {
            return true;
        }
        String p = primaryText == null ? "" : primaryText;
        String s = subOptionsText == null ? "" : subOptionsText;
        for (String token : tokens) {
            if (!token.isEmpty() && !p.contains(token) && !s.contains(token)) {
                return false;
            }
        }
        return true;
    }

    static boolean matchesAnyToken(String text, String[] tokens) {
        if (text == null || text.isEmpty() || tokens == null || tokens.length == 0) {
            return false;
        }
        for (String token : tokens) {
            if (!token.isEmpty() && text.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private View buildHeader() {
        LinearLayout header = new LinearLayout(hostActivity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(theme.dp(20), theme.dp(10), theme.dp(16), theme.dp(14));

        View logoBadge = ui.buildIconBadge(
                "ic_locket_logomark", LocketTheme.COLOR_GOLD, LocketTheme.COLOR_GOLD_TINT, theme.dp(34), theme.dp(19));
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(theme.dp(34), theme.dp(34));
        logoLp.rightMargin = theme.dp(12);
        logoBadge.setLayoutParams(logoLp);
        header.addView(logoBadge);

        TextView title = new TextView(hostActivity);
        title.setText("Locket Patches");
        title.setTextColor(LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        title.setTypeface(theme.fontBold);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        headerPausedPill = ui.buildPill(
                LocketI18n.t("PAUSED", "TẠM DỪNG"),
                LocketTheme.COLOR_GOLD_TINT,
                LocketTheme.COLOR_GOLD
        );
        LinearLayout.LayoutParams pausedLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pausedLp.rightMargin = theme.dp(8);
        headerPausedPill.setLayoutParams(pausedLp);
        headerPausedPill.setVisibility(LocketPatchesSettings.isPaused() ? View.VISIBLE : View.GONE);
        header.addView(headerPausedPill);

        boolean viActive = LocketI18n.isVietnamese();
        TextView langPill = ui.buildPill(
                viActive ? "VI" : "EN",
                viActive ? LocketTheme.COLOR_GOLD_TINT : LocketTheme.COLOR_WHITE_08,
                viActive ? LocketTheme.COLOR_GOLD : LocketTheme.COLOR_WHITE
        );
        langPill.setPadding(theme.dp(10), theme.dp(6), theme.dp(10), theme.dp(6));
        langPill.setContentDescription("Switch language EN / VI");
        LinearLayout.LayoutParams langLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        langLp.rightMargin = theme.dp(8);
        langPill.setLayoutParams(langLp);
        langPill.setOnClickListener(v -> {
            String nextLang = LocketI18n.isVietnamese() ? "en" : "vi";
            LocketI18n.setLanguage(hostActivity, nextLang);
            buildUi();
        });
        header.addView(langPill);

        View closeBtn = ui.buildIconBadge(
                "ic_close_v2", LocketTheme.COLOR_WHITE, LocketTheme.COLOR_WHITE_08, theme.dp(34), theme.dp(16));
        closeBtn.setOnClickListener(v -> dismiss());
        header.addView(closeBtn);

        return header;
    }

    private View buildRestartBanner() {
        LinearLayout banner = new LinearLayout(hostActivity);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(LocketTheme.COLOR_GOLD_BANNER);
        bg.setCornerRadius(theme.dp(16));
        bg.setStroke(theme.dp(1), LocketTheme.COLOR_GOLD_STROKE);
        banner.setBackground(bg);
        banner.setPadding(theme.dp(14), theme.dp(10), theme.dp(10), theme.dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = theme.dp(16);
        lp.rightMargin = theme.dp(16);
        lp.bottomMargin = theme.dp(8);
        banner.setLayoutParams(lp);

        TextView label = new TextView(hostActivity);
        label.setText(LocketI18n.t(
                "Restart Locket to apply changes",
                "Khởi động lại Locket để áp dụng thay đổi"
        ));
        label.setTextColor(LocketTheme.COLOR_GOLD_LIGHT);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        label.setTypeface(theme.fontSemibold);
        label.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        banner.addView(label);

        TextView btn = new TextView(hostActivity);
        btn.setText(LocketI18n.t("Restart", "Khởi động lại"));
        btn.setTextColor(LocketTheme.COLOR_SHEET_BG);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        btn.setTypeface(theme.fontBold);
        btn.setPadding(theme.dp(16), theme.dp(7), theme.dp(16), theme.dp(7));
        GradientDrawable btnBg = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{LocketTheme.COLOR_GOLD_LIGHT, LocketTheme.COLOR_GOLD}
        );
        btnBg.setCornerRadius(theme.dp(18));
        btn.setBackground(btnBg);
        btn.setOnClickListener(v -> restartApp());
        banner.addView(btn);

        return banner;
    }

    private static LocketToggleView findToggleView(View row) {
        if (row instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) row;
            for (int i = vg.getChildCount() - 1; i >= 0; i--) {
                View child = vg.getChildAt(i);
                if (child instanceof LocketToggleView) {
                    return (LocketToggleView) child;
                }
            }
        }
        return null;
    }

    private void showRestartBanner() {
        LocketPatchesSettings.markPendingRestart();
        if (restartBanner != null) {
            restartBanner.setVisibility(View.VISIBLE);
        }
    }

    private void applyPausedVisualState(boolean paused) {
        if (headerPausedPill != null) {
            headerPausedPill.setVisibility(paused ? View.VISIBLE : View.GONE);
        }
        float targetAlpha = paused ? 0.45f : 1.0f;
        for (View row : pauseAffectedRows) {
            row.setAlpha(targetAlpha);
        }
        for (LocketPatchFeature feature : featureOptionGroups.keySet()) {
            updateFeatureOptionRowStates(feature);
        }
        refreshConditionalActionRows();
    }

    private boolean isFriendMuteLauncherActive() {
        return (LocketPatchesSettings.isApplied(LocketPatchFeature.LOCAL_FRIEND_MUTE)
                && LocketPatchesSettings.isActive(LocketPatchFeature.LOCAL_FRIEND_MUTE))
                || (LocketPatchesSettings.isApplied(LocketPatchFeature.FRIEND_NOTIF_MUTE)
                && LocketPatchesSettings.isActive(LocketPatchFeature.FRIEND_NOTIF_MUTE));
    }

    private boolean isBulkSaveLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.BULK_SAVE_MOMENTS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.BULK_SAVE_MOMENTS);
    }

    private boolean isChatExportLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.CHAT_EXPORT)
                && LocketPatchesSettings.isActive(LocketPatchFeature.CHAT_EXPORT);
    }

    private boolean isAppIconStudioLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.APP_ICON_STUDIO)
                && LocketPatchesSettings.isActive(LocketPatchFeature.APP_ICON_STUDIO);
    }

    private boolean isWeatherSpooferLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.WEATHER_LOCATION_SPOOFER)
                && LocketPatchesSettings.isActive(LocketPatchFeature.WEATHER_LOCATION_SPOOFER);
    }

    private boolean isVipAutoSaveLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS);
    }

    private boolean isWrappedStatsLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.LOCKET_WRAPPED_STATS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.LOCKET_WRAPPED_STATS);
    }

    private boolean isProCameraStudioLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.PRO_CAMERA_STUDIO)
                && LocketPatchesSettings.isActive(LocketPatchFeature.PRO_CAMERA_STUDIO);
    }

    private boolean isCustomCaptionsLauncherActive() {
        return LocketPatchesSettings.isApplied(LocketPatchFeature.VIETNAMESE_CAPTION_PRESETS)
                && LocketPatchesSettings.isActive(LocketPatchFeature.VIETNAMESE_CAPTION_PRESETS);
    }

    private String buildCustomCaptionsSubtitle() {
        String effective = LocketCaptionPresets.resolveEffectiveCustomPresets(
                LocketPatchesSettings.getCustomCaptionsSpec());
        int count = LocketCaptionPresets.parseCustomCards(effective).size();
        if (count <= 0) {
            return LocketI18n.t(
                    "Create or edit your own emoji & gradient caption cards (up to 16)",
                    "Tạo hoặc sửa mẫu caption emoji & màu chuyển sắc của riêng bạn (tối đa 16)"
            );
        }
        return LocketI18n.t(
                count + (count == 1 ? " custom card saved — tap to edit" : " custom cards saved — tap to edit"),
                count + " mẫu caption tùy chỉnh — chạm để chỉnh sửa"
        );
    }

    private String buildAppIconStudioSubtitle() {
        String active = LocketAppIconManager.formatDisplayLabel(LocketAppIconManager.getActiveIconName(hostActivity));
        return "Current icon: " + active + " — tap to pick from 35 built-in icons";
    }

    private String buildSpooferStudioSubtitle() {
        String loc = LocketPatchesSettings.getExtraString(LocketOverlaySpooferDialog.PREF_SPOOF_LOC_NAME, "Tokyo");
        if (loc == null || loc.trim().isEmpty()) {
            loc = "Tokyo";
        }
        return LocketI18n.t(
                "Custom place: " + loc + " — tap to edit or pick a world city preset",
                "Địa điểm tùy chỉnh: " + loc + " — chạm để sửa hoặc chọn thành phố mẫu"
        );
    }

    private String buildVipAutoSaveSubtitle() {
        int vips = LocketVipStore.getVipCount();
        int saved = LocketVipStore.getSavedVipCount();
        return vips + (vips == 1 ? " VIP friend" : " VIP friends")
                + " · " + saved + (saved == 1 ? " moment archived" : " moments archived");
    }

    private String buildFriendMuteSubtitle() {
        int feedCount = LocketFriendMuteStore.getFeedMutedCount(hostActivity);
        int notifCount = LocketFriendMuteStore.getNotifMutedCount(hostActivity);
        if (feedCount == 0 && notifCount == 0) {
            return "No friends muted — tap to mute feed moments or notifications";
        }
        return feedCount + " feed muted · " + notifCount + " notif muted — tap to manage";
    }

    private void openFriendMuteDialog() {
        final int prevFeedCount = LocketFriendMuteStore.getFeedMutedCount(hostActivity);
        final String prevFeedSnapshot = LocketFriendMuteStore.buildFeedMutedUidsStartupJson();
        LocketFriendMuteDialog.show(hostActivity, () -> {
            if (friendMuteSubtitle != null) {
                friendMuteSubtitle.setText(buildFriendMuteSubtitle());
            }
            int newFeedCount = LocketFriendMuteStore.getFeedMutedCount(hostActivity);
            String newFeedSnapshot = LocketFriendMuteStore.buildFeedMutedUidsStartupJson();
            boolean feedChanged = newFeedCount != prevFeedCount
                    || !String.valueOf(prevFeedSnapshot).equals(String.valueOf(newFeedSnapshot));
            if (LocketPatchesSettings.isPendingRestart()
                    || (feedChanged
                    && LocketPatchesSettings.isApplied(LocketPatchFeature.LOCAL_FRIEND_MUTE)
                    && LocketPatchesSettings.isActive(LocketPatchFeature.LOCAL_FRIEND_MUTE))) {
                showRestartBanner();
            }
        });
    }

    private String buildBulkSaveSubtitle() {
        int saved = LocketBulkSaveManager.getSavedCount(hostActivity);
        if (saved <= 0) {
            return "No moments saved yet — tap to batch-download to DCIM/Locket";
        }
        return saved + (saved == 1 ? " saved moment" : " saved moments")
                + " in ledger — tap to batch-download";
    }

    private void updateFeatureOptionRowStates(LocketPatchFeature feature) {
        LocketSheetComponents.OptionGroupViews group = featureOptionGroups.get(feature);
        if (group == null) {
            return;
        }
        // Camera grid, App/Chat lock, Notification privacy, and Clean widget sub-options stay
        // interactive while unpaused so users can configure details before arming the toggle.
        boolean active = !feature.isToggleable()
                || (!LocketPatchesSettings.isPaused()
                && (feature == LocketPatchFeature.CAMERA_GRID_OVERLAY
                || feature == LocketPatchFeature.APP_CHAT_LOCK
                || feature == LocketPatchFeature.NOTIFICATION_PRIVACY_SHIELD
                || feature == LocketPatchFeature.CLEAN_MINIMAL_WIDGET
                || feature == LocketPatchFeature.AMOLED_BACKDROP_THEME
                || feature == LocketPatchFeature.AUTO_SAVE_VIP_MOMENTS
                || feature == LocketPatchFeature.WEATHER_LOCATION_SPOOFER
                || feature == LocketPatchFeature.LIVE_CAMERA_FILTERS
                || feature == LocketPatchFeature.NO_CROP_GALLERY_FIT
                || feature == LocketPatchFeature.RETRO_DATE_STAMP
                || feature == LocketPatchFeature.PRO_CAMERA_STUDIO
                || LocketPatchesSettings.isEnabled(feature)));
        group.setActive(active);
    }

    private String buildClearUnsentSubtitle() {
        LocketUnsentStore.Stats stats = LocketUnsentStore.getStats();
        if (stats.unsentCount == 0 && stats.cachedCount == 0) {
            return "No saved 1-on-1 unsent messages on disk";
        }
        String sizeStr;
        if (stats.fileBytes < 1024L) {
            sizeStr = stats.fileBytes + " B";
        } else {
            sizeStr = String.format(Locale.US, "%.1f KB", stats.fileBytes / 1024.0);
        }
        StringBuilder sb = new StringBuilder();
        sb.append(stats.unsentCount).append(stats.unsentCount == 1 ? " unsent" : " unsent");
        if (stats.convCount > 0) {
            sb.append(" across ").append(stats.convCount)
                    .append(stats.convCount == 1 ? " chat" : " chats");
        }
        if (stats.cachedCount > 0) {
            sb.append(" · ").append(stats.cachedCount).append(" cached");
        }
        sb.append(" (").append(sizeStr).append(") — tap to erase");
        return sb.toString();
    }

    private void confirmClearSavedUnsent() {
        LocketUnsentStore.Stats stats = LocketUnsentStore.getStats();
        if (stats.unsentCount == 0 && stats.cachedCount == 0) {
            Toast.makeText(
                    hostActivity,
                    LocketI18n.t("No saved unsent messages to clear", "Không có tin nhắn thu hồi nào để xóa"),
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        ui.showConfirmSheet(
                hostActivity,
                LocketI18n.t("Clear saved unsent messages?", "Xóa kho tin nhắn đã thu hồi?"),
                LocketI18n.t(
                        "This erases all locally saved 1-on-1 DM unsent messages and vault cache from disk. Group chat history is unaffected.",
                        "Thao tác này sẽ xóa toàn bộ tin nhắn 1-1 đã thu hồi được lưu cục bộ trên máy. Trò chuyện nhóm không bị ảnh hưởng."
                ),
                LocketI18n.t("Clear", "Xóa"),
                true,
                LocketI18n.t("Cancel", "Hủy"),
                () -> {
                    LocketUnsentStore.clearAll();
                    if (clearUnsentSubtitle != null) {
                        clearUnsentSubtitle.setText(buildClearUnsentSubtitle());
                    }
                    showRestartBanner();
                    Toast.makeText(
                            hostActivity,
                            LocketI18n.t("Cleared saved unsent messages", "Đã xóa kho tin nhắn thu hồi"),
                            Toast.LENGTH_SHORT
                    ).show();
                }
        );
    }

    private String buildRcExplorerSubtitle() {
        int count = LocketRemoteConfigStore.getOverrideCount();
        if (count == 0) {
            return "Browse & override live Firebase Remote Config keys";
        }
        return count + (count == 1 ? " active override" : " active overrides")
                + " — tap to browse or edit";
    }

    private String buildExportLogSubtitle() {
        LocketPatchesLogger.LogMode mode = LocketPatchesSettings.getLogMode();
        if (mode == LocketPatchesLogger.LogMode.OFF) {
            return "Enable diagnostic logging above to record & export logs";
        }
        if (mode == LocketPatchesLogger.LogMode.DETAILED) {
            return "Save & share verbose hook, bridge, video & crash traces";
        }
        return "Save & share diagnostic log, toggle states, crash history, and recent logcat";
    }

    private String buildClearLogsSubtitle() {
        if (LocketPatchesSettings.getLogMode() == LocketPatchesLogger.LogMode.OFF) {
            return "Logging disabled — no bug logs stored";
        }
        return LocketPatchesLogger.formatSavedLogSize() + " — erase local diagnostic history";
    }

    private void refreshLoggingUi() {
        LocketPatchesLogger.LogMode mode = LocketPatchesSettings.getLogMode();
        if (logModeChip != null) {
            logModeChip.setText(LocketI18n.logModeLabel(mode));
        }
        if (exportLogSubtitle != null) {
            exportLogSubtitle.setText(buildExportLogSubtitle());
        }
        if (exportLogRow != null) {
            exportLogRow.setAlpha(mode == LocketPatchesLogger.LogMode.OFF ? 0.45f : 1.0f);
        }
        if (clearLogsSubtitle != null) {
            clearLogsSubtitle.setText(buildClearLogsSubtitle());
        }
    }

    private void clearSavedLogs() {
        LocketPatchesLogger.clearLogs(() -> hostActivity.runOnUiThread(() -> {
            if (hostActivity.isFinishing() || hostActivity.isDestroyed()) {
                return;
            }
            if (clearLogsSubtitle != null) {
                clearLogsSubtitle.setText(buildClearLogsSubtitle());
            }
            Toast.makeText(hostActivity, "Cleared saved logs", Toast.LENGTH_SHORT).show();
        }));
    }

    private void copyDebugInfo() {
        copyTextWithToast(
                "Locket Patches Debug Info",
                LocketPatchesSettings.buildDebugSummary(hostActivity),
                "Copied debug info"
        );
    }

    private void copyTextWithToast(String clipLabel, String text, String toastMessage) {
        try {
            ClipboardManager clipboard = (ClipboardManager) hostActivity
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText(clipLabel, text));
                if (toastMessage != null && !toastMessage.isEmpty()) {
                    Toast.makeText(hostActivity, toastMessage, Toast.LENGTH_SHORT).show();
                }
            }
        } catch (RuntimeException ignored) {
            // Clipboard unavailable in restricted context.
        }
    }

    private void openExternalUrl(String url, String fallbackLabel) {
        try {
            Intent viewIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            hostActivity.startActivity(viewIntent);
        } catch (RuntimeException ex) {
            LocketPatchesLogger.warn("Dialog", "Unable to open external URL (" + url + "): " + ex.getMessage());
            copyTextWithToast(fallbackLabel, url, "No browser found — copied " + fallbackLabel);
        }
    }

    private void copyAndOpenDiscord() {
        copyTextWithToast(
                "Discord username",
                DISCORD_USERNAME,
                "Copied Discord username: " + DISCORD_USERNAME
        );
        try {
            Intent discordIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(DISCORD_APP_URI));
            hostActivity.startActivity(discordIntent);
        } catch (RuntimeException ignored) {
            // Discord app not installed; username is already on the clipboard with a toast confirmation.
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

    private void attachSwipeToDismiss(View handle) {
        final int dismissThreshold = theme.dp(110);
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
                    if (dy > theme.dp(6)) {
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
}
