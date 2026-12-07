// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketMusicSpooferDialog.java
// Java / Android API 26+ / Interactive Now Playing Music Caption Spoofer studio bottom sheet
//
// Upstream concept & attribution (GPL-3.0):
// - k4z3x0r/kazexor-patches (Now Playing custom track spoofer studio UX concept)

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.Locale;

/**
 * Interactive configurator for {@link LocketPatchFeature#MUSIC_CAPTION_SPOOFER}.
 *
 * <p>Stores custom track title, artist, album art URL, and streaming platform badge
 * ({@code spotify}, {@code apple_music}, or {@code youtube_music}) in app-private
 * {@code SharedPreferences} and serializes Locket's exact {@code musicCaptionData} JSON payload
 * bridged into Hermes via {@link LocketPatchesRuntime}.
 */
public final class LocketMusicSpooferDialog extends Dialog {

    static final String PREF_MUSIC_TITLE = "lp_spoof_music_title";
    static final String PREF_MUSIC_ARTIST = "lp_spoof_music_artist";
    static final String PREF_MUSIC_ART_URL = "lp_spoof_music_art_url";
    static final int MAX_FIELD_LEN = 120;
    static final int MAX_URL_LEN = 512;

    private static final String[][] TRACK_PRESETS = {
            {"Die With A Smile", "Lady Gaga, Bruno Mars", "spotify"},
            {"BIRDS OF A FEATHER", "Billie Eilish", "spotify"},
            {"APT.", "ROSE, Bruno Mars", "apple_music"},
            {"Blinding Lights", "The Weeknd", "spotify"},
            {"Night Changes", "One Direction", "apple_music"},
            {"lofi beats to relax/study to", "Lofi Girl", "youtube_music"},
    };

    private static WeakReference<LocketMusicSpooferDialog> activeDialogRef;

    private final Activity hostActivity;
    private final LocketTheme theme;
    private final Runnable onChanged;

    private EditText titleInput;
    private EditText artistInput;
    private EditText artUrlInput;

    public static void show(Activity activity) {
        show(activity, null);
    }

    public static void show(Activity activity, Runnable onChanged) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        LocketMusicSpooferDialog existing = activeDialogRef != null ? activeDialogRef.get() : null;
        if (existing != null
                && existing.isShowing()
                && existing.hostActivity == activity
                && !existing.hostActivity.isFinishing()
                && !existing.hostActivity.isDestroyed()) {
            return;
        }
        if (existing != null) {
            try {
                existing.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
        LocketMusicSpooferDialog dialog = new LocketMusicSpooferDialog(activity, onChanged);
        activeDialogRef = new WeakReference<>(dialog);
        dialog.show();
    }

    /**
     * Builds the JSON payload expected by Locket's {@code setMusicCaptionData(data)} closure, or
     * returns {@code ""} when no title is configured (allowing stock Now Playing fetch to run).
     */
    public static String buildSpoofedMusicCaptionJson() {
        String title = readPref(PREF_MUSIC_TITLE, "").trim();
        if (title.isEmpty()) {
            return "";
        }
        String artist = readPref(PREF_MUSIC_ARTIST, "").trim();
        if (artist.isEmpty()) {
            artist = "Now Playing";
        }
        String artUrl = readPref(PREF_MUSIC_ART_URL, "").trim();
        String provider = normalizeProvider(
                LocketPatchesSettings.getOptionString(LocketPatchOption.MUSIC_SPOOF_PROVIDER)
        );
        try {
            JSONObject obj = new JSONObject();
            obj.put("songTitle", title);
            obj.put("title", title);
            obj.put("artist", artist);
            obj.put("artistName", artist);
            obj.put("provider", provider);
            obj.put("platform", provider);
            obj.put("source", provider);
            if (!artUrl.isEmpty() && (artUrl.startsWith("https://") || artUrl.startsWith("http://"))) {
                obj.put("albumArtUrl", artUrl);
                obj.put("imageUrl", artUrl);
                obj.put("artworkUrl", artUrl);
            }
            return obj.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    static String normalizeProvider(String raw) {
        if (raw == null) {
            return "spotify";
        }
        String clean = raw.trim().toLowerCase(Locale.US);
        if ("apple_music".equals(clean) || "youtube_music".equals(clean)) {
            return clean;
        }
        return "spotify";
    }

    private static String readPref(String key, String fallback) {
        String val = LocketPatchesSettings.getExtraString(key, fallback);
        return val != null ? val : fallback;
    }

    private void savePref(String key, String value) {
        LocketPatchesSettings.setExtraString(hostActivity, key, value != null ? value : "");
    }

    private LocketMusicSpooferDialog(Activity activity, Runnable onChanged) {
        super(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        this.hostActivity = activity;
        this.theme = new LocketTheme(activity);
        this.onChanged = onChanged;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCancelable(true);
        setCanceledOnTouchOutside(true);
        setContentView(buildContentView());
    }

    @Override
    protected void onStart() {
        super.onStart();
        LocketSheetComponents.applyEdgeToEdgeDialogWindow(getWindow(), true);
    }

    @Override
    public void show() {
        if (hostActivity == null || hostActivity.isFinishing() || hostActivity.isDestroyed()) {
            return;
        }
        super.show();
        LocketLifecycle.registerDialog(this);
    }

    @Override
    public void dismiss() {
        LocketLifecycle.unregisterDialog(this);
        try {
            super.dismiss();
        } catch (RuntimeException ignored) {
        }
    }

    private View buildContentView() {
        FrameLayout root = new FrameLayout(hostActivity);
        root.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));
        root.setBackgroundColor(0x99000000);
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismiss();
            }
        });

