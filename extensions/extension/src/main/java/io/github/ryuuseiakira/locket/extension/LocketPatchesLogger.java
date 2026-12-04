// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketPatchesLogger.java
// Java / Android API 26+ / Persistent ring-buffer logger, crash recorder, and log exporter

package io.github.ryuuseiakira.locket.extension;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * Lightweight diagnostic logger for Locket Patches.
 *
 * <p>Records lifecycle, toggle, bridge, and uncaught-exception events to Android {@link Log},
 * an in-memory ring buffer, and an app-private rotating log file ({@code locket_patches.log}),
 * and exports a combined report (debug summary + persistent log + process logcat) to
 * {@code Downloads/LocketPatches/} and the Android Share sheet.
 */
@SuppressWarnings("unused")
public final class LocketPatchesLogger {

    private static final String LOGCAT_TAG = "LocketPatches";
    private static final String LOG_DIR_NAME = "locket_patches";
    private static final String LOG_FILE_NAME = "locket_patches.log";
    private static final int MAX_MEMORY_LINES = 400;
    private static final long MAX_FILE_BYTES = 128L * 1024L;
    private static final int MAX_LOGCAT_CHARS = 48 * 1024;
    private static final int MAX_SHARE_TEXT_CHARS = 32 * 1024;

    private static final Object LOCK = new Object();
    private static final ArrayDeque<String> RING = new ArrayDeque<>(MAX_MEMORY_LINES);

    private static volatile Context appContext;
    private static volatile File logFile;
    private static volatile boolean initialized;

    private LocketPatchesLogger() {
    }

    public static void init(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;

        synchronized (LOCK) {
            if (initialized) {
                return;
            }
            initialized = true;
            try {
                File dir = new File(appContext.getFilesDir(), LOG_DIR_NAME);
                if (!dir.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    dir.mkdirs();
                }
                logFile = new File(dir, LOG_FILE_NAME);
                trimFileIfNeededLocked(logFile);
            } catch (RuntimeException ignored) {
                logFile = null;
            }
            installCrashRecorderLocked();
        }

        info("Init", "Session started: Locket Patches v" + BuildConfig.BUNDLE_VERSION
                + " on Locket " + LocketPatchesSettings.getLocketVersion(appContext)
                + " (Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT
                + ", " + Build.MANUFACTURER + " " + Build.MODEL + ")");
    }

    public static void info(String component, String message) {
        record("I", component, message, null);
    }

    public static void warn(String component, String message) {
        record("W", component, message, null);
    }

    public static void error(String component, String message, Throwable throwable) {
        record("E", component, message, throwable);
    }

    private static void record(String level, String component, String message, Throwable throwable) {
        String ts = formatTimestamp(System.currentTimeMillis());
        StringBuilder entry = new StringBuilder(128);
        entry.append(ts).append(" [").append(level).append('/').append(component).append("] ").append(message);
        if (throwable != null) {
            StringWriter sw = new StringWriter();
            throwable.printStackTrace(new PrintWriter(sw));
            entry.append('\n').append(sw.toString().trim());
        }
        String line = entry.toString();

        switch (level) {
            case "E":
                Log.e(LOGCAT_TAG, "[" + component + "] " + message, throwable);
                break;
            case "W":
                Log.w(LOGCAT_TAG, "[" + component + "] " + message, throwable);
                break;
            default:
                Log.i(LOGCAT_TAG, "[" + component + "] " + message);
                break;
        }

        synchronized (LOCK) {
            if (RING.size() >= MAX_MEMORY_LINES) {
                RING.removeFirst();
            }
            RING.addLast(line);
            appendToFileLocked(line);
        }
    }

