// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketBookmarksStore.java
// Java / Android API 26+ / Atomic Bookmarks Vault store with offline HTTPS media caching & API 26-35 gallery export

package io.github.ryuuseiakira.locket.extension;

import android.Manifest;
import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Persists bookmarked Locket moments atomically under {@code files/locket_bookmarks/index.json}
 * and caches offline local copies of thumbnail images ({@code .jpg}) and videos ({@code .mp4})
 * under {@code files/locket_bookmarks/media/} so bookmarks survive friend unadds, moment deletes,
 * and CDN URL expiration.
 *
 * <p>Lock ordering: always {@code LOCK -> IO_LOCK}. Network I/O never runs under either lock.
 */
@SuppressWarnings("unused")
public final class LocketBookmarksStore {

    public static final String DIR_NAME = "locket_bookmarks";
    public static final String MEDIA_DIR_NAME = "media";
    public static final String INDEX_FILE_NAME = "index.json";
    public static final int MAX_BOOKMARKS = 1000;
    private static final int MAX_UID_LENGTH = 128;
    private static final long MAX_INDEX_FILE_BYTES = 8L * 1024L * 1024L;
    private static final long MAX_IMAGE_BYTES = 25L * 1024L * 1024L;
    private static final long MAX_VIDEO_BYTES = 100L * 1024L * 1024L;
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 30_000;
    private static final int MAX_REDIRECTS = 5;
    private static final int IO_BUFFER_BYTES = 16 * 1024;
    private static final int PERMISSION_REQUEST_WRITE_STORAGE = 0x4C42;
    private static final String USER_AGENT = "Locket/1.247.3 Android";
    private static final String GALLERY_REL_PATH = Environment.DIRECTORY_DCIM + "/Locket/Bookmarks";
    private static final String MEDIASTORE_COL_RELATIVE_PATH = "relative_path";
    private static final String MEDIASTORE_COL_IS_PENDING = "is_pending";
    private static final String MEDIASTORE_COL_DATE_TAKEN = "datetaken";

    private static final DateTimeFormatter FILE_TS_FMT =
            DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
                    .withZone(ZoneId.systemDefault());

    private static final Object LOCK = new Object();
    private static final Object IO_LOCK = new Object();
    private static final AtomicLong PERSIST_GEN = new AtomicLong(0L);
    private static final AtomicInteger PART_SEQ = new AtomicInteger(0);
    private static volatile Handler cachedMainHandler;

