// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketSheetComponents.java
// Java / Android API 26+ / Reusable Locket-styled bottom-sheet cards, icon badges, pills, and rows

package io.github.ryuuseiakira.locket.extension;

import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Composable Android View factories styled after Locket's {@code AccountManagementSheet}.
 */
final class LocketSheetComponents {

    interface ToggleListener {
        void onChanged(boolean checked);
    }

    private final LocketTheme theme;

    LocketSheetComponents(LocketTheme theme) {
        this.theme = theme;
    }

    View buildGrabber() {
        FrameLayout wrapper = new FrameLayout(theme.context);
        wrapper.setPadding(0, theme.dp(10), 0, theme.dp(4));
        View pill = new View(theme.context);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(LocketTheme.COLOR_WHITE_20);
        bg.setCornerRadius(theme.dp(3));
        pill.setBackground(bg);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(theme.dp(38), theme.dp(5));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        pill.setLayoutParams(lp);
        wrapper.addView(pill);
        return wrapper;
    }

    LinearLayout buildCard() {
        LinearLayout card = new LinearLayout(theme.context);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(theme.buildCardBackground());
        return card;
    }

    void addSection(LinearLayout parent, String titleText, LinearLayout card) {
        TextView label = new TextView(theme.context);
        label.setText(titleText);
        label.setTextColor(LocketTheme.COLOR_WHITE_50);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        label.setTypeface(theme.fontBold);
        label.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = theme.dp(16);
        lp.bottomMargin = theme.dp(8);
        lp.leftMargin = theme.dp(8);
        label.setLayoutParams(lp);
        parent.addView(label);
        parent.addView(card);
    }

    View buildIconBadge(String drawableName, int tintColor, int bgColor, int containerSize, int iconSize) {
        FrameLayout badge = new FrameLayout(theme.context);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(bgColor);
        badge.setBackground(circle);
        badge.setLayoutParams(new LinearLayout.LayoutParams(containerSize, containerSize));

        Drawable drawable = theme.loadLocketDrawable(drawableName);
        if (drawable != null) {
            ImageView iv = new ImageView(theme.context);
            Drawable mutated = drawable.mutate();
            mutated.setColorFilter(tintColor, PorterDuff.Mode.SRC_IN);
            iv.setImageDrawable(mutated);
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            FrameLayout.LayoutParams ivLp = new FrameLayout.LayoutParams(iconSize, iconSize);
            ivLp.gravity = Gravity.CENTER;
            iv.setLayoutParams(ivLp);
            badge.addView(iv);
        } else {
            View dot = new View(theme.context);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(tintColor);
            dot.setBackground(dotBg);
            FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(theme.dp(8), theme.dp(8));
            dotLp.gravity = Gravity.CENTER;
            dot.setLayoutParams(dotLp);
            badge.addView(dot);
        }
        return badge;
    }