    public static String buildFullLogReport(Context context) {
        StringBuilder sb = new StringBuilder(8192);
        sb.append("=== LOCKET PATCHES DIAGNOSTIC REPORT ===\n");
        sb.append("Generated: ").append(formatTimestamp(System.currentTimeMillis())).append('\n');
        sb.append("Device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
                .append(" (").append(Build.DEVICE).append(")\n");
        sb.append(LocketPatchesSettings.buildDebugSummary(context)).append("\n\n");

        sb.append("=== PERSISTENT EXTENSION LOG ===\n");
        String fileLog = readPersistentLog();
        if (!fileLog.isEmpty()) {
            sb.append(fileLog);
        } else {
            synchronized (LOCK) {
                for (String line : RING) {
                    sb.append(line).append('\n');
                }
            }
        }
        if (sb.length() > 0 && sb.charAt(sb.length() - 1) != '\n') {
            sb.append('\n');
        }

        sb.append("\n=== RECENT PROCESS LOGCAT ===\n");
        String logcat = captureRecentLogcat();
        if (logcat.isEmpty()) {
            sb.append("(unavailable)\n");
        } else {
            sb.append(logcat);
            if (logcat.charAt(logcat.length() - 1) != '\n') {
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * Saves the diagnostic report to {@code Downloads/LocketPatches/} (API 29+) or app-external
     * Download storage (API 26–28) and opens Android's Share sheet. Falls back to clipboard copy
     * if sharing is unavailable.
     */
    public static void exportLog(Activity activity) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        info("Export", "Building diagnostic log report");
        String report = buildFullLogReport(activity);
        String fileName = "locket-patches-"
                + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                + ".log";

        Uri savedUri = null;
        String savedHint = null;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                savedUri = writeToMediaStoreDownloads(activity, fileName, report);
                if (savedUri != null) {
                    savedHint = "Downloads/LocketPatches/" + fileName;
                }
            } else {
                File savedFile = writeToExternalAppDownloads(activity, fileName, report);
                if (savedFile != null) {
                    savedHint = savedFile.getAbsolutePath();
                }
            }
        } catch (Exception ex) {
            error("Export", "Failed to save log file", ex);
        }

        try {
            Intent share = new Intent(Intent.ACTION_SEND);
            share.setType("text/plain");
            share.putExtra(Intent.EXTRA_SUBJECT, "Locket Patches Log (" + BuildConfig.BUNDLE_VERSION + ")");
            if (savedUri != null) {
                share.putExtra(Intent.EXTRA_STREAM, savedUri);
                share.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } else {
                String body = report.length() > MAX_SHARE_TEXT_CHARS
                        ? report.substring(report.length() - MAX_SHARE_TEXT_CHARS)
                        : report;
                share.putExtra(Intent.EXTRA_TEXT, body);
            }
            activity.startActivity(Intent.createChooser(share, "Export Locket Patches log"));
            if (savedHint != null) {
                Toast.makeText(activity, "Saved log to " + savedHint, Toast.LENGTH_LONG).show();
            }
            info("Export", "Exported log (" + report.length() + " chars, saved=" + savedHint + ")");
        } catch (RuntimeException ex) {
            error("Export", "Share sheet failed; falling back to clipboard", ex);
            copyFallback(activity, report, savedHint);
        }
    }

    public static void clearLogs() {
        synchronized (LOCK) {
            RING.clear();
            if (logFile != null && logFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                logFile.delete();
            }
        }
        info("Logger", "Cleared saved logs");
    }

    private static void copyFallback(Activity activity, String report, String savedHint) {
        try {
            ClipboardManager clipboard = (ClipboardManager) activity
                    .getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                String text = report.length() > MAX_SHARE_TEXT_CHARS
                        ? report.substring(report.length() - MAX_SHARE_TEXT_CHARS)
                        : report;
                clipboard.setPrimaryClip(ClipData.newPlainText("Locket Patches Log", text));
                String msg = savedHint != null
                        ? "Saved to " + savedHint + " & copied to clipboard"
                        : "Copied log to clipboard";
                Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
            }
        } catch (RuntimeException ignored) {
            // Clipboard unavailable.
        }
    }

