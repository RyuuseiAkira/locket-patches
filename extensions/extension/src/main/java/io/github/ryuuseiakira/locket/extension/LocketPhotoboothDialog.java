// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPhotoboothDialog.java
// Java / Android API 26+ / Interactive Photobooth Collage (2x2, 1x2, 4-Strip, Polaroid Duo) Studio

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.app.Dialog;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ExifInterface;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Built-in Photobooth &amp; Collage Studio for Locket (100% non-root).
 *
 * <p>Picks 2–4 photos via {@link LocketResultActivity} ({@code ACTION_OPEN_DOCUMENT}), composites
 * them into a crisp 1:1 square ({@code 1440x1440}) collage (2x2 Grid, 1x2 Split, 4-Photo Film
 * Strip, or Polaroid Duo), optionally applies the active live filter + Retro Date Stamp, and
 * exports straight into {@code DCIM/Locket} so it appears first in Locket's Gallery picker.
 *
 * <p>Adapted from {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
@SuppressWarnings("unused")
final class LocketPhotoboothDialog extends Dialog {

    static final String LAYOUT_GRID_2X2 = "grid_2x2";
    static final String LAYOUT_SPLIT_1X2 = "split_1x2";
    static final String LAYOUT_STRIP_4 = "strip_4";
    static final String LAYOUT_POLAROID_DUO = "polaroid_duo";

    static final String THEME_WHITE = "white";
    static final String THEME_BLACK = "black";
    static final String THEME_CREAM = "cream";
    static final String THEME_PINK = "pink";

    private static final int EXPORT_SIZE_PX = 1440;
    private static final int PREVIEW_SIZE_PX = 640;
    private static final long MAX_STAGED_FILE_BYTES = 25L * 1024L * 1024L;
    private static final String STAGED_CACHE_DIR = "lp_photobooth";

    private static final ExecutorService PREVIEW_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LocketPhotoboothPreview");
        t.setDaemon(true);
        return t;
    });

    private final Activity hostActivity;
    private final LocketTheme theme;
    private final LocketSheetComponents ui;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicInteger previewGen = new AtomicInteger(0);

    private final Object stageLock = new Object();
    private final List<Uri> pickedUris = new ArrayList<>();
    private final List<File> stagedFiles = new ArrayList<>();
    private volatile CountDownLatch stagingLatch;
    private final List<TextView> layoutChipViews = new ArrayList<>();
    private final List<String> layoutChipValues = new ArrayList<>();
    private final List<TextView> themeChipViews = new ArrayList<>();
    private final List<String> themeChipValues = new ArrayList<>();
    private String selectedLayout = LAYOUT_GRID_2X2;
    private String selectedTheme = THEME_WHITE;
    private final boolean applyActiveFilter = true;

    private View backdropView;
    private View sheetContainer;
    private ImageView previewImageView;
    private TextView statusLabel;
    private TextView exportButton;
    private Bitmap previewBitmap;

    /** Static launcher guarding activity lifecycle for Settings and external callers. */
    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        new LocketPhotoboothDialog(activity, new LocketTheme(activity)).show();
    }

    LocketPhotoboothDialog(Activity activity, LocketTheme theme) {
        super(activity, android.R.style.Theme_Translucent_NoTitleBar);
        this.hostActivity = activity;
        this.theme = theme != null ? theme : new LocketTheme(activity);
        this.ui = new LocketSheetComponents(this.theme);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setCanceledOnTouchOutside(true);
        cleanupOrphanStagedDirAsync(activity.getCacheDir());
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
        LocketSheetComponents.applyBottomSheetWindowInsets(
                getWindow(), backdropView, sheetContainer, theme.dp(32), theme.dp(12), false);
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
        if (previewBitmap == null || previewBitmap.isRecycled()) {
            renderPreviewAsync();
        }
    }

    @Override
    public void dismiss() {
        previewGen.incrementAndGet();
        if (previewImageView != null) {
            previewImageView.setImageDrawable(null);
        }
        super.dismiss();
        if (previewBitmap != null && !previewBitmap.isRecycled()) {
            previewBitmap.recycle();
        }
        previewBitmap = null;
        clearStagedFilesAsync();
    }

    private void clearStagedFilesAsync() {
        final List<File> toDelete;
        synchronized (stageLock) {
            toDelete = new ArrayList<>(stagedFiles);
            stagedFiles.clear();
        }
        if (toDelete.isEmpty()) {
            return;
        }
        PREVIEW_EXECUTOR.execute(() -> {
            for (File f : toDelete) {
                if (f != null && f.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        });
    }

    private static void cleanupOrphanStagedDirAsync(final File cacheDir) {
        if (cacheDir == null) {
            return;
        }
        PREVIEW_EXECUTOR.execute(() -> {
            File dir = new File(cacheDir, STAGED_CACHE_DIR);
            if (!dir.isDirectory()) {
                return;
            }
            File[] children = dir.listFiles();
            if (children == null) {
                return;
            }
            for (File f : children) {
                if (f != null && f.isFile()) {
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                }
            }
        });
    }

    private void buildUi() {
        FrameLayout backdrop = new FrameLayout(hostActivity);
        backdrop.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        backdrop.setOnClickListener(v -> dismiss());
        this.backdropView = backdrop;

        LinearLayout sheet = new LinearLayout(hostActivity);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setClickable(true);
        sheet.setBackground(theme.buildSheetBackground());
        FrameLayout.LayoutParams sheetLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        sheetLp.gravity = Gravity.BOTTOM;
        sheetLp.topMargin = theme.dp(64);
        sheet.setLayoutParams(sheetLp);
        this.sheetContainer = sheet;

        sheet.addView(ui.buildGrabber());

        LinearLayout header = new LinearLayout(hostActivity);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(theme.dp(20), theme.dp(8), theme.dp(16), theme.dp(8));

        TextView title = new TextView(hostActivity);
        title.setText(LocketI18n.t("Photobooth & Collage Studio", "Studio Gh\u00E9p \u1EA2nh Photobooth"));
        title.setTextColor(LocketTheme.COLOR_WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setTypeface(theme.fontBold);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(title);

        View closeBtn = ui.buildIconBadge(
                "ic_close_v2", LocketTheme.COLOR_WHITE, LocketTheme.COLOR_WHITE_08, theme.dp(32), theme.dp(15));
        closeBtn.setOnClickListener(v -> dismiss());
        header.addView(closeBtn);
        sheet.addView(header);

        ScrollView scroll = new ScrollView(hostActivity);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(hostActivity);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(theme.dp(16), theme.dp(4), theme.dp(16), theme.dp(28));

        // Preview card
        LinearLayout previewCard = ui.buildCard();
        previewCard.setPadding(theme.dp(14), theme.dp(14), theme.dp(14), theme.dp(14));
        previewCard.setGravity(Gravity.CENTER_HORIZONTAL);

        int previewSide = theme.dp(240);
        previewImageView = new ImageView(hostActivity);
        previewImageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        previewImageView.setBackground(theme.buildSubCardBackground());
        previewCard.addView(previewImageView, new LinearLayout.LayoutParams(previewSide, previewSide));

        statusLabel = new TextView(hostActivity);
        statusLabel.setText(LocketI18n.t(
                "Pick 2\u20134 gallery photos to craft a crisp 1:1 (1440\u00D71440) collage ready for Locket",
                "Ch\u1ECDn 2\u20134 \u1EA3nh t\u1EEB th\u01B0 vi\u1EC7n \u0111\u1EC3 t\u1EA1o \u1EA3nh gh\u00E9p vu\u00F4ng 1:1 (1440\u00D71440) s\u1EB5n s\u00E0ng \u0111\u0103ng Locket"
        ));
        statusLabel.setTextColor(LocketTheme.COLOR_WHITE_60);
        statusLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        statusLabel.setTypeface(theme.fontMedium);
        statusLabel.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = theme.dp(10);
        previewCard.addView(statusLabel, stLp);

        TextView pickBtn = buildButton(
                LocketI18n.t("Pick 2\u20134 Photos from Gallery", "Ch\u1ECDn \u1EA3nh t\u1EEB th\u01B0 vi\u1EC7n (2\u20134 \u1EA3nh)"),
                LocketTheme.COLOR_WHITE,
                LocketTheme.COLOR_WHITE_08
        );
        pickBtn.setOnClickListener(v -> launchPhotoPicker());
        LinearLayout.LayoutParams pkLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pkLp.topMargin = theme.dp(10);
        previewCard.addView(pickBtn, pkLp);

        content.addView(previewCard);

        // Layout picker
        LinearLayout layoutCard = ui.buildCard();
        layoutCard.setPadding(theme.dp(12), theme.dp(12), theme.dp(12), theme.dp(8));
        addChipRow(layoutCard,
                new String[]{
                        LocketI18n.t("2\u00D72 Grid", "L\u01B0\u1EDBi 2\u00D72"),
                        LocketI18n.t("1\u00D72 Split", "\u0110\u00F4i 1\u00D72"),
                        LocketI18n.t("4-Strip", "D\u1EA3i 4 \u1EA3nh"),
                        LocketI18n.t("Polaroid Duo", "Polaroid \u0110\u00F4i"),
                },
                new String[]{LAYOUT_GRID_2X2, LAYOUT_SPLIT_1X2, LAYOUT_STRIP_4, LAYOUT_POLAROID_DUO},
                true
        );
        ui.addSection(content, LocketI18n.t("COLLAGE LAYOUT", "B\u1ED0 C\u1EE4C GH\u00C9P \u1EA2NH"), layoutCard);

        // Frame theme picker
        LinearLayout themeCard = ui.buildCard();
        themeCard.setPadding(theme.dp(12), theme.dp(12), theme.dp(12), theme.dp(8));
        addChipRow(themeCard,
                new String[]{
                        LocketI18n.t("Classic White", "Tr\u1EAFng Classic"),
                        LocketI18n.t("Darkroom Black", "\u0110en Darkroom"),
                        LocketI18n.t("Cream Film", "Kem Film"),
                        LocketI18n.t("Pastel Pink", "H\u1ED3ng Pastel"),
                },
                new String[]{THEME_WHITE, THEME_BLACK, THEME_CREAM, THEME_PINK},
                false
        );
        ui.addSection(content, LocketI18n.t("FRAME PALETTE", "M\u00C0U KHUNG PHOTOBOOTH"), themeCard);

        // Export CTA
        exportButton = buildButton(
                LocketI18n.t("Save 1440px Collage to DCIM/Locket", "L\u01B0u \u1EA3nh gh\u00E9p 1440px v\u00E0o DCIM/Locket"),
                0xFF121212,
                LocketTheme.COLOR_GOLD
        );
        exportButton.setOnClickListener(v -> exportCollageAsync());
        LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        exLp.topMargin = theme.dp(16);
        content.addView(exportButton, exLp);

        scroll.addView(content);
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        backdrop.addView(sheet);
        setContentView(backdrop);
    }

    private void addChipRow(LinearLayout parent, String[] labels, String[] values, final boolean isLayout) {
        for (int i = 0; i < labels.length; i += 2) {
            LinearLayout row = new LinearLayout(hostActivity);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2 && (i + c) < labels.length; c++) {
                final String val = values[i + c];
                TextView chip = new TextView(hostActivity);
                chip.setText(labels[i + c]);
                chip.setTextColor(LocketTheme.COLOR_WHITE);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                chip.setTypeface(theme.fontSemibold);
                chip.setGravity(Gravity.CENTER);
                chip.setPadding(theme.dp(10), theme.dp(9), theme.dp(10), theme.dp(9));
                chip.setBackground(theme.buildValueChipBackground());
                chip.setOnClickListener(v -> {
                    if (isLayout) {
                        selectedLayout = val;
                    } else {
                        selectedTheme = val;
                    }
                    refreshChipHighlights();
                    renderPreviewAsync();
                });
                if (isLayout) {
                    layoutChipViews.add(chip);
                    layoutChipValues.add(val);
                } else {
                    themeChipViews.add(chip);
                    themeChipValues.add(val);
                }
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (c == 0) {
                    cp.rightMargin = theme.dp(6);
                }
                cp.bottomMargin = theme.dp(6);
                row.addView(chip, cp);
            }
            parent.addView(row);
        }
        refreshChipHighlights();
    }

    private void refreshChipHighlights() {
        applyChipStyles(layoutChipViews, layoutChipValues, selectedLayout);
        applyChipStyles(themeChipViews, themeChipValues, selectedTheme);
    }

    private void applyChipStyles(List<TextView> views, List<String> vals, String activeVal) {
        for (int i = 0; i < views.size() && i < vals.size(); i++) {
            TextView tv = views.get(i);
            boolean active = activeVal != null && activeVal.equals(vals.get(i));
            if (active) {
                GradientDrawable bg = new GradientDrawable();
                bg.setColor(LocketTheme.COLOR_GOLD_TINT);
                bg.setCornerRadius(theme.dp(10));
                bg.setStroke(Math.max(2, theme.dp(2)), LocketTheme.COLOR_GOLD);
                tv.setBackground(bg);
                tv.setTextColor(LocketTheme.COLOR_GOLD);
                tv.setTypeface(theme.fontBold);
            } else {
                tv.setBackground(theme.buildValueChipBackground());
                tv.setTextColor(LocketTheme.COLOR_WHITE);
                tv.setTypeface(theme.fontSemibold);
            }
        }
    }

    private TextView buildButton(String label, int textColor, int bgColor) {
        TextView btn = new TextView(hostActivity);
        btn.setText(label);
        btn.setTextColor(textColor);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        btn.setTypeface(theme.fontBold);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(theme.dp(14), theme.dp(12), theme.dp(14), theme.dp(12));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(bgColor);
        bg.setCornerRadius(theme.dp(14));
        btn.setBackground(bg);
        return btn;
    }

    private void launchPhotoPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        LocketResultActivity.launch(hostActivity, intent, (resultCode, data) -> {
            if (resultCode != Activity.RESULT_OK || data == null) {
                return;
            }
            pickedUris.clear();
            clearStagedFilesAsync();
            if (data.getClipData() != null) {
                int count = Math.min(4, data.getClipData().getItemCount());
                for (int i = 0; i < count; i++) {
                    Uri u = data.getClipData().getItemAt(i).getUri();
                    if (u != null) {
                        pickedUris.add(u);
                    }
                }
            } else if (data.getData() != null) {
                pickedUris.add(data.getData());
            }
            // Capture lightweight ParcelFileDescriptors synchronously (<1ms each) while
            // LocketResultActivity's transient SAF read grants are active, then stream bytes into
            // app-private cache on PREVIEW_EXECUTOR so exports never hit SecurityException or ANR.
            stagePickedUrisOffUiThread(new ArrayList<>(pickedUris));
            statusLabel.setText(LocketI18n.t(
                    "Selected " + pickedUris.size() + " photo(s)  \u2022  Layout: " + selectedLayout,
                    "\u0110\u00E3 ch\u1ECDn " + pickedUris.size() + " \u1EA3nh  \u2022  B\u1ED1 c\u1EE5c: " + selectedLayout
            ));
            renderPreviewAsync();
        });
    }

    private void stagePickedUrisOffUiThread(List<Uri> uris) {
        if (uris.isEmpty()) {
            return;
        }
        ContentResolver cr = hostActivity.getContentResolver();
        final List<ParcelFileDescriptor> detachedFds = new ArrayList<>(uris.size());
        for (Uri uri : uris) {
            if (uri == null) {
                continue;
            }
            try {
                cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Throwable ignored) {
            }
            try {
                ParcelFileDescriptor pfd = cr.openFileDescriptor(uri, "r");
                if (pfd != null) {
                    detachedFds.add(pfd);
                }
            } catch (Throwable t) {
                LocketPatchesLogger.warn("Photobooth", "Open picked URI descriptor failed: " + t.getMessage());
            }
        }
        if (detachedFds.isEmpty()) {
            return;
        }
        final File cacheDir = hostActivity.getCacheDir();
        final CountDownLatch latch = new CountDownLatch(1);
        stagingLatch = latch;
        PREVIEW_EXECUTOR.execute(() -> {
            List<File> written = new ArrayList<>(detachedFds.size());
            try {
                File dir = new File(cacheDir, STAGED_CACHE_DIR);
                if (!dir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                }
                byte[] buf = new byte[16 * 1024];
                long stamp = System.currentTimeMillis();
                for (int i = 0; i < detachedFds.size(); i++) {
                    ParcelFileDescriptor pfd = detachedFds.get(i);
                    File dst = new File(dir, "slot_" + i + "_" + stamp + ".img");
                    long copied = 0L;
                    boolean ok = false;
                    try (InputStream in = new FileInputStream(pfd.getFileDescriptor());
                         OutputStream out = new FileOutputStream(dst)) {
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            copied += n;
                            if (copied > MAX_STAGED_FILE_BYTES) {
                                LocketPatchesLogger.warn("Photobooth", "Skipped oversized image (>25MB)");
                                copied = -1L;
                                break;
                            }
                            out.write(buf, 0, n);
                        }
                        ok = copied > 0L;
                    } catch (Throwable t) {
                        LocketPatchesLogger.warn("Photobooth", "Stage URI copy failed: " + t.getMessage());
                    } finally {
                        try {
                            pfd.close();
                        } catch (Throwable ignored) {
                        }
                    }
                    if (ok && dst.length() > 0L) {
                        written.add(dst);
                    } else if (dst.exists()) {
                        //noinspection ResultOfMethodCallIgnored
                        dst.delete();
                    }
                }
                synchronized (stageLock) {
                    stagedFiles.clear();
                    stagedFiles.addAll(written);
                }
            } finally {
                for (ParcelFileDescriptor pfd : detachedFds) {
                    try {
                        pfd.close();
                    } catch (Throwable ignored) {
                    }
                }
                latch.countDown();
            }
        });
    }

    private void awaitStagingQuietly() {
        CountDownLatch latch = stagingLatch;
        if (latch == null) {
            return;
        }
        try {
            latch.await(8L, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private List<File> snapshotStagedFiles() {
        synchronized (stageLock) {
            return new ArrayList<>(stagedFiles);
        }
    }

    private void renderPreviewAsync() {
        final int gen = previewGen.incrementAndGet();
        final List<Uri> urisCopy = new ArrayList<>(pickedUris);
        final String layout = selectedLayout;
        final String frameTheme = selectedTheme;
        PREVIEW_EXECUTOR.execute(() -> {
            if (gen != previewGen.get() || hostActivity.isFinishing() || hostActivity.isDestroyed()) {
                return;
            }
            List<File> filesCopy = snapshotStagedFiles();
            List<Bitmap> loaded = decodeSources(filesCopy, urisCopy, PREVIEW_SIZE_PX / 2);
            List<Bitmap> graded = new ArrayList<>(loaded.size());
            try {
                if (gen != previewGen.get() || hostActivity.isFinishing() || hostActivity.isDestroyed()) {
                    return;
                }
                for (Bitmap src : loaded) {
                    Bitmap proc = applyActiveFilter
                            ? LocketPhotoProcessor.applyExternalEffectsIfEnabled(src)
                            : src;
                    graded.add(proc != null ? proc : src);
                }
                final Bitmap rendered = renderCollageBitmap(graded, PREVIEW_SIZE_PX, layout, frameTheme);
                mainHandler.post(() -> {
                    if (hostActivity.isFinishing() || hostActivity.isDestroyed() || !isShowing() || gen != previewGen.get()) {
                        if (rendered != null && !rendered.isRecycled()) {
                            rendered.recycle();
                        }
                        return;
                    }
                    Bitmap old = previewBitmap;
                    previewBitmap = rendered;
                    if (previewImageView != null) {
                        previewImageView.setImageBitmap(rendered);
                    }
                    if (old != null && old != rendered && !old.isRecycled()) {
                        old.recycle();
                    }
                });
            } catch (Throwable t) {
                LocketPatchesLogger.warn("Photobooth", "Preview render failed: " + t.getMessage());
            } finally {
                recycleDerivedBitmaps(graded, loaded);
                recycleAll(loaded);
            }
        });
    }

    private void exportCollageAsync() {
        if (pickedUris.isEmpty() && snapshotStagedFiles().isEmpty()) {
            Toast.makeText(
                    hostActivity,
                    LocketI18n.t("Pick 1\u20134 photos first!", "H\u00E3y ch\u1ECDn \u00EDt nh\u1EA5t 1\u20134 \u1EA3nh tr\u01B0\u1EDBc khi l\u01B0u!"),
                    Toast.LENGTH_SHORT
            ).show();
            return;
        }
        exportButton.setEnabled(false);
        exportButton.setAlpha(0.5f);
        final List<Uri> urisCopy = new ArrayList<>(pickedUris);
        final String layout = selectedLayout;
        final String frameTheme = selectedTheme;
        new Thread(() -> {
            awaitStagingQuietly();
            List<File> filesCopy = snapshotStagedFiles();
            List<Bitmap> loaded = decodeSources(filesCopy, urisCopy, EXPORT_SIZE_PX);
            List<Bitmap> graded = new ArrayList<>(loaded.size());
            Bitmap rendered = null;
            try {
                // Apply optional camera filter / Pro-Mist ONLY to individual slot photos so the
                // Polaroid border stays crisp and un-tinted with zero duplicate footer date stamp.
                for (Bitmap src : loaded) {
                    Bitmap proc = applyActiveFilter
                            ? LocketPhotoProcessor.applyExternalEffectsIfEnabled(src)
                            : src;
                    graded.add(proc != null ? proc : src);
                }
                rendered = renderCollageBitmap(graded, EXPORT_SIZE_PX, layout, frameTheme);
                final boolean ok = saveCollageToGallery(rendered);
                mainHandler.post(() -> {
                    if (!hostActivity.isFinishing() && !hostActivity.isDestroyed()) {
                        exportButton.setEnabled(true);
                        exportButton.setAlpha(1f);
                        Toast.makeText(
                                hostActivity,
                                ok
                                        ? LocketI18n.t(
                                        "Saved Photobooth collage to DCIM/Locket! Ready in Locket Gallery.",
                                        "\u0110\u00E3 l\u01B0u \u1EA3nh Photobooth v\u00E0o DCIM/Locket! M\u1EDF Th\u01B0 vi\u1EC7n Locket \u0111\u1EC3 \u0111\u0103ng ngay.")
                                        : LocketI18n.t("Failed to save collage.", "Kh\u00F4ng th\u1EC3 l\u01B0u \u1EA3nh gh\u00E9p."),
                                Toast.LENGTH_LONG
                        ).show();
                    }
                });
            } catch (Throwable t) {
                LocketPatchesLogger.warn("Photobooth", "Export failed: " + t.getMessage());
                mainHandler.post(() -> {
                    if (!hostActivity.isFinishing() && !hostActivity.isDestroyed()) {
                        exportButton.setEnabled(true);
                        exportButton.setAlpha(1f);
                        Toast.makeText(
                                hostActivity,
                                LocketI18n.t("Failed to save collage.", "Kh\u00F4ng th\u1EC3 l\u01B0u \u1EA3nh gh\u00E9p."),
                                Toast.LENGTH_LONG
                        ).show();
                    }
                });
            } finally {
                if (rendered != null && !rendered.isRecycled()) {
                    rendered.recycle();
                }
                recycleDerivedBitmaps(graded, loaded);
                recycleAll(loaded);
            }
        }, "LocketPhotoboothExport").start();
    }

    private static void recycleDerivedBitmaps(List<Bitmap> derived, List<Bitmap> originals) {
        for (int i = 0; i < derived.size(); i++) {
            Bitmap g = derived.get(i);
            Bitmap orig = i < originals.size() ? originals.get(i) : null;
            if (g != null && g != orig && !g.isRecycled()) {
                g.recycle();
            }
        }
    }

    private List<Bitmap> decodeSources(List<File> files, List<Uri> fallbackUris, int maxSide) {
        if (files != null && !files.isEmpty()) {
            List<Bitmap> list = new ArrayList<>(files.size());
            for (File f : files) {
                Bitmap oriented = decodeFileOriented(f, maxSide);
                if (oriented != null) {
                    list.add(oriented);
                }
            }
            if (!list.isEmpty()) {
                return list;
            }
        }
        return decodeUris(fallbackUris, maxSide);
    }

    static Bitmap decodeFileOriented(File file, int maxSide) {
        if (file == null || !file.isFile()) {
            return null;
        }
        try {
            String path = file.getAbsolutePath();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int exifOrientation = ExifInterface.ORIENTATION_NORMAL;
            try {
                exifOrientation = new ExifInterface(path).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                );
            } catch (Throwable ignored) {
            }
            int safeMaxSide = Math.max(64, maxSide);
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while ((maxDim / (sample * 2)) >= safeMaxSide) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap raw = BitmapFactory.decodeFile(path, opts);
            return applyExifMatrix(raw, exifOrientation);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private List<Bitmap> decodeUris(List<Uri> uris, int maxSide) {
        List<Bitmap> list = new ArrayList<>();
        ContentResolver cr = hostActivity.getContentResolver();
        for (Uri uri : uris) {
            Bitmap oriented = decodeUriOriented(cr, uri, maxSide);
            if (oriented != null) {
                list.add(oriented);
            }
        }
        return list;
    }

    static Bitmap decodeUriOriented(ContentResolver cr, Uri uri, int maxSide) {
        if (cr == null || uri == null) {
            return null;
        }
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream is = cr.openInputStream(uri)) {
                if (is == null) {
                    return null;
                }
                BitmapFactory.decodeStream(is, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int exifOrientation = ExifInterface.ORIENTATION_NORMAL;
            try (InputStream exifStream = cr.openInputStream(uri)) {
                if (exifStream != null) {
                    exifOrientation = new ExifInterface(exifStream).getAttributeInt(
                            ExifInterface.TAG_ORIENTATION,
                            ExifInterface.ORIENTATION_NORMAL
                    );
                }
            } catch (Throwable ignored) {
                // Fall back to ORIENTATION_NORMAL if provider stream lacks EXIF metadata.
            }
            int safeMaxSide = Math.max(64, maxSide);
            int maxDim = Math.max(bounds.outWidth, bounds.outHeight);
            int sample = 1;
            while ((maxDim / (sample * 2)) >= safeMaxSide) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap raw;
            try (InputStream is = cr.openInputStream(uri)) {
                if (is == null) {
                    return null;
                }
                raw = BitmapFactory.decodeStream(is, null, opts);
            }
            return applyExifMatrix(raw, exifOrientation);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Bitmap applyExifMatrix(Bitmap raw, int exifOrientation) {
        if (raw == null) {
            return null;
        }
        Matrix matrix = new Matrix();
        switch (exifOrientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.setScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.setRotate(180f);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.setScale(1f, -1f);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.setRotate(90f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.setRotate(90f);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.setRotate(270f);
                matrix.postScale(-1f, 1f);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.setRotate(270f);
                break;
            default:
                return raw;
        }
        Bitmap rotated = Bitmap.createBitmap(raw, 0, 0, raw.getWidth(), raw.getHeight(), matrix, true);
        if (rotated != raw && !raw.isRecycled()) {
            raw.recycle();
        }
        return rotated;
    }

    /** Renders a square 1:1 Photobooth bitmap with authentic margins, center-crop cells &amp; footer caption. */
    static Bitmap renderCollageBitmap(List<Bitmap> photos, int size, String layout, String themeId) {
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(out);

        int bgColor;
        int inkColor;
        int cellPlaceholder;
        if (THEME_BLACK.equals(themeId)) {
            bgColor = 0xFF101013;
            inkColor = 0xCCFFFFFF;
            cellPlaceholder = 0xFF202026;
        } else if (THEME_CREAM.equals(themeId)) {
            bgColor = 0xFFF5EFE2;
            inkColor = 0xCC3B332B;
            cellPlaceholder = 0xFFE5DDD0;
        } else if (THEME_PINK.equals(themeId)) {
            bgColor = 0xFFFCE8EE;
            inkColor = 0xCC5C2D3C;
            cellPlaceholder = 0xFFF0D0DA;
        } else {
            bgColor = 0xFFFAF9F6;
            inkColor = 0xCC222226;
            cellPlaceholder = 0xFFE6E4DF;
        }
        canvas.drawColor(bgColor);

        float pad = size * 0.055f;
        float gap = size * 0.024f;
        float footerH = size * 0.105f;
        float contentW = size - pad * 2f;
        float contentH = size - pad - footerH;

        List<RectF> slots = computeCollageSlots(layout, pad, contentW, contentH, gap);
        Paint cellPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Paint phPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        phPaint.setColor(cellPlaceholder);
        Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(Math.max(1.5f, size * 0.002f));
        borderPaint.setColor(THEME_BLACK.equals(themeId) ? 0x26FFFFFF : 0x1E000000);

        for (int i = 0; i < slots.size(); i++) {
            RectF dst = slots.get(i);
            canvas.drawRect(dst, phPaint);
            if (photos != null && !photos.isEmpty()) {
                int photoIdx = LAYOUT_STRIP_4.equals(layout)
                        ? ((i % 4) % photos.size())
                        : (i % photos.size());
                Bitmap src = photos.get(photoIdx);
                if (src != null && !src.isRecycled()) {
                    Rect srcRect = computeCenterCropRect(src.getWidth(), src.getHeight(), dst.width() / Math.max(1f, dst.height()));
                    canvas.drawBitmap(src, srcRect, dst, cellPaint);
                }
            }
            canvas.drawRect(dst, borderPaint);
        }

        Paint footerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        footerPaint.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        footerPaint.setColor(inkColor);
        footerPaint.setTextSize(Math.max(14f, size * 0.025f));
        footerPaint.setTextAlign(Paint.Align.CENTER);
        footerPaint.setLetterSpacing(0.16f);
        String dateText = LocketPhotoProcessor.formatRetroDate(
                System.currentTimeMillis(),
                LocketPhotoProcessor.STAMP_MINIMAL_WHITE,
                TimeZone.getDefault()
        );
        canvas.drawText("LOCKET PHOTOBOOTH  \u2022  " + dateText, size * 0.5f, size - footerH * 0.38f, footerPaint);
        return out;
    }

    static List<RectF> computeCollageSlots(String layout, float pad, float w, float h, float gap) {
        List<RectF> slots = new ArrayList<>();
        if (LAYOUT_SPLIT_1X2.equals(layout)) {
            float cellW = (w - gap) * 0.5f;
            slots.add(new RectF(pad, pad, pad + cellW, pad + h));
            slots.add(new RectF(pad + cellW + gap, pad, pad + w, pad + h));
        } else if (LAYOUT_STRIP_4.equals(layout)) {
            float stripW = w * 0.44f;
            float stripGap = w * 0.06f;
            float leftX = pad + (w - stripW * 2f - stripGap) * 0.5f;
            float rightX = leftX + stripW + stripGap;
            float cellH = (h - gap * 3f) * 0.25f;
            for (int r = 0; r < 4; r++) {
                float top = pad + r * (cellH + gap);
                slots.add(new RectF(leftX, top, leftX + stripW, top + cellH));
            }
            for (int r = 0; r < 4; r++) {
                float top = pad + r * (cellH + gap);
                slots.add(new RectF(rightX, top, rightX + stripW, top + cellH));
            }
        } else if (LAYOUT_POLAROID_DUO.equals(layout)) {
            float cellW = (w - gap * 1.4f) * 0.5f;
            float cellH = Math.min(h * 0.84f, cellW * 1.25f);
            float top = pad + (h - cellH) * 0.35f;
            slots.add(new RectF(pad, top, pad + cellW, top + cellH));
            slots.add(new RectF(pad + cellW + gap * 1.4f, top, pad + w, top + cellH));
        } else {
            float cellW = (w - gap) * 0.5f;
            float cellH = (h - gap) * 0.5f;
            slots.add(new RectF(pad, pad, pad + cellW, pad + cellH));
            slots.add(new RectF(pad + cellW + gap, pad, pad + w, pad + cellH));
            slots.add(new RectF(pad, pad + cellH + gap, pad + cellW, pad + h));
            slots.add(new RectF(pad + cellW + gap, pad + cellH + gap, pad + w, pad + h));
        }
        return slots;
    }

    private static Rect computeCenterCropRect(int srcW, int srcH, float dstAspect) {
        float srcAspect = srcW / (float) Math.max(1, srcH);
        if (srcAspect > dstAspect) {
            int cropW = Math.max(1, Math.round(srcH * dstAspect));
            int left = (srcW - cropW) / 2;
            return new Rect(left, 0, left + cropW, srcH);
        }
        int cropH = Math.max(1, Math.round(srcW / Math.max(0.01f, dstAspect)));
        int top = (srcH - cropH) / 2;
        return new Rect(0, top, srcW, top + cropH);
    }

    private boolean saveCollageToGallery(Bitmap bmp) throws IOException {
        String ts = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
        String name = "Locket_Photobooth_" + ts + ".jpg";
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver cr = hostActivity.getContentResolver();
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Images.Media.DISPLAY_NAME, name);
            cv.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
            cv.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Locket");
            cv.put(MediaStore.Images.Media.IS_PENDING, 1);
            Uri uri = cr.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) {
                return false;
            }
            boolean committed = false;
            try {
                try (OutputStream out = cr.openOutputStream(uri)) {
                    if (out == null) {
                        return false;
                    }
                    boolean compressed = bmp.compress(Bitmap.CompressFormat.JPEG, 94, out);
                    if (!compressed) {
                        return false;
                    }
                    out.flush();
                }
                ContentValues done = new ContentValues();
                done.put(MediaStore.Images.Media.IS_PENDING, 0);
                cr.update(uri, done, null, null);
                committed = true;
                return true;
            } finally {
                if (!committed) {
                    try {
                        cr.delete(uri, null, null);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        @SuppressWarnings("deprecation")
        File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Locket");
        if (!dir.exists() && !dir.mkdirs()) {
            return false;
        }
        File outFile = new File(dir, name);
        boolean compressed;
        try (FileOutputStream fos = new FileOutputStream(outFile)) {
            compressed = bmp.compress(Bitmap.CompressFormat.JPEG, 94, fos);
            fos.flush();
        }
        if (!compressed) {
            //noinspection ResultOfMethodCallIgnored
            outFile.delete();
            return false;
        }
        MediaScannerConnection.scanFile(
                hostActivity,
                new String[]{outFile.getAbsolutePath()},
                new String[]{"image/jpeg"},
                null
        );
        return true;
    }

    private static void recycleAll(List<Bitmap> list) {
        for (Bitmap b : list) {
            if (b != null && !b.isRecycled()) {
                b.recycle();
            }
        }
    }
}