    private static final ExecutorService IO_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "LocketBookmarksIO");
        t.setDaemon(true);
        return t;
    });

    private static final ExecutorService MEDIA_EXECUTOR = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "LocketBookmarksMedia");
        t.setDaemon(true);
        return t;
    });

    private static final LinkedHashMap<String, BookmarkEntry> ENTRIES = new LinkedHashMap<>();
    private static volatile File rootFilesDir;
    private static boolean loaded;

    private LocketBookmarksStore() {
    }

    public interface SaveCallback {
        void onComplete(boolean success, String message);
    }

    /** Immutable bookmarked Moment record. */
    public static final class BookmarkEntry {
        public final String canonicalUid;
        public final String userUid;
        public final String thumbnailUrl;
        public final String videoUrl;
        public final String caption;
        public final long dateSeconds;
        public final String groupId;
        public final long bookmarkedAtMs;
        public final String localImagePath;
        public final String localVideoPath;

        public BookmarkEntry(
                String canonicalUid,
                String userUid,
                String thumbnailUrl,
                String videoUrl,
                String caption,
                long dateSeconds,
                String groupId,
                long bookmarkedAtMs,
                String localImagePath,
                String localVideoPath
        ) {
            this.canonicalUid = safeTrim(canonicalUid);
            this.userUid = safeTrim(userUid);
            this.thumbnailUrl = sanitizeHttpsUrl(thumbnailUrl);
            this.videoUrl = sanitizeHttpsUrl(videoUrl);
            this.caption = caption != null ? caption.trim() : "";
            this.dateSeconds = Math.max(0L, dateSeconds);
            this.groupId = safeTrim(groupId);
            this.bookmarkedAtMs = Math.max(0L, bookmarkedAtMs);
            this.localImagePath = safeTrim(localImagePath);
            this.localVideoPath = safeTrim(localVideoPath);
        }

        public boolean isVideo() {
            return !videoUrl.isEmpty() || !localVideoPath.isEmpty();
        }

        public BookmarkEntry withLocalPaths(String newImagePath, String newVideoPath) {
            return new BookmarkEntry(
                    canonicalUid,
                    userUid,
                    thumbnailUrl,
                    videoUrl,
                    caption,
                    dateSeconds,
                    groupId,
                    bookmarkedAtMs,
                    newImagePath != null ? newImagePath : localImagePath,
                    newVideoPath != null ? newVideoPath : localVideoPath
            );
        }
    }

    /** Initializes store directory from {@link Context} and loads persisted bookmarks once. */
    public static void init(Context context) {
        if (context == null) {
            return;
        }
        Context app = context.getApplicationContext();
        Context effective = app != null ? app : context;
        File dir = effective.getFilesDir();
        if (dir == null) {
            return;
        }
        synchronized (LOCK) {
            if (!dir.equals(rootFilesDir)) {
                rootFilesDir = dir;
                loaded = false;
                ENTRIES.clear();
            }
            ensureLoadedLocked();
        }
    }

    /** Package-private deterministic initializer for JVM unit tests. */
    static void initDir(File filesDir) {
        synchronized (LOCK) {
            rootFilesDir = filesDir;
            loaded = false;
            ENTRIES.clear();
            ensureLoadedLocked();
        }
    }

    /**
     * Toggles bookmark membership for the JSON-serialized Moment payload arriving from JS.
     *
     * @return {@code true} if the moment was added to bookmarks, {@code false} if removed or invalid.
     */
    public static boolean toggleBookmark(Context context, String momentJson) {
        if (momentJson == null || momentJson.trim().isEmpty()) {
            return false;
        }
        ensureInitialized(context);
        // Never trust localImagePath/localVideoPath from external JS payloads.
        BookmarkEntry parsed = parseMomentPayload(momentJson, System.currentTimeMillis(), false);
        if (parsed == null || parsed.canonicalUid.isEmpty()) {
            LocketPatchesLogger.warn("Bookmarks", "Ignored bookmark payload missing canonical_uid");
            return false;
        }

        final boolean added;
        final BookmarkEntry removedEntry;
        final List<BookmarkEntry> evictedEntries;
        final File mediaDir;
        synchronized (LOCK) {
            ensureLoadedLocked();
            mediaDir = getMediaDirLocked();
            if (ENTRIES.containsKey(parsed.canonicalUid)) {
                removedEntry = ENTRIES.remove(parsed.canonicalUid);
                evictedEntries = Collections.emptyList();
                added = false;
            } else {
                removedEntry = null;
                ENTRIES.put(parsed.canonicalUid, parsed);
                evictedEntries = trimToCapLocked();
                added = true;
            }
            schedulePersistLocked();
        }

        for (BookmarkEntry evicted : evictedEntries) {
            deleteCachedMediaAsync(evicted, mediaDir);
        }

        if (added) {
            if (mediaDir != null) {
                scheduleMediaCacheDownload(parsed, mediaDir);
            }
            showToastSafe(context, "Bookmarked");
            LocketPatchesLogger.info("Bookmarks", "Added bookmark uid=" + parsed.canonicalUid);
        } else {
            if (removedEntry != null) {
                deleteCachedMediaAsync(removedEntry, mediaDir);
            }
            showToastSafe(context, "Removed bookmark");
            LocketPatchesLogger.info("Bookmarks", "Removed bookmark uid=" + parsed.canonicalUid);
        }

        pushLiveUidMap(context);
        return added;
    }

    /** Returns {@code true} if {@code uid} is currently bookmarked. */
    public static boolean isBookmarked(Context context, String uid) {
        String clean = cleanUid(uid);
        if (clean.isEmpty()) {
            return false;
        }
        ensureInitialized(context);
        synchronized (LOCK) {
            ensureLoadedLocked();
            return ENTRIES.containsKey(clean);
        }
    }

    /** Returns all bookmarked moments sorted newest-bookmarked first. */
    public static List<BookmarkEntry> listBookmarks(Context context) {
        ensureInitialized(context);
        List<BookmarkEntry> out;
        synchronized (LOCK) {
            ensureLoadedLocked();
            out = new ArrayList<>(ENTRIES.values());
        }
        Collections.sort(out, new Comparator<BookmarkEntry>() {
            @Override
            public int compare(BookmarkEntry a, BookmarkEntry b) {
                int c = Long.compare(b.bookmarkedAtMs, a.bookmarkedAtMs);
                if (c != 0) {
                    return c;
                }
                c = Long.compare(b.dateSeconds, a.dateSeconds);
                if (c != 0) {
                    return c;
                }
                return a.canonicalUid.compareTo(b.canonicalUid);
            }
        });
        return Collections.unmodifiableList(out);
    }

    /** Returns the number of stored bookmarks. */
    public static int getCount(Context context) {
        ensureInitialized(context);
        synchronized (LOCK) {
            ensureLoadedLocked();
            return ENTRIES.size();
        }
    }

    /** Removes {@code uid}, deletes cached local media files, and pushes live UID map to JS. */
    public static boolean removeBookmark(Context context, String uid) {
        String clean = cleanUid(uid);
        if (clean.isEmpty()) {
            return false;
        }
        ensureInitialized(context);
        final BookmarkEntry removed;
        final File mediaDir;
        synchronized (LOCK) {
            ensureLoadedLocked();
            mediaDir = getMediaDirLocked();
            removed = ENTRIES.remove(clean);
            if (removed != null) {
                schedulePersistLocked();
            }
        }
        if (removed == null) {
            return false;
        }
        deleteCachedMediaAsync(removed, mediaDir);
        pushLiveUidMap(context);
        LocketPatchesLogger.info("Bookmarks", "Removed bookmark uid=" + clean);
        return true;
    }

    /** Exports bookmarked UIDs as {@code {"uid1":1,"uid2":1}} for JS boot & live sync. */
    public static String exportUidMapJson(Context context) {
        ensureInitialized(context);
        List<String> uids;
        synchronized (LOCK) {
            ensureLoadedLocked();
            if (ENTRIES.isEmpty()) {
                return "{}";
            }
            uids = new ArrayList<>(ENTRIES.keySet());
        }
        return buildUidMapJson(uids);
    }

    /** Emits updated bookmark UID map over {@link LocketJsChannel} ({@code type="bookmarks"}). */
    public static boolean pushLiveUidMap(Context context) {
        return LocketJsChannel.emitJson("bookmarks", exportUidMapJson(context));
    }

    /**
     * Exports a bookmarked moment to {@code DCIM/Locket/Bookmarks} using cached offline media when
     * present (falling back to HTTPS download when still uncached). API 26–35 safe.
     */
    public static void saveBookmarkToGallery(
            final Context context,
            final BookmarkEntry entry,
            final SaveCallback callback
    ) {
        if (context == null || entry == null) {
            deliverSaveCallback(callback, false, "Nothing to save");
            return;
        }
        if (Build.VERSION.SDK_INT < 29) {
            if (context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                if (context instanceof Activity) {
                    try {
                        LocketAppLock.onSystemPermissionPromptStarted();
                        ((Activity) context).requestPermissions(
                                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                                PERMISSION_REQUEST_WRITE_STORAGE
                        );
                    } catch (RuntimeException ignored) {
                    }
                }
                deliverSaveCallback(callback, false, "Grant storage permission and try again");
                return;
            }
        }
        final Context appCtx = context.getApplicationContext() != null
                ? context.getApplicationContext()
                : context;
        MEDIA_EXECUTOR.execute(() -> {
            try {
                boolean isVideo = entry.isVideo();
                String ext = isVideo ? ".mp4" : ".jpg";
                String mime = isVideo ? "video/mp4" : "image/jpeg";
                long tsMs = entry.dateSeconds > 0L ? entry.dateSeconds * 1000L : System.currentTimeMillis();
                String fileName = buildGalleryFileName(tsMs, entry.canonicalUid, ext);

                File localFile = resolveExistingLocalFile(isVideo ? entry.localVideoPath : entry.localImagePath);
                if (localFile == null && isVideo) {
                    // Fallback to local image if video isn't cached and has no remote URL.
                    if (entry.videoUrl.isEmpty()) {
                        localFile = resolveExistingLocalFile(entry.localImagePath);
                        if (localFile != null) {
                            isVideo = false;
                            ext = ".jpg";
                            mime = "image/jpeg";
                            fileName = buildGalleryFileName(tsMs, entry.canonicalUid, ext);
                        }
                    }
                }

                boolean saved;
                if (localFile != null) {
                    try (FileInputStream fis = new FileInputStream(localFile)) {
                        saved = writeStreamToGallery(appCtx, fis, fileName, mime, isVideo, tsMs);
                    }
                } else {
                    String remoteUrl = isVideo ? entry.videoUrl : entry.thumbnailUrl;
                    if (!isSafeHttpsUrl(remoteUrl)) {
                        deliverSaveCallback(callback, false, "Media not available offline");
                        return;
                    }
                    saved = downloadHttpsToGallery(appCtx, remoteUrl, fileName, mime, isVideo, tsMs);
                }
                deliverSaveCallback(
                        callback,
                        saved,
                        saved ? "Saved to DCIM/Locket/Bookmarks" : "Failed to save bookmark"
                );
            } catch (IOException | RuntimeException ex) {
                String reason = ex.getMessage() != null && !ex.getMessage().isEmpty()
                        ? ex.getMessage()
                        : ex.getClass().getSimpleName();
                LocketPatchesLogger.warn("Bookmarks", "Gallery export failed: " + reason);
                deliverSaveCallback(callback, false, "Save failed: " + reason);
            }
        });
    }

    // -------------------------------------------------------------------------
    // Pure-JVM testable JSON & sanitization helpers (zero org.json dependency)
    // -------------------------------------------------------------------------

    /** Builds {@code {"uid1":1,"uid2":1}} with manual JSON escaping. */
    public static String buildUidMapJson(Collection<String> uids) {
        if (uids == null || uids.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder(uids.size() * 28 + 2);
        sb.append('{');
        boolean first = true;
        for (String raw : uids) {
            String uid = cleanUid(raw);
            if (uid.isEmpty()) {
                continue;
            }
            if (!first) {
                sb.append(',');
            }
            first = false;
            appendJsonString(sb, uid);
            sb.append(":1");
        }
        sb.append('}');
        return sb.toString();
    }

    /** Serializes the full bookmark index array with manual JSON escaping (pure-JVM safe). */
    public static String serializeIndexJson(Collection<BookmarkEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder(entries.size() * 256 + 4);
        sb.append('[');
        boolean first = true;
        for (BookmarkEntry e : entries) {
            if (e == null || e.canonicalUid.isEmpty()) {
                continue;
            }
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('{');
            sb.append("\"canonicalUid\":");
            appendJsonString(sb, e.canonicalUid);
            sb.append(",\"userUid\":");
            appendJsonString(sb, e.userUid);
            sb.append(",\"thumbnailUrl\":");
            appendJsonString(sb, e.thumbnailUrl);
            sb.append(",\"videoUrl\":");
            appendJsonString(sb, e.videoUrl);
            sb.append(",\"caption\":");
            appendJsonString(sb, e.caption);
            sb.append(",\"dateSeconds\":").append(e.dateSeconds);
            sb.append(",\"groupId\":");
            appendJsonString(sb, e.groupId);
            sb.append(",\"bookmarkedAtMs\":").append(e.bookmarkedAtMs);
            sb.append(",\"localImagePath\":");
            appendJsonString(sb, e.localImagePath);
            sb.append(",\"localVideoPath\":");
            appendJsonString(sb, e.localVideoPath);
            sb.append('}');
        }
        sb.append(']');
        return sb.toString();
    }

    /** Validates strict {@code https://}-only URL scheme (rejects http, file, javascript, etc.). */
    public static boolean isSafeHttpsUrl(String raw) {
        if (raw == null) {
            return false;
        }
        String trimmed = raw.trim();
        if (trimmed.length() < 12 || trimmed.length() > 4096) {
            return false;
        }
        return trimmed.regionMatches(true, 0, "https://", 0, 8)
                && !trimmed.contains("\n")
                && !trimmed.contains("\r");
    }

    /** Sanitizes a UID into a safe filename stem (alphanumeric, {@code -}, {@code _}, max 64 chars). */
    public static String sanitizeFileStem(String uid) {
        if (uid == null) {
            return "bookmark";
        }
        StringBuilder sb = new StringBuilder(Math.min(64, uid.length()));
        for (int i = 0; i < uid.length() && sb.length() < 64; i++) {
            char c = uid.charAt(i);
            if ((c >= 'a' && c <= 'z')
                    || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9')
                    || c == '-'
                    || c == '_') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        String stem = sb.toString();
        return stem.isEmpty() ? "bookmark" : stem;
    }

    static void appendJsonString(StringBuilder sb, String value) {
        sb.append('"');
        if (value != null) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '"':
                        sb.append("\\\"");
                        break;
                    case '\\':
                        sb.append("\\\\");
                        break;
                    case '\b':
                        sb.append("\\b");
                        break;
                    case '\f':
                        sb.append("\\f");
                        break;
                    case '\n':
                        sb.append("\\n");
                        break;
                    case '\r':
                        sb.append("\\r");
                        break;
                    case '\t':
                        sb.append("\\t");
                        break;
                    default:
                        if (c < 0x20) {
                            sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                        break;
                }
            }
        }
        sb.append('"');
    }

    /**
     * Returns {@code true} iff {@code candidate}'s canonical path is strictly inside {@code rootDir}.
     * Prevents path traversal and sibling-prefix escapes when cleaning cached bookmark media.
     */
    public static boolean isPathConfinedToDir(File candidate, File rootDir) {
        if (candidate == null || rootDir == null) {
            return false;
        }
        try {
            String rootCanon = rootDir.getCanonicalPath();
            String fileCanon = candidate.getCanonicalPath();
            String prefix = rootCanon.endsWith(File.separator) ? rootCanon : (rootCanon + File.separator);
            return fileCanon.startsWith(prefix) && fileCanon.length() > prefix.length();
        } catch (IOException | SecurityException ex) {
            return false;
        }
    }

    static BookmarkEntry parseMomentPayload(String json, long nowMs) {
        return parseMomentPayload(json, nowMs, false);
    }

    static BookmarkEntry parseMomentPayload(String json, long nowMs, boolean trustLocalPaths) {
        if (json == null || json.trim().isEmpty()) {
            return null;
        }
        try {
            Map<String, Object> obj = LocketJsonParser.parseObject(json);
            return parseMomentObject(obj, nowMs, trustLocalPaths);
        } catch (IllegalArgumentException ex) {
            LocketPatchesLogger.warn("Bookmarks", "Malformed bookmark JSON: " + ex.getMessage());
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    static List<BookmarkEntry> parseIndexJson(String json) {
        List<BookmarkEntry> out = new ArrayList<>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        List<Object> arr = LocketJsonParser.parseArray(json.trim());
        for (int i = 0; i < arr.size(); i++) {
            Object rawItem = arr.get(i);
            if (!(rawItem instanceof Map)) {
                continue;
            }
            BookmarkEntry entry = parseMomentObject((Map<String, Object>) rawItem, 0L, true);
            if (entry != null && !entry.canonicalUid.isEmpty()) {
                out.add(entry);
            }
        }
        return out;
    }

    private static BookmarkEntry parseMomentObject(Map<String, Object> obj, long nowMs, boolean trustLocalPaths) {
        if (obj == null) {
            return null;
        }
        String uid = cleanUid(firstNonEmpty(
                LocketJsonParser.optString(obj, "canonical_uid", ""),
                LocketJsonParser.optString(obj, "canonicalUid", ""),
                LocketJsonParser.optString(obj, "uid", ""),
                LocketJsonParser.optString(obj, "id", "")
        ));
        if (uid.isEmpty()) {
            return null;
        }
        String userUid = firstNonEmpty(
                LocketJsonParser.optString(obj, "user", ""),
                LocketJsonParser.optString(obj, "userUid", "")
        );
        String thumbUrl = sanitizeHttpsUrl(firstNonEmpty(
                LocketJsonParser.optString(obj, "thumbnail_url", ""),
                LocketJsonParser.optString(obj, "thumbnailUrl", "")
        ));
        String videoUrl = sanitizeHttpsUrl(firstNonEmpty(
                LocketJsonParser.optString(obj, "video_url", ""),
                LocketJsonParser.optString(obj, "videoUrl", "")
        ));
        String caption = extractCaptionAndOverlays(obj);
        long dateSec = parseDateSeconds(obj);
        String groupId = firstNonEmpty(
                LocketJsonParser.optString(obj, "group_id", ""),
                LocketJsonParser.optString(obj, "groupId", "")
        );
        long bookmarkedAt = LocketJsonParser.optLong(obj, "bookmarkedAtMs", nowMs);
        if (bookmarkedAt <= 0L) {
            bookmarkedAt = nowMs;
        }
        String localImg = trustLocalPaths ? LocketJsonParser.optString(obj, "localImagePath", "") : "";
        String localVid = trustLocalPaths ? LocketJsonParser.optString(obj, "localVideoPath", "") : "";
        return new BookmarkEntry(
                uid,
                userUid,
                thumbUrl,
                videoUrl,
                caption,
                dateSec,
                groupId,
                bookmarkedAt,
                localImg,
                localVid
        );
    }

    @SuppressWarnings("unchecked")
    private static String extractCaptionAndOverlays(Map<String, Object> obj) {
        String cap = "";
        Object rawCap = obj.get("caption");
        if (rawCap instanceof String) {
            cap = ((String) rawCap).trim();
        } else if (rawCap instanceof Map) {
            Map<String, Object> capMap = (Map<String, Object>) rawCap;
            cap = firstNonEmpty(
                    LocketJsonParser.optString(capMap, "text", ""),
                    LocketJsonParser.optString(capMap, "title", "")
            );
        }
        if (!cap.isEmpty()) {
            return cap;
        }
        List<Object> overlays = LocketJsonParser.optArray(obj, "overlays");
        if (overlays != null) {
            for (int i = 0; i < overlays.size(); i++) {
                Object rawOv = overlays.get(i);
                if (!(rawOv instanceof Map)) {
                    continue;
                }
                Map<String, Object> data = LocketJsonParser.optObject((Map<String, Object>) rawOv, "data");
                if (data != null) {
                    String txt = LocketJsonParser.optString(data, "text", "").trim();
                    if (!txt.isEmpty() && !"null".equalsIgnoreCase(txt)) {
                        return txt;
                    }
                }
            }
        }
        return "";
    }

    @SuppressWarnings("unchecked")
    private static long parseDateSeconds(Map<String, Object> obj) {
        if (obj.containsKey("dateSeconds")) {
            long ds = LocketJsonParser.optLong(obj, "dateSeconds", 0L);
            if (ds > 0L) {
                return ds;
            }
        }
        Object rawDate = obj.get("date");
        if (rawDate instanceof Map) {
            Map<String, Object> d = (Map<String, Object>) rawDate;
            long s = LocketJsonParser.optLong(d, "seconds", 0L);
            if (s <= 0L) {
                s = LocketJsonParser.optLong(d, "_seconds", 0L);
            }
            return Math.max(0L, s);
        }
        if (rawDate instanceof Number) {
            double v = ((Number) rawDate).doubleValue();
            if (v > 100_000_000_000.0d) {
                return (long) (v / 1000.0d);
            }
            return v > 0.0d ? (long) v : 0L;
        }
        return 0L;
    }

    // -------------------------------------------------------------------------
    // Disk persistence (LOCK -> IO_LOCK, atomic tmp + fsync + rename)
    // -------------------------------------------------------------------------

    private static void ensureInitialized(Context context) {
        if (context != null) {
            init(context);
            return;
        }
        Context fallback = LocketPatchesSettings.getAppContext();
        if (fallback != null) {
            init(fallback);
        }
    }

    private static File getStoreDirLocked() {
        File root = rootFilesDir;
        if (root == null) {
            return null;
        }
        return new File(root, DIR_NAME);
    }

    private static File getMediaDirLocked() {
        File dir = getStoreDirLocked();
        if (dir == null) {
            return null;
        }
        return new File(dir, MEDIA_DIR_NAME);
    }

    private static File getIndexFileLocked() {
        File dir = getStoreDirLocked();
        if (dir == null) {
            return null;
        }
        return new File(dir, INDEX_FILE_NAME);
    }

    private static void ensureLoadedLocked() {
        if (loaded) {
            return;
        }
        File file = getIndexFileLocked();
        if (file == null) {
            return;
        }
        loaded = true;
        if (!file.isFile()) {
            return;
        }
        String text;
        synchronized (IO_LOCK) {
            text = readFileUtf8(file);
        }
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        try {
            File mediaDir = getMediaDirLocked();
            for (BookmarkEntry entry : parseIndexJson(text)) {
                ENTRIES.put(entry.canonicalUid, entry);
            }
            List<BookmarkEntry> evicted = trimToCapLocked();
            for (BookmarkEntry ev : evicted) {
                deleteCachedMediaAsync(ev, mediaDir);
            }
        } catch (IllegalArgumentException ex) {
            LocketPatchesLogger.warn("Bookmarks", "Corrupt bookmarks index.json; resetting: " + ex.getMessage());
            ENTRIES.clear();
        }
    }

    private static List<BookmarkEntry> trimToCapLocked() {
        return trimEntriesToCap(ENTRIES, MAX_BOOKMARKS);
    }

    static List<BookmarkEntry> trimEntriesToCap(LinkedHashMap<String, BookmarkEntry> map, int maxCap) {
        if (map == null || maxCap < 0 || map.size() <= maxCap) {
            return Collections.emptyList();
        }
        List<BookmarkEntry> evicted = new ArrayList<>();
        while (map.size() > maxCap) {
            String firstKey = map.keySet().iterator().next();
            BookmarkEntry removed = map.remove(firstKey);
            if (removed != null) {
                evicted.add(removed);
            }
        }
        return evicted;
    }

    private static void schedulePersistLocked() {
        final File target = getIndexFileLocked();
        if (target == null) {
            return;
        }
        final long gen = PERSIST_GEN.incrementAndGet();
        final String snapshot = serializeIndexJson(ENTRIES.values());
        IO_EXECUTOR.execute(() -> {
            synchronized (IO_LOCK) {
                if (gen != PERSIST_GEN.get()) {
                    return;
                }
                writeAtomicUtf8Locked(target, snapshot);
            }
        });
    }

    private static void writeAtomicUtf8Locked(File target, String content) {
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            return;
        }
        File tmp = new File(parent, INDEX_FILE_NAME + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp, false)) {
            fos.write(content.getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.getFD().sync();
        } catch (IOException ex) {
            LocketPatchesLogger.warn("Bookmarks", "Failed writing bookmarks temp file: " + ex.getMessage());
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(target)) {
            if (target.exists() && !target.delete()) {
                LocketPatchesLogger.warn("Bookmarks", "Failed replacing bookmarks index.json");
                return;
            }
            if (!tmp.renameTo(target)) {
                LocketPatchesLogger.warn("Bookmarks", "Failed renaming bookmarks temp file");
            }
        }
    }

    private static String readFileUtf8(File file) {
        if (file == null || file.length() > MAX_INDEX_FILE_BYTES) {
            return null;
        }
        try (FileInputStream fis = new FileInputStream(file);
             ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int total = 0;
            int n;
            while ((n = fis.read(buf)) >= 0) {
                total += n;
                if (total > MAX_INDEX_FILE_BYTES) {
                    return null;
                }
                baos.write(buf, 0, n);
            }
            return new String(baos.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            LocketPatchesLogger.warn("Bookmarks", "Failed reading bookmarks index.json: " + ex.getMessage());
            return null;
        }
    }

    // -------------------------------------------------------------------------
    // Offline HTTPS media caching (never holds LOCK / IO_LOCK during network)
    // -------------------------------------------------------------------------

    private static void scheduleMediaCacheDownload(final BookmarkEntry entry, final File mediaDir) {
        if (entry == null || mediaDir == null) {
            return;
        }
        final String stem = sanitizeFileStem(entry.canonicalUid);
        MEDIA_EXECUTOR.execute(() -> {
            String savedImagePath = entry.localImagePath;
            String savedVideoPath = entry.localVideoPath;

            if (isSafeHttpsUrl(entry.thumbnailUrl)) {
                File imgTarget = new File(mediaDir, stem + ".jpg");
                if (downloadHttpsToFile(entry.thumbnailUrl, imgTarget, MAX_IMAGE_BYTES)) {
                    savedImagePath = imgTarget.getAbsolutePath();
                }
            }
            if (isSafeHttpsUrl(entry.videoUrl)) {
                File vidTarget = new File(mediaDir, stem + ".mp4");
                if (downloadHttpsToFile(entry.videoUrl, vidTarget, MAX_VIDEO_BYTES)) {
                    savedVideoPath = vidTarget.getAbsolutePath();
                }
            }

            boolean stillBookmarked;
            synchronized (LOCK) {
                BookmarkEntry cur = ENTRIES.get(entry.canonicalUid);
                if (cur != null) {
                    stillBookmarked = true;
                    if (!savedImagePath.equals(cur.localImagePath) || !savedVideoPath.equals(cur.localVideoPath)) {
                        ENTRIES.put(entry.canonicalUid, cur.withLocalPaths(savedImagePath, savedVideoPath));
                        schedulePersistLocked();
                    }
                } else {
                    stillBookmarked = false;
                }
            }
            if (!stillBookmarked) {
                deleteConfinedFileQuietly(resolveExistingLocalFile(savedImagePath), mediaDir);
                deleteConfinedFileQuietly(resolveExistingLocalFile(savedVideoPath), mediaDir);
            }
        });
    }

    private static void deleteCachedMediaAsync(final BookmarkEntry entry, final File mediaDir) {
        if (entry == null || mediaDir == null) {
            return;
        }
        IO_EXECUTOR.execute(() -> {
            synchronized (IO_LOCK) {
                deleteConfinedFileQuietly(resolveExistingLocalFile(entry.localImagePath), mediaDir);
                deleteConfinedFileQuietly(resolveExistingLocalFile(entry.localVideoPath), mediaDir);
                if (!entry.canonicalUid.isEmpty()) {
                    String stem = sanitizeFileStem(entry.canonicalUid);
                    deleteConfinedFileQuietly(new File(mediaDir, stem + ".jpg"), mediaDir);
                    deleteConfinedFileQuietly(new File(mediaDir, stem + ".mp4"), mediaDir);
                }
            }
        });
    }

    private static void deleteConfinedFileQuietly(File file, File mediaDir) {
        if (file != null && isPathConfinedToDir(file, mediaDir)) {
            deleteFileQuietly(file);
        }
    }

    private static boolean downloadHttpsToFile(String urlStr, File target, long maxBytes) {
        if (!isSafeHttpsUrl(urlStr) || target == null) {
            return false;
        }
        File parent = target.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            return false;
        }
        File partFile = new File(
                parent,
                target.getName() + ".part." + PART_SEQ.incrementAndGet()
        );
        HttpURLConnection conn = null;
        boolean committed = false;
        try {
            conn = openHttpsConnectionWithRedirects(urlStr);
            if (conn == null) {
                return false;
            }
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                return false;
            }
            try (InputStream in = conn.getInputStream();
                 FileOutputStream fos = new FileOutputStream(partFile, false)) {
                if (!copyBounded(in, fos, maxBytes)) {
                    return false;
                }
                fos.flush();
                fos.getFD().sync();
            }
            if (!partFile.renameTo(target)) {
                if (target.exists() && !target.delete()) {
                    return false;
                }
                if (!partFile.renameTo(target)) {
                    return false;
                }
            }
            committed = true;
            return true;
        } catch (IOException ex) {
            LocketPatchesLogger.debug("Bookmarks", "Media cache download skipped: " + ex.getMessage());
            return false;
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (RuntimeException ignored) {
                }
            }
            if (!committed && partFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
            }
        }
    }

    private static HttpURLConnection openHttpsConnectionWithRedirects(String initialUrl) throws IOException {
        String current = initialUrl;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!isSafeHttpsUrl(current)) {
                return null;
            }
            URL url = new URL(current);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", USER_AGENT);
            int status = conn.getResponseCode();
            if (status == HttpURLConnection.HTTP_MOVED_PERM
                    || status == HttpURLConnection.HTTP_MOVED_TEMP
                    || status == HttpURLConnection.HTTP_SEE_OTHER
                    || status == 307
                    || status == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.trim().isEmpty()) {
                    return null;
                }
                URL next = new URL(url, loc.trim());
                current = next.toString();
                continue;
            }
            return conn;
        }
        return null;
    }

    private static boolean copyBounded(InputStream in, OutputStream out, long maxBytes) throws IOException {
        byte[] buf = new byte[IO_BUFFER_BYTES];
        long total = 0L;
        int n;
        while ((n = in.read(buf)) >= 0) {
            total += n;
            if (total > maxBytes) {
                throw new IOException("Media exceeded safety cap");
            }
            out.write(buf, 0, n);
        }
        return total > 0L;
    }

    // -------------------------------------------------------------------------
    // API 26–35 Gallery Export Helpers
    // -------------------------------------------------------------------------

    private static boolean downloadHttpsToGallery(
            Context context,
            String urlStr,
            String fileName,
            String mimeType,
            boolean isVideo,
            long timestampMs
    ) throws IOException {
        HttpURLConnection conn = null;
        try {
            conn = openHttpsConnectionWithRedirects(urlStr);
            if (conn == null) {
                return false;
            }
            int status = conn.getResponseCode();
            if (status < 200 || status >= 300) {
                return false;
            }
            try (InputStream in = conn.getInputStream()) {
                return writeStreamToGallery(context, in, fileName, mimeType, isVideo, timestampMs);
            }
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (RuntimeException ignored) {
                }
            }
        }
    }

    private static boolean writeStreamToGallery(
            Context context,
            InputStream in,
            String fileName,
            String mimeType,
            boolean isVideo,
            long timestampMs
    ) throws IOException {
        long maxBytes = isVideo ? MAX_VIDEO_BYTES : MAX_IMAGE_BYTES;
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver resolver = context.getContentResolver();
            Uri collection = isVideo
                    ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            values.put(MEDIASTORE_COL_RELATIVE_PATH, GALLERY_REL_PATH);
            values.put(MEDIASTORE_COL_IS_PENDING, 1);
            values.put(MEDIASTORE_COL_DATE_TAKEN, timestampMs);
            values.put(MediaStore.MediaColumns.DATE_ADDED, timestampMs / 1000L);
            values.put(MediaStore.MediaColumns.DATE_MODIFIED, timestampMs / 1000L);
            Uri uri = resolver.insert(collection, values);
            if (uri == null) {
                return false;
            }
            boolean ok = false;
            try {
                try (OutputStream out = resolver.openOutputStream(uri)) {
                    if (out == null) {
                        return false;
                    }
                    ok = copyBounded(in, out, maxBytes);
                    out.flush();
                }
                if (ok) {
                    ContentValues done = new ContentValues();
                    done.put(MEDIASTORE_COL_IS_PENDING, 0);
                    resolver.update(uri, done, null, null);
                }
                return ok;
            } finally {
                if (!ok) {
                    try {
                        resolver.delete(uri, null, null);
                    } catch (RuntimeException ignored) {
                    }
                }
            }
        }
        return writeStreamToGalleryLegacy(context, in, fileName, mimeType, maxBytes, timestampMs);
    }

    @SuppressWarnings("deprecation")
    private static boolean writeStreamToGalleryLegacy(
            Context context,
            InputStream in,
            String fileName,
            String mimeType,
            long maxBytes,
            long timestampMs
    ) throws IOException {
        File dcim = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM);
        File targetDir = new File(new File(dcim, "Locket"), "Bookmarks");
        if (!targetDir.exists() && !targetDir.mkdirs() && !targetDir.isDirectory()) {
            return false;
        }
        File partFile = new File(targetDir, fileName + ".part." + PART_SEQ.incrementAndGet());
        boolean committed = false;
        try {
            try (FileOutputStream fos = new FileOutputStream(partFile, false)) {
                if (!copyBounded(in, fos, maxBytes)) {
                    return false;
                }
                fos.flush();
                fos.getFD().sync();
            }
            File finalFile = resolveUniqueFile(targetDir, fileName);
            if (!partFile.renameTo(finalFile)) {
                return false;
            }
            committed = true;
            //noinspection ResultOfMethodCallIgnored
            finalFile.setLastModified(timestampMs);
            MediaScannerConnection.scanFile(
                    context,
                    new String[]{finalFile.getAbsolutePath()},
                    new String[]{mimeType},
                    null
            );
            return true;
        } finally {
            if (!committed && partFile.exists()) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
            }
        }
    }

    private static File resolveUniqueFile(File dir, String desiredName) {
        File candidate = new File(dir, desiredName);
        if (!candidate.exists()) {
            return candidate;
        }
        int dot = desiredName.lastIndexOf('.');
        String stem = dot > 0 ? desiredName.substring(0, dot) : desiredName;
        String ext = dot > 0 ? desiredName.substring(dot) : "";
        for (int n = 1; n <= 999; n++) {
            File alt = new File(dir, stem + "_" + n + ext);
            if (!alt.exists()) {
                return alt;
            }
        }
        return candidate;
    }

    private static String buildGalleryFileName(long timestampMs, String uid, String ext) {
        String ts = FILE_TS_FMT.format(Instant.ofEpochMilli(timestampMs));
        String stem = sanitizeFileStem(uid);
        if (stem.length() > 16) {
            stem = stem.substring(0, 16);
        }
        return "locket_bookmark_" + ts + "_" + stem + ext;
    }

    private static File resolveExistingLocalFile(String path) {
        if (path == null || path.trim().isEmpty()) {
            return null;
        }
        File f = new File(path.trim());
        return (f.isFile() && f.length() > 0L) ? f : null;
    }

    private static void deleteFileQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private static String sanitizeHttpsUrl(String raw) {
        return isSafeHttpsUrl(raw) ? raw.trim() : "";
    }

    private static String cleanUid(String raw) {
        if (raw == null) {
            return "";
        }
        String clean = raw.trim();
        if (clean.isEmpty() || clean.length() > MAX_UID_LENGTH) {
            return "";
        }
        return clean;
    }

    private static String safeTrim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) {
            return "";
        }
        for (String v : values) {
            if (v != null) {
                String t = v.trim();
                if (!t.isEmpty() && !"null".equalsIgnoreCase(t)) {
                    return t;
                }
            }
        }
        return "";
    }

    private static Handler resolveMainHandler() {
        Handler h = cachedMainHandler;
        if (h != null) {
            return h;
        }
        try {
            Looper main = Looper.getMainLooper();
            if (main != null) {
                h = new Handler(main);
                cachedMainHandler = h;
                return h;
            }
        } catch (RuntimeException ignored) {
        }
        return null;
    }

    private static void deliverSaveCallback(final SaveCallback callback, final boolean success, final String message) {
        if (callback == null) {
            return;
        }
        Handler main = resolveMainHandler();
        if (main != null) {
            main.post(() -> callback.onComplete(success, message));
        } else {
            callback.onComplete(success, message);
        }
    }

    private static void showToastSafe(final Context context, final String message) {
        Handler main = resolveMainHandler();
        if (main == null) {
            return;
        }
        main.post(() -> {
            Context ctx = context != null ? context : LocketPatchesSettings.getAppContext();
            if (ctx == null) {
                return;
            }
            try {
                Context appCtx = ctx.getApplicationContext();
                Toast.makeText(appCtx != null ? appCtx : ctx, message, Toast.LENGTH_SHORT).show();
            } catch (RuntimeException ignored) {
            }
        });
    }
}