    private static Uri writeToMediaStoreDownloads(Context context, String fileName, String content)
            throws IOException {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return null;
        }
        ContentResolver resolver = context.getContentResolver();
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
        values.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/LocketPatches");

        Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) {
            return null;
        }
        try (OutputStream out = resolver.openOutputStream(uri)) {
            if (out == null) {
                return null;
            }
            out.write(content.getBytes(StandardCharsets.UTF_8));
            out.flush();
        }
        return uri;
    }

    private static File writeToExternalAppDownloads(Context context, String fileName, String content)
            throws IOException {
        File baseDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (baseDir == null) {
            baseDir = new File(context.getFilesDir(), LOG_DIR_NAME);
        }
        if (!baseDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            baseDir.mkdirs();
        }
        File outFile = new File(baseDir, fileName);
        try (FileOutputStream fos = new FileOutputStream(outFile, false)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
        }
        return outFile;
    }

    private static void installCrashRecorderLocked() {
        final Thread.UncaughtExceptionHandler previous = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
            try {
                error("Crash", "Uncaught exception on thread " + thread.getName(), throwable);
            } catch (Throwable ignored) {
                // Never mask the original crash.
            }
            if (previous != null) {
                previous.uncaughtException(thread, throwable);
            }
        });
    }

    private static void appendToFileLocked(String line) {
        File target = logFile;
        if (target == null) {
            return;
        }
        try {
            trimFileIfNeededLocked(target);
            try (FileOutputStream fos = new FileOutputStream(target, true)) {
                fos.write((line + '\n').getBytes(StandardCharsets.UTF_8));
            }
        } catch (IOException | RuntimeException ignored) {
            // Best-effort file logging only.
        }
    }

    private static void trimFileIfNeededLocked(File target) {
        if (target == null || !target.exists() || target.length() <= MAX_FILE_BYTES) {
            return;
        }
        try {
            byte[] all = readBytes(target);
            int keep = (int) (MAX_FILE_BYTES / 2);
            int start = Math.max(0, all.length - keep);
            while (start < all.length && all[start] != '\n') {
                start++;
            }
            if (start < all.length) {
                start++;
            }
            try (FileOutputStream fos = new FileOutputStream(target, false)) {
                fos.write(all, start, all.length - start);
            }
        } catch (IOException | RuntimeException ignored) {
            // Ignore rotation failure.
        }
    }

    private static String readPersistentLog() {
        File target;
        synchronized (LOCK) {
            target = logFile;
        }
        if (target == null || !target.exists()) {
            return "";
        }
        synchronized (LOCK) {
            try {
                return new String(readBytes(target), StandardCharsets.UTF_8);
            } catch (IOException | RuntimeException ignored) {
                return "";
            }
        }
    }

    private static byte[] readBytes(File file) throws IOException {
        int len = (int) Math.min(file.length(), MAX_FILE_BYTES * 2);
        byte[] buf = new byte[len];
        int read = 0;
        try (FileInputStream fis = new FileInputStream(file)) {
            while (read < len) {
                int n = fis.read(buf, read, len - read);
                if (n < 0) {
                    break;
                }
                read += n;
            }
        }
        if (read == len) {
            return buf;
        }
        byte[] trimmed = new byte[read];
        System.arraycopy(buf, 0, trimmed, 0, read);
        return trimmed;
    }

    private static String captureRecentLogcat() {
        Process process = null;
        try {
            process = Runtime.getRuntime().exec(new String[]{
                    "logcat", "-d", "-v", "time", "-t", "250"
            });
            StringBuilder out = new StringBuilder(4096);
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    out.append(line).append('\n');
                    if (out.length() > MAX_LOGCAT_CHARS) {
                        out.delete(0, out.length() - MAX_LOGCAT_CHARS);
                    }
                }
            }
            return out.toString();
        } catch (IOException | RuntimeException ex) {
            return "(logcat capture failed: " + ex.getMessage() + ")\n";
        } finally {
            if (process != null) {
                process.destroy();
            }
        }
    }

    private static String formatTimestamp(long millis) {
        return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(new Date(millis));
    }
}