        LinearLayout sheet = new LinearLayout(hostActivity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(theme.buildSheetBackground());
        sheet.setPadding(theme.dp(20), theme.dp(14), theme.dp(20), theme.dp(24));
        sheet.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Consume clicks inside sheet
            }
        });

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
        );
        root.addView(sheet, lp);

        TextView header = new TextView(hostActivity);
        header.setText("Now Playing Music Spoofer");
        header.setTextColor(LocketTheme.COLOR_WHITE);
        header.setTypeface(theme.fontBold);
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f);
        header.setPadding(0, theme.dp(4), 0, theme.dp(4));
        sheet.addView(header);

        TextView sub = new TextView(hostActivity);
        sub.setText("Tap Now Playing in the caption picker to stamp your custom track. Restart Locket after saving.");
        sub.setTextColor(LocketTheme.COLOR_WHITE_60);
        sub.setTypeface(theme.fontMedium);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        sub.setPadding(0, 0, 0, theme.dp(12));
        sheet.addView(sub);

        ScrollView scroll = new ScrollView(hostActivity);
        LinearLayout form = new LinearLayout(hostActivity);
        form.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(form);
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        titleInput = createField("Song title", readPref(PREF_MUSIC_TITLE, ""), MAX_FIELD_LEN);
        artistInput = createField("Artist name", readPref(PREF_MUSIC_ARTIST, ""), MAX_FIELD_LEN);
        artUrlInput = createField("Album art URL (optional https://...)", readPref(PREF_MUSIC_ART_URL, ""), MAX_URL_LEN);
        form.addView(titleInput);
        form.addView(artistInput);
        form.addView(artUrlInput);

        TextView presetHdr = new TextView(hostActivity);
        presetHdr.setText("Quick presets");
        presetHdr.setTextColor(LocketTheme.COLOR_WHITE_60);
        presetHdr.setTypeface(theme.fontSemibold);
        presetHdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
        presetHdr.setPadding(0, theme.dp(10), 0, theme.dp(6));
        form.addView(presetHdr);

        for (final String[] preset : TRACK_PRESETS) {
            TextView pill = new TextView(hostActivity);
            pill.setText(preset[0] + " \u2014 " + preset[1]);
            pill.setTextColor(LocketTheme.COLOR_WHITE);
            pill.setTypeface(theme.fontMedium);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            pill.setPadding(theme.dp(12), theme.dp(8), theme.dp(12), theme.dp(8));
            GradientDrawable pillBg = new GradientDrawable();
            pillBg.setColor(LocketTheme.COLOR_CARD_BG);
            pillBg.setCornerRadius(theme.dp(10));
            pill.setBackground(pillBg);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            );
            plp.bottomMargin = theme.dp(6);
            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    titleInput.setText(preset[0]);
                    artistInput.setText(preset[1]);
                    LocketPatchesSettings.setOptionString(hostActivity, LocketPatchOption.MUSIC_SPOOF_PROVIDER, preset[2]);
                }
            });
            form.addView(pill, plp);
        }

        LinearLayout actions = new LinearLayout(hostActivity);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, theme.dp(12), 0, 0);

        TextView clearBtn = createActionButton("Clear", LocketTheme.COLOR_CARD_BG, LocketTheme.COLOR_WHITE);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                savePref(PREF_MUSIC_TITLE, "");
                savePref(PREF_MUSIC_ARTIST, "");
                savePref(PREF_MUSIC_ART_URL, "");
                LocketPatchesSettings.markPendingRestart();
                Toast.makeText(hostActivity, "Spoofed track cleared (restart to apply)", Toast.LENGTH_SHORT).show();
                if (onChanged != null) {
                    onChanged.run();
                }
                dismiss();
            }
        });

        TextView saveBtn = createActionButton("Save Track", LocketTheme.COLOR_GOLD, 0xFF101010);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String title = titleInput.getText().toString().trim();
                String artist = artistInput.getText().toString().trim();
                String artUrl = artUrlInput.getText().toString().trim();
                savePref(PREF_MUSIC_TITLE, title);
                savePref(PREF_MUSIC_ARTIST, artist);
                savePref(PREF_MUSIC_ART_URL, artUrl);
                LocketPatchesSettings.markPendingRestart();
                Toast.makeText(
                        hostActivity,
                        title.isEmpty() ? "Cleared spoofed track" : "Saved spoofed track (restart to apply)",
                        Toast.LENGTH_SHORT
                ).show();
                if (onChanged != null) {
                    onChanged.run();
                }
                dismiss();
            }
        });

        LinearLayout.LayoutParams blp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        blp1.rightMargin = theme.dp(8);
        actions.addView(clearBtn, blp1);
        actions.addView(saveBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        form.addView(actions);

        return root;
    }

    private EditText createField(String hint, String value, int maxLen) {
        EditText edit = new EditText(hostActivity);
        edit.setHint(hint);
        edit.setText(value);
        edit.setSingleLine(true);
        edit.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLen)});
        edit.setTextColor(LocketTheme.COLOR_WHITE);
        edit.setHintTextColor(LocketTheme.COLOR_WHITE_50);
        edit.setTypeface(theme.fontMedium);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        edit.setPadding(theme.dp(12), theme.dp(10), theme.dp(12), theme.dp(10));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(LocketTheme.COLOR_CARD_BG);
        bg.setCornerRadius(theme.dp(10));
        edit.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        lp.bottomMargin = theme.dp(8);
        edit.setLayoutParams(lp);
        return edit;
    }

    private TextView createActionButton(String label, int bgColor, int fgColor) {
        TextView btn = new TextView(hostActivity);
        btn.setText(label);
        btn.setTextColor(fgColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(theme.dp(12), theme.dp(11), theme.dp(12), theme.dp(11));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(theme.dp(12));
        btn.setBackground(bg);
        return btn;
    }
}