    TextView buildPill(String text, int bgColor, int textColor) {
        TextView pill = new TextView(theme.context);
        pill.setText(text);
        pill.setTextColor(textColor);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
        pill.setTypeface(theme.fontBold);
        pill.setLetterSpacing(0.05f);
        pill.setPadding(theme.dp(7), theme.dp(2), theme.dp(7), theme.dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(theme.dp(8));
        pill.setBackground(bg);
        return pill;
    }

    View addToggleRow(
            LinearLayout card,
            String iconName,
            int iconTint,
            int iconBg,
            String titleText,
            String subtitleText,
            LocketPatchFeature.ToggleMode mode,
            boolean initialChecked,
            ToggleListener listener,
            Runnable onRestartRequired
    ) {
        addDivider(card);

        LinearLayout row = new LinearLayout(theme.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(theme.dp(14), theme.dp(13), theme.dp(14), theme.dp(13));
        if (listener != null) {
            row.setBackground(theme.buildRowRipple());
        }

        View badge = buildIconBadge(iconName, iconTint, iconBg, theme.dp(36), theme.dp(18));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36));
        badgeLp.rightMargin = theme.dp(14);
        badge.setLayoutParams(badgeLp);
        row.addView(badge);

        LinearLayout textCol = new LinearLayout(theme.context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, theme.dp(10), 0);

        LinearLayout titleRow = new LinearLayout(theme.context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(theme.context);
        title.setText(titleText);
        title.setTextColor(listener == null ? LocketTheme.COLOR_WHITE_60 : LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(theme.fontSemibold);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);

        TextView modePill = buildPill(mode.label, mode.bgColor, mode.textColor);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.leftMargin = theme.dp(8);
        modePill.setLayoutParams(pillLp);
        titleRow.addView(modePill);
        textCol.addView(titleRow);

        TextView subtitle = new TextView(theme.context);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(LocketTheme.COLOR_WHITE_60);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setTypeface(theme.fontMedium);
        subtitle.setPadding(0, theme.dp(3), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);

        LocketToggleView toggle = new LocketToggleView(theme.context, initialChecked);
        if (listener == null) {
            toggle.setEnabled(false);
            toggle.setAlpha(0.45f);
        } else {
            toggle.setOnToggleListener(isChecked -> {
                listener.onChanged(isChecked);
                if (mode.needsRestart && onRestartRequired != null) {
                    onRestartRequired.run();
                }
            });
            row.setOnClickListener(v -> toggle.toggle());
        }
        row.addView(toggle);
        card.addView(row);
        return row;
    }

    TextView addActionRow(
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

        LinearLayout row = new LinearLayout(theme.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(theme.dp(14), theme.dp(13), theme.dp(14), theme.dp(13));
        row.setBackground(theme.buildRowRipple());
        row.setOnClickListener(v -> action.run());

        View badge = buildIconBadge(iconName, iconTint, iconBg, theme.dp(36), theme.dp(18));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36));
        badgeLp.rightMargin = theme.dp(14);
        badge.setLayoutParams(badgeLp);
        row.addView(badge);

        LinearLayout textCol = new LinearLayout(theme.context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(theme.context);
        title.setText(titleText);
        title.setTextColor(titleColor);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(theme.fontSemibold);
        textCol.addView(title);

        TextView subtitle = new TextView(theme.context);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(LocketTheme.COLOR_WHITE_60);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setTypeface(theme.fontMedium);
        subtitle.setPadding(0, theme.dp(2), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);
        card.addView(row);
        return subtitle;
    }

    /**
     * Adds a top-level mode-choice row (icon badge + title + mode pill + subtitle + gold value chip),
     * returning the value chip so callers can update its text in place when the picker closes.
     */
    TextView addModeChoiceRow(
            LinearLayout card,
            String iconName,
            int iconTint,
            int iconBg,
            String titleText,
            String subtitleText,
            LocketPatchFeature.ToggleMode mode,
            String initialValueText,
            Runnable onClick
    ) {
        addDivider(card);

        LinearLayout row = new LinearLayout(theme.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(theme.dp(14), theme.dp(13), theme.dp(14), theme.dp(13));
        row.setBackground(theme.buildRowRipple());
        row.setOnClickListener(v -> onClick.run());

        View badge = buildIconBadge(iconName, iconTint, iconBg, theme.dp(36), theme.dp(18));
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(theme.dp(36), theme.dp(36));
        badgeLp.rightMargin = theme.dp(14);
        badge.setLayoutParams(badgeLp);
        row.addView(badge);

        LinearLayout textCol = new LinearLayout(theme.context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, theme.dp(10), 0);

        LinearLayout titleRow = new LinearLayout(theme.context);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = new TextView(theme.context);
        title.setText(titleText);
        title.setTextColor(LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTypeface(theme.fontSemibold);
        title.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        titleRow.addView(title);

        TextView modePill = buildPill(mode.label, mode.bgColor, mode.textColor);
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pillLp.leftMargin = theme.dp(8);
        modePill.setLayoutParams(pillLp);
        titleRow.addView(modePill);
        textCol.addView(titleRow);

        TextView subtitle = new TextView(theme.context);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(LocketTheme.COLOR_WHITE_60);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        subtitle.setTypeface(theme.fontMedium);
        subtitle.setPadding(0, theme.dp(3), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);

        TextView valueChip = new TextView(theme.context);
        valueChip.setText(initialValueText);
        valueChip.setTextColor(LocketTheme.COLOR_GOLD_LIGHT);
        valueChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        valueChip.setTypeface(theme.fontBold);
        valueChip.setPadding(theme.dp(10), theme.dp(5), theme.dp(10), theme.dp(5));
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(LocketTheme.COLOR_GOLD_TINT);
        chipBg.setCornerRadius(theme.dp(10));
        chipBg.setStroke(theme.dp(1), LocketTheme.COLOR_GOLD_STROKE);
        valueChip.setBackground(chipBg);
        row.addView(valueChip);

        card.addView(row);
        return valueChip;
    }

    /**
     * Adds an indented sub-option choice row beneath its parent feature, showing a gold-tinted
     * value chip on the right. Returns the value chip {@link TextView} so callers can refresh it
     * in place after the picker saves a new value.
     */
    TextView addOptionValueRow(
            LinearLayout card,
            String titleText,
            String subtitleText,
            String initialValueText,
            Runnable onClick
    ) {
        addIndentedDivider(card);

        LinearLayout row = new LinearLayout(theme.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(theme.dp(64), theme.dp(10), theme.dp(14), theme.dp(10));
        row.setBackground(theme.buildRowRipple());
        row.setOnClickListener(v -> onClick.run());

        LinearLayout textCol = new LinearLayout(theme.context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, theme.dp(10), 0);

        TextView title = new TextView(theme.context);
        title.setText(titleText);
        title.setTextColor(LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        title.setTypeface(theme.fontSemibold);
        textCol.addView(title);

        TextView subtitle = new TextView(theme.context);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(LocketTheme.COLOR_WHITE_50);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        subtitle.setTypeface(theme.fontMedium);
        subtitle.setPadding(0, theme.dp(2), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);

        TextView valueChip = new TextView(theme.context);
        valueChip.setText(initialValueText);
        valueChip.setTextColor(LocketTheme.COLOR_GOLD_LIGHT);
        valueChip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        valueChip.setTypeface(theme.fontBold);
        valueChip.setPadding(theme.dp(10), theme.dp(5), theme.dp(10), theme.dp(5));
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(LocketTheme.COLOR_GOLD_TINT);
        chipBg.setCornerRadius(theme.dp(10));
        chipBg.setStroke(theme.dp(1), LocketTheme.COLOR_GOLD_STROKE);
        valueChip.setBackground(chipBg);
        row.addView(valueChip);

        card.addView(row);
        return valueChip;
    }

    /** Adds an indented boolean sub-option toggle row beneath its parent feature. */
    View addOptionToggleRow(
            LinearLayout card,
            String titleText,
            String subtitleText,
            boolean initialChecked,
            ToggleListener listener,
            Runnable onRestartRequired
    ) {
        addIndentedDivider(card);

        LinearLayout row = new LinearLayout(theme.context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(theme.dp(64), theme.dp(10), theme.dp(14), theme.dp(10));
        row.setBackground(theme.buildRowRipple());

        LinearLayout textCol = new LinearLayout(theme.context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        textCol.setLayoutParams(new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        textCol.setPadding(0, 0, theme.dp(10), 0);

        TextView title = new TextView(theme.context);
        title.setText(titleText);
        title.setTextColor(LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        title.setTypeface(theme.fontSemibold);
        textCol.addView(title);

        TextView subtitle = new TextView(theme.context);
        subtitle.setText(subtitleText);
        subtitle.setTextColor(LocketTheme.COLOR_WHITE_50);
        subtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        subtitle.setTypeface(theme.fontMedium);
        subtitle.setPadding(0, theme.dp(2), 0, 0);
        textCol.addView(subtitle);

        row.addView(textCol);

        LocketToggleView toggle = new LocketToggleView(theme.context, initialChecked);
        toggle.setOnToggleListener(isChecked -> {
            listener.onChanged(isChecked);
            if (onRestartRequired != null) {
                onRestartRequired.run();
            }
        });
        row.setOnClickListener(v -> toggle.toggle());
        row.addView(toggle);

        card.addView(row);
        return row;
    }

    private void addIndentedDivider(LinearLayout card) {
        if (card.getChildCount() == 0) {
            return;
        }
        View divider = new View(theme.context);
        divider.setBackgroundColor(LocketTheme.COLOR_WHITE_06);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = theme.dp(64);
        lp.rightMargin = theme.dp(16);
        divider.setLayoutParams(lp);
        card.addView(divider);
    }

    private void addDivider(LinearLayout card) {
        if (card.getChildCount() == 0) {
            return;
        }
        View divider = new View(theme.context);
        divider.setBackgroundColor(LocketTheme.COLOR_WHITE_08);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = theme.dp(64);
        lp.rightMargin = theme.dp(16);
        divider.setLayoutParams(lp);
        card.addView(divider);
    }
}
