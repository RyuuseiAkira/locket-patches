// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketExifScrubber.java
// Java / Android API 26+ / Lossless JPEG EXIF & GPS metadata scrubber prior to Firebase Storage upload

package io.github.ryuuseiakira.locket.extension;

import android.media.ExifInterface;
import android.net.Uri;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;

/**
 * Losslessly strips sensitive GPS coordinates, device identifiers, and free-text EXIF comments from
 * local JPEG files right before {@code ReactNativeFirebaseStorageModule.putFile} reads them for
 * upload, while preserving {@link ExifInterface#TAG_ORIENTATION} and pixel data untouched.
 */
@SuppressWarnings("unused")
public final class LocketExifScrubber {

    private static final String[] ALWAYS_SCRUB_TAGS = {
            ExifInterface.TAG_GPS_LATITUDE,
            ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE,
            ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE,
            ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_GPS_DATESTAMP,
            ExifInterface.TAG_GPS_PROCESSING_METHOD,
            ExifInterface.TAG_GPS_AREA_INFORMATION,
            ExifInterface.TAG_GPS_SPEED,
            ExifInterface.TAG_GPS_SPEED_REF,
            ExifInterface.TAG_GPS_TRACK,
            ExifInterface.TAG_GPS_TRACK_REF,
            ExifInterface.TAG_GPS_IMG_DIRECTION,
            ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
            ExifInterface.TAG_GPS_DEST_LATITUDE,
            ExifInterface.TAG_GPS_DEST_LATITUDE_REF,
            ExifInterface.TAG_GPS_DEST_LONGITUDE,
            ExifInterface.TAG_GPS_DEST_LONGITUDE_REF,
            ExifInterface.TAG_USER_COMMENT,
            ExifInterface.TAG_IMAGE_DESCRIPTION,
            ExifInterface.TAG_ARTIST,
            ExifInterface.TAG_COPYRIGHT,
            ExifInterface.TAG_IMAGE_UNIQUE_ID,
            ExifInterface.TAG_MAKER_NOTE,
            "BodySerialNumber",
            "LensSerialNumber",
            "CameraOwnerName"
    };

    private static final String[] DEVICE_MODEL_TAGS = {
            ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL,
            ExifInterface.TAG_SOFTWARE,
            "LensMake",
            "LensModel"
    };

    private LocketExifScrubber() {
    }

    /**
     * Hooked at entry of {@code ReactNativeFirebaseStorageModule.putFile(..., String localFilePath, ...)}.
     */
    public static void scrubBeforeUpload(String localFilePath) {
        if (LocketPatchesSettings.isPaused()
                || !LocketPatchesSettings.isApplied(LocketPatchFeature.PRIVACY_EXIF_SCRUBBER)
                || !LocketPatchesSettings.isActive(LocketPatchFeature.PRIVACY_EXIF_SCRUBBER)) {
            return;
        }
        File file = resolveLocalFile(localFilePath);
        if (file == null || !file.isFile() || !file.canWrite() || file.length() < 4L) {
            return;
        }
        if (!isJpegFile(file)) {
            return;
        }

        boolean stripDeviceModel = LocketPatchesSettings.getOptionBoolean(LocketPatchOption.EXIF_STRIP_CAMERA_MODEL);
        try {
            ExifInterface exif = new ExifInterface(file.getAbsolutePath());
            boolean dirty = clearTags(exif, ALWAYS_SCRUB_TAGS);
            if (stripDeviceModel) {
                dirty |= clearTags(exif, DEVICE_MODEL_TAGS);
            }
            if (dirty) {
                exif.saveAttributes();
                LocketPatchesLogger.debug("ExifScrubber", "Scrubbed EXIF metadata from " + file.getName());
            }
        } catch (Throwable t) {
            LocketPatchesLogger.debug("ExifScrubber", "Skipped EXIF scrub for " + file.getName() + ": " + t.getMessage());
        }
    }

    private static boolean clearTags(ExifInterface exif, String[] tags) {
        boolean changed = false;
        for (String tag : tags) {
            if (exif.getAttribute(tag) != null) {
                exif.setAttribute(tag, null);
                changed = true;
            }
        }
        return changed;
    }

    static File resolveLocalFile(String rawPath) {
        if (rawPath == null) {
            return null;
        }
        String trimmed = rawPath.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.startsWith("file://")) {
            try {
                String path = Uri.parse(trimmed).getPath();
                return path == null || path.isEmpty() ? null : new File(path);
            } catch (RuntimeException ignored) {
                return new File(trimmed.substring("file://".length()));
            }
        }
        if (trimmed.startsWith("content://")) {
            return null;
        }
        return new File(trimmed);
    }

    private static boolean isJpegFile(File file) {
        byte[] header = new byte[2];
        try (FileInputStream in = new FileInputStream(file)) {
            int read = in.read(header);
            return read == 2 && (header[0] & 0xFF) == 0xFF && (header[1] & 0xFF) == 0xD8;
        } catch (IOException ignored) {
            return false;
        }
    }
}
