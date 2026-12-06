// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketI18n.java
// Java / Android API 26+ / Bilingual English (default) & Vietnamese localization engine for Locket Patches UI

package io.github.ryuuseiakira.locket.extension;

import android.content.Context;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Provides bilingual English (default) and Vietnamese localization across all Locket Patches
 * dialogs, feature toggles, option pickers, search normalization, and toasts.
 *
 * <p>Defaults to English ({@code "en"}) and supports instant live switching to Vietnamese
 * ({@code "vi"}) persisted in {@code lp_language} via {@link LocketPatchesSettings}.
 *
 * <p>Adapted from {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
@SuppressWarnings("unused")
public final class LocketI18n {

    public static final String PREF_LANGUAGE = "lp_language";
    public static final String LANG_EN = "en";
    public static final String LANG_VI = "vi";

    private static volatile String inMemoryLanguage;

    private LocketI18n() {
    }

    /** Normalizes any language tag to {@code "vi"} or {@code "en"} (default {@code "en"}). */
    public static String normalizeLanguage(String raw) {
        if (raw != null && LANG_VI.equalsIgnoreCase(raw.trim())) {
            return LANG_VI;
        }
        return LANG_EN;
    }

    /** Returns the active language code: {@code "en"} (default) or {@code "vi"}. */
    public static String getLanguage() {
        String stored = LocketPatchesSettings.getExtraString(PREF_LANGUAGE, "");
        if (stored != null && !stored.isEmpty()) {
            return normalizeLanguage(stored);
        }
        String cached = inMemoryLanguage;
        return cached != null ? cached : LANG_EN;
    }

    /** Persists the active UI language ({@code "en"} or {@code "vi"}) live into preferences. */
    public static void setLanguage(Context context, String lang) {
        String normalized = normalizeLanguage(lang);
        inMemoryLanguage = normalized;
        LocketPatchesSettings.setExtraString(context, PREF_LANGUAGE, normalized);
    }

    /** Returns {@code true} when Vietnamese UI mode is active (default is {@code false} / English). */
    public static boolean isVietnamese() {
        return LANG_VI.equals(getLanguage());
    }

    /** Selects English or Vietnamese text based on the active language (English first). */
    public static String t(String en, String vi) {
        return isVietnamese() ? vi : en;
    }

    /** Alias with Vietnamese-first argument order for internal convenience. */
    public static String tr(String vi, String en) {
        return isVietnamese() ? vi : en;
    }

    /**
     * Normalizes text to lowercase ASCII with Vietnamese diacritics stripped (NFD decomposition +
     * {@code đ}/{@code Đ} mapped to {@code d}, {@code ×} to {@code x}, en/em dashes to {@code -},
     * collapsed whitespace runs, and trimmed) for diacritic-insensitive bilingual search.
     */
    public static String normalizeForSearch(String input) {
        if (input == null || input.isEmpty()) {
            return "";
        }
        String lower = input.toLowerCase(Locale.US)
                .replace('\u0111', 'd')
                .replace('\u0110', 'd')
                .replace('\u00D7', 'x')
                .replace('\u2013', '-')
                .replace('\u2014', '-');
        String nfd = Normalizer.normalize(lower, Normalizer.Form.NFD);
        StringBuilder out = new StringBuilder(nfd.length());
        boolean prevSpace = true;
        for (int i = 0; i < nfd.length(); i++) {
            char c = nfd.charAt(i);
            if (Character.getType(c) == Character.NON_SPACING_MARK) {
                continue;
            }
            if (Character.isWhitespace(c)) {
                if (!prevSpace) {
                    out.append(' ');
                    prevSpace = true;
                }
            } else {
                out.append(c);
                prevSpace = false;
            }
        }
        int len = out.length();
        if (len > 0 && out.charAt(len - 1) == ' ') {
            out.setLength(len - 1);
        }
        return out.toString();
    }

    /** Compatibility alias for {@link #normalizeForSearch(String)}. */
    public static String normalizeSearch(String input) {
        return normalizeForSearch(input);
    }

    public static String sectionHeader(LocketPatchFeature.Section section) {
        if (section == null) {
            return "";
        }
        if (!isVietnamese()) {
            return section.header;
        }
        return vietnameseSectionHeader(section);
    }

    static String vietnameseSectionHeader(LocketPatchFeature.Section section) {
        if (section == null) {
            return "";
        }
        switch (section) {
            case GOLD_APPEARANCE:
                return "LOCKET GOLD & GIAO DIỆN";
            case CAMERA_MEDIA:
                return "CAMERA & PHƯƠNG TIỆN";
            case FEED_PRIVACY:
                return "BẢNG TIN & RIÊNG TƯ";
            case SYSTEM_TOOLS:
                return "TIỆN ÍCH & CÔNG CỤ";
            default:
                return section.header;
        }
    }

    public static String toggleModeLabel(LocketPatchFeature.ToggleMode mode) {
        if (mode == null) {
            return "";
        }
        if (!isVietnamese()) {
            return mode.label;
        }
        return vietnameseToggleModeLabel(mode);
    }

    static String vietnameseToggleModeLabel(LocketPatchFeature.ToggleMode mode) {
        if (mode == null) {
            return "";
        }
        switch (mode) {
            case LIVE:
                return "TỨC THÌ";
            case RESTART:
                return "KHỞI ĐỘNG LẠI";
            case PATCH_TIME:
                return "KHI VÁ";
            default:
                return mode.label;
        }
    }

    public static String logModeLabel(LocketPatchesLogger.LogMode mode) {
        if (mode == null) {
            return "";
        }
        if (!isVietnamese()) {
            return mode.label;
        }
        switch (mode) {
            case OFF:
                return "Tắt";
            case STANDARD:
                return "Tiêu chuẩn";
            case DETAILED:
                return "Chi tiết";
            default:
                return mode.label;
        }
    }

    public static String logModeDescription(LocketPatchesLogger.LogMode mode) {
        if (mode == null) {
            return "";
        }
        if (!isVietnamese()) {
            return mode.description;
        }
        switch (mode) {
            case OFF:
                return "Tắt toàn bộ nhật ký lỗi, Logcat và ghi nhận sự cố";
            case STANDARD:
                return "Ghi lại lỗi, cảnh báo và sự kiện phiên chạy (Mặc định)";
            case DETAILED:
                return "Ghi chi tiết hook, cầu nối runtime, intent và dấu vết video";
            default:
                return mode.description;
        }
    }

    /** Returns the localized display title for any of the 82 {@link LocketPatchFeature} entries. */
    public static String featureTitle(LocketPatchFeature feature) {
        if (feature == null) {
            return "";
        }
        if (!isVietnamese()) {
            return feature.title;
        }
        String vi = vietnameseFeatureTitle(feature);
        return vi != null ? vi : feature.title;
    }

    /** Returns the localized display subtitle for any of the 82 {@link LocketPatchFeature} entries. */
    public static String featureSubtitle(LocketPatchFeature feature) {
        if (feature == null) {
            return "";
        }
        if (!isVietnamese()) {
            return feature.subtitle;
        }
        String vi = vietnameseFeatureSubtitle(feature);
        return vi != null ? vi : feature.subtitle;
    }

    /** Returns the localized display title for any of the 75 {@link LocketPatchOption} entries. */
    public static String optionTitle(LocketPatchOption option) {
        if (option == null) {
            return "";
        }
        if (!isVietnamese()) {
            return option.title;
        }
        String vi = vietnameseOptionTitle(option);
        return vi != null ? vi : option.title;
    }

    /** Returns the localized display subtitle for any of the 75 {@link LocketPatchOption} entries. */
    public static String optionSubtitle(LocketPatchOption option) {
        if (option == null) {
            return "";
        }
        if (!isVietnamese()) {
            return option.subtitle;
        }
        String vi = vietnameseOptionSubtitle(option);
        return vi != null ? vi : option.subtitle;
    }

    /**
     * Builds a language-independent search index blob containing both English and Vietnamese
     * section headers, toggle-mode labels, titles, and subtitles for {@code feature}.
     */
    static String bilingualFeatureSearchBlob(LocketPatchFeature feature) {
        if (feature == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(256);
        sb.append(feature.id).append(' ');
        if (feature.section != null) {
            sb.append(feature.section.header).append(' ')
                    .append(vietnameseSectionHeader(feature.section)).append(' ');
        }
        if (feature.mode != null) {
            sb.append(feature.mode.label).append(' ')
                    .append(vietnameseToggleModeLabel(feature.mode)).append(' ');
        }
        sb.append(feature.title).append(' ').append(feature.subtitle);
        String viTitle = vietnameseFeatureTitle(feature);
        if (viTitle != null) {
            sb.append(' ').append(viTitle);
        }
        String viSubtitle = vietnameseFeatureSubtitle(feature);
        if (viSubtitle != null) {
            sb.append(' ').append(viSubtitle);
        }
        return sb.toString();
    }

    /**
     * Builds a language-independent search index blob containing both English and Vietnamese
     * option titles, subtitles, units, and all preset values/labels for {@code option}.
     */
    static String bilingualOptionSearchBlob(LocketPatchOption option) {
        if (option == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(256);
        sb.append(option.id).append(' ')
                .append(option.title).append(' ')
                .append(option.subtitle);
        String viTitle = vietnameseOptionTitle(option);
        if (viTitle != null) {
            sb.append(' ').append(viTitle);
        }
        String viSubtitle = vietnameseOptionSubtitle(option);
        if (viSubtitle != null) {
            sb.append(' ').append(viSubtitle);
        }
        if (option.unit != null && !option.unit.isEmpty()) {
            sb.append(' ').append(option.unit)
                    .append(' ').append(vietnameseUnitLabel(option.unit));
        }
        if (option.presets != null) {
            for (LocketPatchOption.Preset p : option.presets) {
                if (p == null) {
                    continue;
                }
                sb.append(' ').append(p.value)
                        .append(' ').append(p.label);
                String viPreset = vietnamesePresetLabel(option, p.value, p.label);
                if (viPreset != null && !viPreset.equals(p.label)) {
                    sb.append(' ').append(viPreset);
                }
            }
        }
        return sb.toString();
    }

    /** Package-private lookup used by verification tests to assert 100% Vietnamese coverage. */
    static String vietnameseFeatureTitle(LocketPatchFeature feature) {
        if (feature == null) {
            return null;
        }
        switch (feature) {
            // GOLD_APPEARANCE (10)
            case UNLOCK_GOLD:
                return "Mở khóa Locket Gold";
            case GOLD_RING:
                return "Viền vàng ảnh đại diện";
            case GOLD_BADGE:
                return "Huy hiệu trái tim Gold";
            case BACKGROUND_BLUR:
                return "Làm mờ nền kính mờ";
            case DISABLE_HAPTICS:
                return "Tắt phản hồi rung";
            case DEFAULT_START_TAB:
                return "Tab mở mặc định khi vào ứng dụng";
            case HIGH_REFRESH_RATE:
                return "Ép tần số quét cao (120Hz)";
            case AMOLED_BACKDROP_THEME:
                return "Giao diện nền đen AMOLED & bảng màu tối";
            case APP_ICON_STUDIO:
                return "Kho 35 biểu tượng ứng dụng (App Icon Studio)";
            case FLASHLIST_GALLERY:
                return "Tăng tốc cuộn Lịch sử (FlashList)";
            // CAMERA_MEDIA (38: 32 existing + 6 Wave D)
            case FAST_CAMERA:
                return "Chụp camera siêu nhanh";
            case REMOVE_WATERMARKS:
                return "Xóa logo watermark khi chia sẻ";
            case VIDEO_UPLOAD:
                return "Đăng video từ thư viện";
            case DEFAULT_BACK_CAMERA:
                return "Mặc định mở camera sau";
            case HIGH_QUALITY_MEDIA:
                return "Ảnh & video chất lượng cao";
            case UNLOCK_OVERLAYS:
                return "Mở khóa toàn bộ nhãn chú thích";
            case SAVE_MOMENTS:
                return "Lưu & chia sẻ mọi khoảnh khắc";
            case UNLIMITED_CAPTIONS:
                return "Chú thích không giới hạn";
            case UNMIRROR_SELFIE:
                return "Chống lật gương camera trước";
            case UNLOCK_QR_CODE:
                return "Mở khóa mã QR & máy quét QR";
            case VIDEO_PASSTHROUGH:
                return "Giữ nguyên chất lượng video vuông";
            case SMOOTH_CAMERA_RENDER:
                return "Làm mượt giao diện camera";
            case PREVENT_DOUBLE_SHUTTER:
                return "Chống chụp đúp hai lần";
            case CAMERA_GRID_OVERLAY:
                return "Lưới căn bố cục camera";
            case ZOOM_TAP_STOPS:
                return "Tùy chỉnh các mức zoom nhanh";
            case VOLUME_ZOOM_AND_TIMER:
                return "Zoom bằng phím âm lượng & hẹn giờ";
            case FORCE_SILENT_SHUTTER:
                return "Ép tắt tiếng chụp ảnh";
            case SELFIE_SCREEN_FLASH:
                return "Tăng sáng đèn Flash màn hình Selfie";
            case ALWAYS_ON_TORCH:
                return "Đèn Flash chiếu sáng liên tục (Nhấn giữ)";
            case BULK_SAVE_MOMENTS:
                return "Tải hàng loạt khoảnh khắc";
            case VIDEO_PLAYBACK_CONTROL:
                return "Kiểm soát tự phát video & tiết kiệm 4G";
            case MICROPHONE_AUDIO:
                return "Quay video kèm âm thanh (Mic)";
            case FIX_WEATHER_LOCATION_OVERLAYS:
                return "Sửa lỗi Thời tiết & Vị trí";
            case AUTO_SAVE_SENT_MOMENTS:
                return "Tự động lưu ảnh/video bạn vừa gửi";
            case CAMERA_EXPOSURE_FOCUS:
                return "Chỉnh sáng phần cứng (EV), vòng lấy nét & lọc 2 ống kính";
            case WEATHER_LOCATION_SPOOFER:
                return "Giả lập nhãn Thời tiết & Vị trí trực tiếp";
            case CAP_CAMERA_PHOTO_RESOLUTION:
                return "Giới hạn độ phân giải camera (1440×1920)";
            case FASTER_PHOTO_FALLBACK:
                return "Chụp ảnh siêu tốc ZSL & chỉnh nén JPEG";
            case FORCE_JPEG_UPLOADS:
                return "Ép tải ảnh chuẩn JPEG sắc nét (Tắt WebP)";
            case CAMERA_BRIGHTNESS_BOOST:
                return "Tăng sáng màn hình tối đa (Đèn Selfie)";
            case CAMERA_ORIENTATION_ROTATION:
                return "Xoay camera theo hướng cầm máy";
            case CAMERA_ROLL_HOME_PREVIEW:
                return "Xem trước ảnh thư viện trên camera";
            case LIVE_CAMERA_FILTERS:
                return "Bộ lọc màu Camera trực tiếp (iOS & Phim)";
            case NO_CROP_GALLERY_FIT:
                return "Chống cắt vuông ảnh thư viện (Nền mờ / Polaroid)";
            case RETRO_DATE_STAMP:
                return "Đóng dấu ngày máy phim Retro";
            case PRO_CAMERA_STUDIO:
                return "Hiệu ứng Pro-Mist, khung Leica 35mm & ghép ảnh Photobooth";
            case VIDEO_FILTERS_AND_STAMP:
                return "Bộ lọc GPU, đóng dấu ngày & không cắt cho Video";
            case VIETNAMESE_CAPTION_PRESETS:
                return "Kho Caption Tiếng Việt Gen Z (Trend VN)";
            // FEED_PRIVACY (27)
            case GHOST_MODE:
                return "Chế độ ẩn danh xem Locket";
            case CHAT_GHOST_MODE:
                return "Chế độ ẩn danh tin nhắn";
            case UNSEND_DELETE:
                return "Thu hồi & xóa mọi lúc";
            case ANTI_UNSEND:
                return "Chống thu hồi tin nhắn";
            case COPY_TEXT:
                return "Nhấn giữ sao chép chú thích";
            case FULL_RES_AVATAR_SAVE:
                return "Xem & lưu ảnh đại diện full HD";
            case UNLOCK_CATCH_UP:
                return "Mở khóa thẻ Catch Up";
            case CUSTOM_QUICK_REACTIONS:
                return "Tùy chỉnh biểu cảm nhanh";
            case ACCOUNT_EXPORT_LINK:
                return "Xuất dữ liệu & sao chép link hồ sơ";
            case SCREENSHOT_PRIVACY:
                return "Riêng tư chụp & quay màn hình";
            case REMOVE_ADS:
                return "Chặn toàn bộ quảng cáo";
            case HIDE_UPSELLS:
                return "Ẩn lời mời nâng cấp & giới thiệu";
            case BYPASS_UPDATES:
                return "Bỏ qua ép cập nhật";
            case DISABLE_TRACKING:
                return "Tắt theo dõi & thống kê";
            case FIX_HISTORY_REACTIONS:
                return "Sửa lỗi thả cảm xúc trong Lịch sử";
            case EXACT_TIMESTAMPS:
                return "Hiển thị giờ chính xác";
            case APP_CHAT_LOCK:
                return "Khóa ứng dụng & Chat bằng sinh trắc học";
            case LOCAL_FRIEND_MUTE:
                return "Ẩn bài bạn bè khỏi Lịch sử (cục bộ)";
            case FRIEND_NOTIF_MUTE:
                return "Tắt thông báo theo từng bạn bè";
            case CHAT_EXPORT:
                return "Xuất lịch sử cuộc trò chuyện";
            case NOTIFICATION_PRIVACY_SHIELD:
                return "Khiên ẩn nội dung thông báo đẩy";
            case RECENTS_PRIVACY_SHIELD:
                return "Ẩn màn hình Locket trong Đa nhiệm (Recents)";
            case MONTHLY_REWIND_247:
                return "Mở khóa Video Recap Tháng 24/7";
            case USERNAME_IN_FRIEND_LISTS:
                return "Hiện @username trong danh sách bạn bè";
            case AUTO_SAVE_VIP_MOMENTS:
                return "Tự động lưu ảnh/video đến từ bạn bè VIP";
            case HIDE_ROLLCALL_BANNERS:
                return "Ẩn banner quảng bá Rollcall";
            case HIDE_HISTORY_FRIEND_CARD:
                return "Ẩn thẻ gợi ý kết bạn & mẹo nổi";
            // SYSTEM_TOOLS (7)
            case REMOTE_CONFIG_EXPLORER:
                return "Ghi đè Firebase Remote Config";
            case WIDGET_CONTROL:
                return "Điều khiển làm mới Widget";
            case STREAK_NUDGE_SILENCER:
                return "Tắt thông báo nhắc chuỗi & Rollcall";
            case CLEAN_MINIMAL_WIDGET:
                return "Widget màn hình chính tối giản (Clean Widget)";
            case BYPASS_RECAPTCHA_GATES:
                return "Gỡ sạch chốt reCAPTCHA lỗi trên bản vá";
            case KEEP_SCREEN_AWAKE:
                return "Giữ màn hình luôn sáng";
            case LOCKET_WRAPPED_STATS:
                return "Locket Wrapped & bảng thống kê tương tác";
            case KEEP_DELETED_LOCKETS:
                return "Giữ lại Locket bạn bè đã xóa";
            case KEEP_HOLIDAY_CAPTIONS:
                return "Giữ chú thích dịp lễ quanh năm";
            case MUSIC_CAPTION:
                return "Mở thẻ chú thích Nhạc (Now Playing)";
            case GOLD_COLOR:
                return "Đổi màu chủ đạo Locket Gold";
            case CUSTOM_FONT:
                return "Đổi phông chữ hệ thống tùy chỉnh";
            default:
                return null;
        }
    }

    /** Package-private lookup used by verification tests to assert 100% Vietnamese coverage. */
    static String vietnameseFeatureSubtitle(LocketPatchFeature feature) {
        if (feature == null) {
            return null;
        }
        switch (feature) {
            // GOLD_APPEARANCE (10)
            case UNLOCK_GOLD:
                return "Mở tính năng Locket Gold phía máy khách, giữ icon ứng dụng, khung widget & giao diện tùy chỉnh";
            case GOLD_RING:
                return "Hiển thị viền vàng #FFB800 quanh ảnh đại diện cục bộ (vẫn giữ màu viền riêng nếu có)";
            case GOLD_BADGE:
                return "Hiển thị huy hiệu trái tim Gold trên Locket & hồ sơ của riêng bạn";
            case BACKGROUND_BLUR:
                return "Bật hiệu ứng kính mờ trên thanh điều hướng, thanh trả lời và các bảng kéo";
            case DISABLE_HAPTICS:
                return "Tắt rung phản hồi khi bấm camera, chuyển tab và các nút giao diện";
            case DEFAULT_START_TAB:
                return "Chọn tab mở sẵn khi mở Locket từ màn hình chính (Camera, Lịch sử hoặc Chat) mà không ảnh hưởng Widget/thông báo";
            case HIGH_REFRESH_RATE:
                return "Khóa cửa sổ Locket ở tần số quét màn hình tối đa (120Hz/90Hz/60Hz), chặn máy tự hạ xuống 60Hz khi lướt";
            case AMOLED_BACKDROP_THEME:
                return "Thay màu nền động ở Lịch sử thành đen tuyền AMOLED (#000000) hoặc 6 bảng màu tối sang trọng không cần khởi động lại";
            case APP_ICON_STUDIO:
                return "Đổi tức thì giữa toàn bộ 35 biểu tượng Gold, Pastel 3D, Neon, Waves, Hoa & Năm Ngọ tích hợp sẵn";
            case FLASHLIST_GALLERY:
                return "Bật bộ cuộn FlashList hiệu năng cao giúp lướt lưới Lịch sử 120Hz siêu mượt";
            // CAMERA_MEDIA (38)
            case FAST_CAMERA:
                return "Chụp nhanh khung xem trước trên Android 14+ (đổi HDR/thiếu sáng lấy tốc độ)";
            case REMOVE_WATERMARKS:
                return "Gỡ chữ & logo Locket khi chia sẻ ảnh — có tác dụng ngay lập tức";
            case VIDEO_UPLOAD:
                return "Cho phép chọn video từ thư viện kèm giữ nguyên âm thanh gốc — tùy chỉnh dung lượng tối đa bên dưới";
            case DEFAULT_BACK_CAMERA:
                return "Mở sẵn camera sau mỗi khi vào ứng dụng thay vì camera selfie";
            case HIGH_QUALITY_MEDIA:
                return "Tải ảnh sắc nét (92%, 1440px+), quay video 1080p dài hơn và tải ảnh gốc trong Lịch sử";
            case UNLOCK_OVERLAYS:
                return "Mở khóa Nhạc, Thời tiết, Vị trí, Đánh giá, Chuỗi & mọi nhãn trang trí 24/7";
            case SAVE_MOMENTS:
                return "Mở khóa chia sẻ bài bị giới hạn, xuất thẳng video MP4 và xóa watermark Rewind";
            case UNLIMITED_CAPTIONS:
                return "Tăng giới hạn dòng/ký tự chú thích (12 dòng / 1.000 ký tự) & hiện đủ nội dung trong Lịch sử";
            case UNMIRROR_SELFIE:
                return "Lật ngang ảnh selfie camera trước để ảnh đăng lên giống đúng khung xem trước";
            case UNLOCK_QR_CODE:
                return "Bật thẻ hồ sơ QR 3D cảm biến nghiêng và máy quét mã QR kết bạn trong camera";
            case VIDEO_PASSTHROUGH:
                return "Bỏ qua nén lại bằng Media3 nếu video đã khớp khung vuông & giới hạn dung lượng 10 MB";
            case SMOOTH_CAMERA_RENDER:
                return "Đưa cấu hình CameraConfig ra khỏi luồng JS đồng bộ giúp giao diện camera mượt hơn";
            case PREVENT_DOUBLE_SHUTTER:
                return "Chỉ chụp dự phòng ảnh đầy đủ khi khung xem trước thực sự chưa có ảnh";
            case CAMERA_GRID_OVERLAY:
                return "Vẽ lưới căn khung & nút bật nhanh trên màn hình chụp — không dính vào ảnh chụp";
            case ZOOM_TAP_STOPS:
                return "Tùy biến chu kỳ các mức zoom khi chạm nút zoom (vd: 0.5× · 1× · 2× · 3×)";
            case VOLUME_ZOOM_AND_TIMER:
                return "Dùng phím âm lượng để zoom (hoặc chụp/chỉnh loa) và thêm hẹn giờ đếm ngược 1–60 giây";
            case FORCE_SILENT_SHUTTER:
                return "Tắt hoàn toàn tiếng màn trập kể cả khi Remote Config bật hoặc máy vùng Nhật/Hàn";
            case SELFIE_SCREEN_FLASH:
                return "Đẩy độ sáng màn hình lên 100% trước khi chụp đèn selfie và tùy chỉnh tông màu đèn (Trắng, Ấm, Hồng, Vàng)";
            case ALWAYS_ON_TORCH:
                return "Nhấn giữ biểu tượng đèn Flash để bật đèn pin LED chiếu sáng liên tục khi xem trước, chụp ảnh và quay video";
            case BULK_SAVE_MOMENTS:
                return "Tải hàng loạt toàn bộ ảnh & video đã tải trong Lịch sử về DCIM/Locket nguyên chất lượng, giữ nguyên ngày chụp & chống trùng";
            case VIDEO_PLAYBACK_CONTROL:
                return "Phát video toàn màn hình có tiếng, nút loa góc trên phải, chạm phát/tạm dừng và kiểm soát tự phát / tiết kiệm 4G";
            case MICROPHONE_AUDIO:
                return "Quay video kèm âm thanh micro & thêm nút bật/tắt mic tức thì ngay trong khay công cụ camera";
            case FIX_WEATHER_LOCATION_OVERLAYS:
                return "Khôi phục nhãn Thời tiết (MET Norway / wttr.in / Open-Meteo) & tìm Vị trí (OSM) bị chặn do App Check";
            case AUTO_SAVE_SENT_MOMENTS:
                return "Tự động lưu một bản sạch sắc nét vào DCIM/Locket cho mỗi khoảnh khắc ảnh/video bạn bấm gửi";
            case CAMERA_EXPOSURE_FOCUS:
                return "Chỉnh bù sáng phần cứng EV (-2.0..+2.0), vòng lấy nét vàng kiểu iOS khi chạm và đặt bộ lọc riêng cho camera trước";
            case WEATHER_LOCATION_SPOOFER:
                return "Tùy chỉnh nhiệt độ, biểu tượng thời tiết, ngày/đêm và tên thành phố bất kỳ cho nhãn Thời tiết & Vị trí của Locket";
            case CAP_CAMERA_PHOTO_RESOLUTION:
                return "Hạ mức mặc định của VisionCamera từ 12MP UHD_4_3 xuống 1440×1920 FHD_4_3 giúp chụp nhanh gấp ~4 lần";
            case FASTER_PHOTO_FALLBACK:
                return "Chuyển ống kính dự phòng sang ưu tiên tốc độ ZSL và cho phép chỉnh trực tiếp chất lượng JPEG camera (60–100%)";
            case FORCE_JPEG_UPLOADS:
                return "Tắt ép nén WebP thumbnail của Android để tải ảnh chuẩn JPEG sắc nét đồng bộ chất lượng với iOS";
            case CAMERA_BRIGHTNESS_BOOST:
                return "Đẩy độ sáng màn hình lên 100% làm đèn trợ sáng selfie đêm — có nút mặt trời trên khay camera";
            case CAMERA_ORIENTATION_ROTATION:
                return "Mở khóa xoay nút điều khiển & xoay hướng ảnh tự động khi cầm máy chụp ngang";
            case CAMERA_ROLL_HOME_PREVIEW:
                return "Hiển thị ảnh thu nhỏ mới nhất từ thư viện ngay trên màn hình chụp chính của Locket";
            case LIVE_CAMERA_FILTERS:
                return "15 bộ lọc màu GPU trực tiếp trên khung ngắm & ảnh chụp (iOS Sống động, CPM35, D Classic, GRD R, Fuji, Kodak 90s, Noir...)";
            case NO_CROP_GALLERY_FIT:
                return "Giữ trọn ảnh dọc/ngang từ thư viện không bị cắt mất đầu/chân bằng nền mờ Gaussian hoặc khung Polaroid cổ điển";
            case RETRO_DATE_STAMP:
                return "In dấu ngày giờ kiểu máy phim thập niên 90 phát sáng ('26 12 06) ở góc ảnh bạn chọn trên ảnh chụp & ảnh đăng lên";
            case PRO_CAMERA_STUDIO:
                return "Thêm quầng sáng mờ ảo Pro-Mist, khung Leica/cuộn phim 35mm Kodak và studio ghép ảnh Photobooth 2×2 / 4 ảnh tích hợp sẵn";
            case VIDEO_FILTERS_AND_STAMP:
                return "Áp trực tiếp bộ lọc màu phim GPU, đóng dấu ngày Retro hoặc giữ nguyên khung hình không cắt cho video qua Media3";
            case VIETNAMESE_CAPTION_PRESETS:
                return "Thêm 12 thẻ chú thích tiếng Việt chuyển sắc siêu trend (🇻🇳 Trend VN), 8 mẫu Ideas & studio tạo tối đa 16 thẻ riêng";
            // FEED_PRIVACY (27)
            case GHOST_MODE:
                return "Không báo đã xem Locket của bạn bè và thêm nút con mắt để tự đánh dấu đã xem";
            case CHAT_GHOST_MODE:
                return "Ẩn trạng thái đã đọc trong chat 1-1 & nhóm (vẫn xóa chấm đỏ) và thêm nút tự đánh dấu";
            case UNSEND_DELETE:
                return "Mở thu hồi tin nhắn nhóm, gỡ giới hạn 24 giờ ở chat 1-1 và xóa mọi khoảnh khắc";
            case ANTI_UNSEND:
                return "Giữ lại tin nhắn chat 1-1 & nhóm khi đối phương thu hồi (lưu bền qua lần khởi động lại & tự xóa theo hạn)";
            case COPY_TEXT:
                return "Nhấn giữ chú thích bất kỳ để sao chép tức thì, hỗ trợ cả khoảnh khắc trong chat nhóm";
            case FULL_RES_AVATAR_SAVE:
                return "Nhấn giữ ảnh đại diện bất kỳ để phóng to độ phân giải gốc và lưu về máy";
            case UNLOCK_CATCH_UP:
                return "Bật chồng thẻ vuốt Catch Up cho bài chưa xem & mục xem trước trong Cài đặt";
            case CUSTOM_QUICK_REACTIONS:
                return "Thay thanh cảm xúc nhanh mặc định bằng bộ emoji tự chọn của riêng bạn";
            case ACCOUNT_EXPORT_LINK:
                return "Mở mục Xuất dữ liệu tài khoản trong Quyền riêng tư và nút sao chép nhanh link hồ sơ";
            case SCREENSHOT_PRIVACY:
                return "Chặn cảnh báo chụp màn hình Android 14+, gỡ FLAG_SECURE & chặn Sentry chụp màn hình";
            case REMOVE_ADS:
                return "Tắt quảng cáo trong Lịch sử, chặn báo cáo quảng cáo và vô hiệu hóa SDK Nimbus";
            case HIDE_UPSELLS:
                return "Ẩn nút đăng ký Gold, hộp thoại mời nâng cấp và thông báo giới thiệu bạn bè";
            case BYPASS_UPDATES:
                return "Chặn cửa sổ ép cập nhật, luồng cập nhật Google Play và hộp thoại xin đánh giá";
            case DISABLE_TRACKING:
                return "Vô hiệu hóa AppsFlyer, Amplitude, Sentry và Firebase Analytics / Crashlytics / Sessions";
            case FIX_HISTORY_REACTIONS:
                return "Tự thêm cờ from_memory: true để thả cảm xúc trong Lịch sử ghi nhận chuẩn lên máy chủ";
            case EXACT_TIMESTAMPS:
                return "Hiển thị giờ và ngày chính xác thay cho dạng tương đối (2 giờ, 3 ngày) khắp ứng dụng";
            case APP_CHAT_LOCK:
                return "Khóa Locket và/hoặc mục Chat bằng vân tay, khuôn mặt hoặc mã PIN kèm màn chắn che ảnh xem trước đa nhiệm";
            case LOCAL_FRIEND_MUTE:
                return "Ẩn khoảnh khắc của bạn bè đã chọn khỏi Lịch sử & Catch Up cục bộ mà không hủy kết bạn hay báo họ biết";
            case FRIEND_NOTIF_MUTE:
                return "Tắt thông báo đẩy (ảnh, nhóm, cảm xúc, Rollcall) từ bạn bè đã chọn tức thì, tùy chọn vẫn nhận tin nhắn 1-1";
            case CHAT_EXPORT:
                return "Xuất toàn bộ cuộc trò chuyện 1-1 (gộp cả tin nhắn thu hồi đã giữ) và Nhóm chat ra tệp .txt hoặc .json";
            case NOTIFICATION_PRIVACY_SHIELD:
                return "Ẩn tên người gửi, nội dung tin nhắn và ảnh xem trước trên màn hình khóa hoặc mọi thông báo đẩy tức thì";
            case RECENTS_PRIVACY_SHIELD:
                return "Che trắng thẻ xem trước Locket trong trình chuyển đổi ứng dụng mà không cần bật khóa vân tay hay chặn chụp màn hình";
            case MONTHLY_REWIND_247:
                return "Mở khóa tạo & xem video tổng kết Monthly Rewind bất kỳ ngày nào trong tháng thay vì chỉ cuối tháng";
            case USERNAME_IN_FRIEND_LISTS:
                return "Luôn hiển thị @username dưới tên người dùng trong tìm kiếm và gợi ý kết bạn";
            case AUTO_SAVE_VIP_MOMENTS:
                return "Tự động tải ngầm toàn bộ ảnh & video mới từ các bạn bè được gắn sao VIP vào thư mục DCIM/Locket/VIP không trùng lặp";
            case HIDE_ROLLCALL_BANNERS:
                return "Ẩn các banner mời dùng Rollcall trên màn hình chính & hồ sơ nhưng vẫn xem được bài bạn bè";
            case HIDE_HISTORY_FRIEND_CARD:
                return "Xóa thẻ gợi ý thêm bạn bị chèn trong Lịch sử và tự tắt các mẹo QR / tên người dùng";
            // SYSTEM_TOOLS (7)
            case REMOTE_CONFIG_EXPLORER:
                return "Áp dụng giá trị ghi đè Firebase Remote Config cục bộ (tức thì với Native, khởi động lại với JS)";
            case WIDGET_CONTROL:
                return "Tùy chỉnh chu kỳ cập nhật Widget ngoài màn hình chính hoặc mở ẩn thẳng vào camera";
            case STREAK_NUDGE_SILENCER:
                return "Mở bảng Cài đặt thông báo ẩn và tắt nhắc chuỗi hằng ngày cùng thông báo Rollcall";
            case CLEAN_MINIMAL_WIDGET:
                return "Tùy chọn ẩn chữ chú thích, ảnh đại diện người gửi, số chưa đọc/chuỗi hoặc khung viền trên Widget màn hình chính tức thì";
            case BYPASS_RECAPTCHA_GATES:
                return "Tắt các chốt reCAPTCHA Android bị lỗi chữ ký trên bản vá (kết bạn, vào nhóm, đổi username, xuất dữ liệu & đăng ký)";
            case KEEP_SCREEN_AWAKE:
                return "Giữ màn hình không tắt hay giảm sáng khi đang mở Locket (tiện chụp hẹn giờ & đọc chat)";
            case LOCKET_WRAPPED_STATS:
                return "Bảng thống kê ngoại tuyến 100% (Top bạn thân, chuỗi ngày, khung giờ đỉnh) kèm nút xuất thẻ Wrapped 1080×1080 để đăng Locket";
            case KEEP_DELETED_LOCKETS:
                return "Giữ lại các khoảnh khắc đã lưu đệm trong Lịch sử sau khi bạn bè xóa (bạn vẫn xóa Locket của mình bình thường)";
            case KEEP_HOLIDAY_CAPTIONS:
                return "Bỏ giới hạn ngày/giờ của các nhãn chú thích dịp lễ từ Remote Config để dùng quanh năm";
            case MUSIC_CAPTION:
                return "Khôi phục thẻ chú thích bài hát đang phát (Now Playing) vốn bị ẩn trên Android";
            case GOLD_COLOR:
                return "Đổi tông màu vàng Gold của giao diện, huy hiệu và hồ sơ sang màu khác trong bảng màu gốc khi vá";
            case CUSTOM_FONT:
                return "Thay phông chữ giao diện Locket bằng phông hệ thống Android tùy chọn (giữ nguyên toàn bộ bộ icon vector)";
            default:
                return null;
        }
    }

    /** Package-private lookup used by verification tests to assert 100% Vietnamese coverage. */
    static String vietnameseOptionTitle(LocketPatchOption option) {
        if (option == null) {
            return null;
        }
        switch (option) {
            case HQ_IMAGE_SIZE_PX:
                return "Kích thước ảnh tải lên";
            case HQ_IMAGE_QUALITY_PCT:
                return "Chất lượng nén JPEG";
            case HQ_VIDEO_RESOLUTION_PX:
                return "Độ phân giải quay video";
            case HQ_MAX_RECORDING_SEC:
                return "Thời lượng quay tối đa";
            case VIDEO_MAX_SIZE_MIB:
                return "Dung lượng video thư viện tối đa";
            case CAPTIONS_MAX_LINES:
                return "Số dòng chú thích tối đa";
            case CAPTIONS_MAX_MULTILINE_CHARS:
                return "Số ký tự tối đa (nhiều dòng)";
            case CAPTIONS_MAX_SINGLE_LINE_CHARS:
                return "Số ký tự tối đa (1 dòng)";
            case CAPTIONS_UNCAP_HISTORY:
                return "Hiện đầy đủ chú thích trong Lịch sử";
            case QUICK_REACTIONS_EMOJIS:
                return "Bộ emoji cảm xúc nhanh";
            case QUICK_REACTIONS_PIN_ORDER:
                return "Giữ cố định thứ tự emoji";
            case CATCH_UP_ALWAYS_OPEN:
                return "Luôn mở Catch Up khi chạm Widget";
            case UNSEND_SKIP_CONFIRMATION:
                return "Bỏ hộp thoại xác nhận";
            case GRID_STYLE:
                return "Kiểu lưới căn khung";
            case GRID_OPACITY_PCT:
                return "Độ đậm đường lưới";
            case GRID_QUICK_TOGGLE:
                return "Nút lưới trên khung ngắm";
            case ZOOM_TAP_STOPS_LIST:
                return "Danh sách mức zoom chạm nhanh";
            case TIMESTAMPS_24_HOUR:
                return "Định dạng giờ 24h";
            case TIMESTAMPS_ALWAYS_IN_CHAT:
                return "Luôn hiện giờ mọi tin nhắn";
            case WIDGET_REFRESH_MINUTES:
                return "Chu kỳ làm mới nền Widget";
            case ANTI_UNSEND_MODE:
                return "Chế độ lưu tin nhắn 1-1";
            case ANTI_UNSEND_RETENTION_HOURS:
                return "Tự xóa tin nhắn đã lưu sau";
            case ANTI_UNSEND_SHOW_BADGE:
                return "Gắn nhãn [unsent] lên tin thu hồi";
            case VOLUME_KEY_ACTION:
                return "Chức năng phím âm lượng";
            case CAMERA_SELF_TIMER_SEC:
                return "Hẹn giờ chụp camera";
            case TIMER_QUICK_TOGGLE:
                return "Nút hẹn giờ trên khung ngắm";
            case SILENCE_DAILY_STREAK_REMINDERS:
                return "Tắt nhắc chuỗi hằng ngày";
            case SILENCE_ROLLCALL_PROMPTS:
                return "Tắt lời nhắc Rollcall";
            case HIDE_STREAK_COUNTERS_UI:
                return "Ẩn số đếm chuỗi trên giao diện";
            case WIDGET_STEALTH_OPEN:
                return "Mở ẩn từ Widget thẳng vào camera";
            case APP_LOCK_SCOPE:
                return "Phạm vi khóa bảo mật";
            case APP_LOCK_TIMEOUT_SEC:
                return "Thời gian tự khóa lại";
            case DEFAULT_START_TAB_TARGET:
                return "Tab mở đầu khi vào app";
            case SELFIE_FLASH_TONE:
                return "Tông màu đèn Flash màn hình";
            case SELFIE_FLASH_PEAK_BRIGHTNESS:
                return "Đẩy độ sáng màn hình lên 100%";
            case SELFIE_FLASH_SETTLE_MS:
                return "Độ trễ ổn định ánh sáng đèn";
            case TORCH_HOLD_DELAY_MS:
                return "Thời gian nhấn giữ nút Flash";
            case TORCH_AUTO_OFF_AFTER_CAPTURE:
                return "Tự tắt đèn pin sau khi chụp";
            case FRIEND_MUTE_ALLOW_DMS:
                return "Vẫn nhận thông báo tin nhắn 1-1";
            case CHAT_EXPORT_FORMAT:
                return "Định dạng tệp xuất mặc định";
            case VIDEO_AUTOPLAY_MODE:
                return "Chế độ tự động phát video";
            case VIDEO_START_MUTED:
                return "Mặc định tắt tiếng khi phát video";
            case AUTO_SAVE_SENT_SCOPE:
                return "Loại nội dung tự động lưu";
            case NOTIF_PRIVACY_MODE:
                return "Chế độ ẩn thông báo";
            case NOTIF_PRIVACY_TEXT:
                return "Nội dung chữ thay thế";
            case WIDGET_HIDE_CAPTIONS:
                return "Ẩn chú thích & nhãn trên Widget";
            case WIDGET_HIDE_SENDER_AVATAR:
                return "Ẩn ảnh đại diện người gửi";
            case WIDGET_HIDE_BADGES:
                return "Ẩn huy hiệu chưa đọc & chuỗi lửa";
            case WIDGET_HIDE_FRAME:
                return "Ẩn khung viền trang trí Widget";
            case HIGH_REFRESH_RATE_MODE:
                return "Mức tần số quét mục tiêu";
            case BACKDROP_THEME_PRESET:
                return "Bảng màu nền giao diện";
            case CAMERA_EXPOSURE_EV_TENTHS:
                return "Bù sáng phần cứng (EV)";
            case EXPOSURE_QUICK_TOGGLE:
                return "Nút chỉnh EV nhanh trên khung ngắm";
            case FOCUS_RING_HUD:
                return "Vòng lấy nét vàng kiểu iOS";
            case VIP_AUTO_SAVE_SUBFOLDER:
                return "Lưu riêng vào thư mục DCIM/Locket/VIP";
            case SPOOF_WEATHER_ENABLED:
                return "Bật giả lập nhãn Thời tiết";
            case SPOOF_WEATHER_TEMP_C:
                return "Nhiệt độ giả lập (°C)";
            case SPOOF_WEATHER_CONDITION:
                return "Trạng thái thời tiết giả lập";
            case SPOOF_WEATHER_DAYLIGHT:
                return "Biểu tượng ban ngày (Mặt trời)";
            case SPOOF_LOCATION_ENABLED:
                return "Bật giả lập tìm kiếm Vị trí";
            case CAMERA_JPEG_QUALITY_PCT:
                return "Chất lượng JPEG đầu ra camera";
            // Wave D (14 options)
            case CAMERA_FILTER_PRESET:
                return "Bộ lọc màu camera đang dùng";
            case FILTER_QUICK_TOGGLE:
                return "Nút đổi bộ lọc trên khung ngắm";
            case CAMERA_FILTER_INTENSITY_PCT:
                return "Cường độ bộ lọc màu";
            case CAMERA_FILM_EFFECT:
                return "Hiệu ứng hạt phim 35mm & viền tối";
            case FRONT_CAMERA_FILTER_PRESET:
                return "Bộ lọc riêng cho Camera trước (Selfie)";
            case NO_CROP_FIT_STYLE:
                return "Kiểu khung chống cắt ảnh";
            case DATE_STAMP_STYLE:
                return "Kiểu dấu ngày máy phim";
            case DATE_STAMP_POSITION:
                return "Vị trí góc in dấu ngày";
            case DATE_STAMP_COLOR:
                return "Màu đèn LED dấu ngày";
            case PRO_MIST_BLOOM:
                return "Hiệu ứng tán sáng Pro-Mist";
            case ARCHIVAL_CAMERA_FRAME:
                return "Khung viền Leica / Phim 35mm";
            case VIDEO_FILTER_SYNC:
                return "Đồng bộ bộ lọc màu GPU cho Video";
            case VIDEO_DATE_STAMP_SYNC:
                return "Đóng dấu ngày Retro lên Video";
            case VIDEO_NO_CROP_FIT:
                return "Không cắt khung hình Video (Letterbox)";
            case CUSTOM_FONT_FAMILY:
                return "Kiểu phông chữ hệ thống";
            default:
                return null;
        }
    }

    /** Package-private lookup used by verification tests to assert 100% Vietnamese coverage. */
    static String vietnameseOptionSubtitle(LocketPatchOption option) {
        if (option == null) {
            return null;
        }
        switch (option) {
            case HQ_IMAGE_SIZE_PX:
                return "Độ phân giải ảnh tối đa gửi lên Locket (1020–2160 px)";
            case HQ_IMAGE_QUALITY_PCT:
                return "Mức chất lượng nén ảnh JPEG (80–100%)";
            case HQ_VIDEO_RESOLUTION_PX:
                return "Độ phân giải khung vuông khi quay video (720–2160p)";
            case HQ_MAX_RECORDING_SEC:
                return "Thời gian quay video tối đa mỗi lần (3–60 giây)";
            case VIDEO_MAX_SIZE_MIB:
                return "Giới hạn dung lượng video chọn từ thư viện trước khi nén (16–2047 MiB)";
            case CAPTIONS_MAX_LINES:
                return "Số dòng dọc tối đa trong khung nhập chú thích (4–30)";
            case CAPTIONS_MAX_MULTILINE_CHARS:
                return "Giới hạn ký tự cho chú thích nhiều dòng (200–5000)";
            case CAPTIONS_MAX_SINGLE_LINE_CHARS:
                return "Giới hạn ký tự cho chú thích 1 dòng trên nhãn (36–1000)";
            case CAPTIONS_UNCAP_HISTORY:
                return "Gỡ giới hạn cắt 4 dòng ở thẻ khoảnh khắc trong Lịch sử";
            case QUICK_REACTIONS_EMOJIS:
                return "Từ 1–9 emoji hiển thị trên thanh cảm xúc nhanh";
            case QUICK_REACTIONS_PIN_ORDER:
                return "Giữ đúng thứ tự bạn đặt thay vì tự sắp xếp theo tần suất dùng";
            case CATCH_UP_ALWAYS_OPEN:
                return "Mở Catch Up ngay cả khi không có khoảnh khắc mới chưa xem";
            case UNSEND_SKIP_CONFIRMATION:
                return "Thu hồi tin nhắn và xóa khoảnh khắc ngay không hỏi lại";
            case GRID_STYLE:
                return "Đường dẫn bố cục vẽ đè lên khung ngắm camera trực tiếp";
            case GRID_OPACITY_PCT:
                return "Độ rõ của đường lưới trên màn hình chụp (15–90%)";
            case GRID_QUICK_TOGGLE:
                return "Hiện nút lưới trên khung ngắm (chạm để bật/tắt, nhấn giữ để đổi kiểu)";
            case ZOOM_TAP_STOPS_LIST:
                return "Chu kỳ mức zoom khi chạm nút zoom (2–8 mức, từ 0.5× đến 10×)";
            case TIMESTAMPS_24_HOUR:
                return "Hiển thị 14:32 thay vì 2:32 PM ở mốc thời gian chính xác";
            case TIMESTAMPS_ALWAYS_IN_CHAT:
                return "Hiện giờ trên mọi bong bóng chat thay vì gộp tin nhắn gần nhau";
            case WIDGET_REFRESH_MINUTES:
                return "0 = Chỉ thủ công (thông báo đẩy vẫn chạy); <15 phút dùng AlarmManager";
            case ANTI_UNSEND_MODE:
                return "Kho đầy đủ bắt cả thu hồi ngoại tuyến & lưu qua khởi động lại; Lưu trực tiếp chỉ lưu lúc online; Chỉ RAM xóa khi tắt app";
            case ANTI_UNSEND_RETENTION_HOURS:
                return "Tự dọn tin nhắn thu hồi đã lưu (0 = Giữ mãi mãi, hoặc 1–8760 giờ)";
            case ANTI_UNSEND_SHOW_BADGE:
                return "Thêm tiền tố [unsent] vào trước tin nhắn đối phương đã thu hồi";
            case VOLUME_KEY_ACTION:
                return "Chọn hành động khi bấm nút Tăng / Giảm âm lượng ở màn hình camera";
            case CAMERA_SELF_TIMER_SEC:
                return "Đếm ngược trước khi chụp/quay (0 = Tắt, hoặc 1–60 giây; chạm nút chụp lần nữa để hủy)";
            case TIMER_QUICK_TOGGLE:
                return "Hiện nút hẹn giờ trên khung ngắm (chạm để đổi mức, nhấn giữ để tắt/bật lại)";
            case SILENCE_DAILY_STREAK_REMINDERS:
                return "Chặn thông báo DailyReminder cục bộ và hủy lịch nhắc hằng ngày tức thì";
            case SILENCE_ROLLCALL_PROMPTS:
                return "Chặn lời nhắc Rollcall hằng tuần nhưng vẫn giữ bài đăng & bình luận của bạn bè";
            case HIDE_STREAK_COUNTERS_UI:
                return "Ẩn biểu tượng đếm chuỗi lửa trên lịch và phần thống kê (khởi động lại để áp dụng)";
            case WIDGET_STEALTH_OPEN:
                return "Mở thẳng vào camera mà không bật Catch Up hay gửi thống kê mở từ Widget";
            case APP_LOCK_SCOPE:
                return "Chọn khóa khi mở ứng dụng, khóa riêng tab/hội thoại Chat, hoặc khóa cả hai";
            case APP_LOCK_TIMEOUT_SEC:
                return "Khoảng chờ trước khi yêu cầu xác thực lại (0 = khóa ngay lập tức, tối đa 3600 giây)";
            case DEFAULT_START_TAB_TARGET:
                return "Tab mở sẵn khi mở Locket bình thường từ biểu tượng (Widget & thông báo giữ nguyên)";
            case SELFIE_FLASH_TONE:
                return "Màu ánh sáng softbox cho đèn flash camera trước (khởi động lại để đổi màu)";
            case SELFIE_FLASH_PEAK_BRIGHTNESS:
                return "Tạm đẩy độ sáng màn hình lên tối đa khi bật flash selfie rồi tự trả lại (tức thì)";
            case SELFIE_FLASH_SETTLE_MS:
                return "Thời gian chờ màn hình sáng ổn định và cân bằng sáng trước khi chụp (200–1000 ms)";
            case TORCH_HOLD_DELAY_MS:
                return "Thời gian giữ biểu tượng Flash để bật/tắt đèn pin LED liên tục (200–1000 ms)";
            case TORCH_AUTO_OFF_AFTER_CAPTURE:
                return "Tự tắt đèn pin liên tục sau mỗi lần chụp ảnh hoặc quay video thay vì bật lại";
            case FRIEND_MUTE_ALLOW_DMS:
                return "Vẫn hiện thông báo tin nhắn riêng 1-1 từ bạn đã tắt tiếng (vẫn chặn ảnh, nhóm & Rollcall)";
            case CHAT_EXPORT_FORMAT:
                return "Định dạng tệp xuất ra khi sao lưu hội thoại 1-1 và Nhóm chat";
            case VIDEO_AUTOPLAY_MODE:
                return "Quy định khi nào video khoảnh khắc tự tải trước và tự phát";
            case VIDEO_START_MUTED:
                return "Tắt tiếng video ban đầu cho tới khi bạn chạm biểu tượng loa (TẮT = phát có tiếng)";
            case AUTO_SAVE_SENT_SCOPE:
                return "Chọn tự động lưu cả ảnh & video đã gửi, chỉ lưu ảnh hoặc chỉ lưu video";
            case NOTIF_PRIVACY_MODE:
                return "Chỉ ẩn xem trước ngoài màn hình khóa hoặc luôn ẩn tên/nội dung cả khi đã mở khóa máy";
            case NOTIF_PRIVACY_TEXT:
                return "Dòng chữ trung tính hiển thị thay cho tên người gửi và nội dung thật";
            case WIDGET_HIDE_CAPTIONS:
                return "Ẩn toàn bộ chữ chú thích, nhạc, thời tiết, vị trí và đánh giá trên Widget ngoài màn hình chính";
            case WIDGET_HIDE_SENDER_AVATAR:
                return "Ẩn vòng tròn ảnh đại diện của bạn bè ở góc dưới bên trái Widget";
            case WIDGET_HIDE_BADGES:
                return "Ẩn số bài chưa xem góc trên phải và huy hiệu chuỗi lửa góc trên trái Widget";
            case WIDGET_HIDE_FRAME:
                return "Gỡ lớp khung viền trang trí mùa lễ / Gold bao quanh ảnh trên Widget";
            case HIGH_REFRESH_RATE_MODE:
                return "Chế độ tần số quét ưu tiên áp cho cửa sổ ứng dụng Locket";
            case BACKDROP_THEME_PRESET:
                return "Màu nền tối cố định áp tức thì cho Lịch sử, dải chuyển màu ChromeRamp và mảng màu phụ";
            case CAMERA_EXPOSURE_EV_TENTHS:
                return "Điều chỉnh mức phơi sáng trực tiếp trên cảm biến camera (-2.0 EV tối hơn đến +2.0 EV sáng hơn)";
            case EXPOSURE_QUICK_TOGGLE:
                return "Hiển thị nút chỉnh nhanh mức EV trong thanh công cụ khung ngắm (chạm để đổi mức, giữ để về 0.0 EV)";
            case FOCUS_RING_HUD:
                return "Vẽ ô vuông lấy nét màu vàng có hiệu ứng thu phóng mượt kiểu iOS khi bạn chạm lấy nét trên khung ngắm";
            case VIP_AUTO_SAVE_SUBFOLDER:
                return "Tách riêng ảnh/video tự động lưu của bạn bè VIP vào album VIP riêng trong Thư viện";
            case SPOOF_WEATHER_ENABLED:
                return "Trả về nhiệt độ, biểu tượng thời tiết và trạng thái ngày/đêm do bạn đặt cho nhãn Thời tiết";
            case SPOOF_WEATHER_TEMP_C:
                return "Nhiệt độ theo độ C hiển thị trên nhãn Thời tiết (-30°C đến +50°C)";
            case SPOOF_WEATHER_CONDITION:
                return "Biểu tượng thời tiết chuẩn WeatherKit hiển thị kèm nhiệt độ";
            case SPOOF_WEATHER_DAYLIGHT:
                return "BẬT hiển thị biểu tượng nắng/ban ngày; TẮT hiển thị mặt trăng/ban đêm";
            case SPOOF_LOCATION_ENABLED:
                return "Đưa địa điểm tùy chỉnh của bạn lên vị trí đầu tiên khi gõ tìm vị trí trong Locket";
            case CAMERA_JPEG_QUALITY_PCT:
                return "Chất lượng nén JPEG trực tiếp truyền cho VisionCamera PhotoOutputOptions (60–100%)";
            // Wave D (14 options)
            case CAMERA_FILTER_PRESET:
                return "Áp dụng bộ lọc màu GPU theo thời gian thực lên khung ngắm, ảnh chụp & ảnh tải từ thư viện";
            case FILTER_QUICK_TOGGLE:
                return "Hiện nút 3 vòng tròn lọc màu trong khay công cụ camera (chạm để đổi màu, nhấn giữ để về Gốc)";
            case CAMERA_FILTER_INTENSITY_PCT:
                return "Điều chỉnh độ đậm nhạt của bộ lọc GPU trên khung ngắm trực tiếp & ảnh chụp (20–100%)";
            case CAMERA_FILM_EFFECT:
                return "Thêm viền tối phòng phim (Vignette) và/hoặc nhiễu hạt phim 35mm cổ điển vào ảnh chụp & ảnh thư viện";
            case FRONT_CAMERA_FILTER_PRESET:
                return "Tự động chuyển sang bộ lọc riêng (vd: Peach Glow / Hồng Pastel) khi bật camera trước để chụp selfie";
            case NO_CROP_FIT_STYLE:
                return "Chọn kiểu nền hoặc khung bao để giữ trọn ảnh dọc/ngang trong khung vuông 1:1";
            case DATE_STAMP_STYLE:
                return "Chọn định dạng & phong cách chữ ngày tháng in ở góc ảnh bạn chọn";
            case DATE_STAMP_POSITION:
                return "Chọn 1 trong 4 góc ảnh để in dấu ngày giờ máy phim";
            case DATE_STAMP_COLOR:
                return "Chọn tông màu phát sáng đèn LED quartz cho dấu ngày máy phim";
            case PRO_MIST_BLOOM:
                return "Tạo quầng tán sáng mềm mại ở vùng sáng & làm mịn ánh da kiểu kính lọc Tiffen Black Pro-Mist";
            case ARCHIVAL_CAMERA_FRAME:
                return "Đóng khung ảnh kèm dải thông số Leica chấm đỏ hoặc viền đục lỗ cuộn phim 35mm Kodak Portra 400";
            case VIDEO_FILTER_SYNC:
                return "Áp nguyên ma trận màu phim đang chọn vào video quay/tải lên bằng shader OpenGL của Media3";
            case VIDEO_DATE_STAMP_SYNC:
                return "Phủ lớp dấu ngày phim Retro lên video qua GPU OverlayEffect khi tính năng Đóng dấu ngày đang bật";
            case VIDEO_NO_CROP_FIT:
                return "Giữ trọn toàn bộ khung hình dọc/ngang của video tải lên trong khung vuông 1:1 thay vì tự cắt giữa";
            case CUSTOM_FONT_FAMILY:
                return "Chọn họ phông chữ Android cho chữ giao diện Locket (giữ nguyên icon; cần khởi động lại)";
            default:
                return null;
        }
    }

    public static String presetLabel(LocketPatchOption option, LocketPatchOption.Preset preset) {
        if (preset == null) {
            return "";
        }
        return presetLabel(option, preset.value, preset.label);
    }

    public static String presetLabel(LocketPatchOption option, String value, String fallback) {
        String safeFallback = fallback != null ? fallback : (value != null ? value : "");
        if (!isVietnamese() || option == null) {
            return safeFallback;
        }
        if (option == LocketPatchOption.FRONT_CAMERA_FILTER_PRESET) {
            if ("same".equals(value)) {
                return "Giống bộ lọc chính (Mặc định)";
            }
            if ("none".equals(value)) {
                return "Ảnh gốc (Tắt lọc trên Selfie)";
            }
            return presetLabel(LocketPatchOption.CAMERA_FILTER_PRESET, value, safeFallback);
        }
        return vietnamesePresetLabel(option, value, safeFallback);
    }

    static String vietnamesePresetLabel(LocketPatchOption option, String v, String fallback) {
        String safeFallback = fallback != null ? fallback : (v != null ? v : "");
        if (option == null) {
            return safeFallback;
        }
        switch (option) {
            case HQ_IMAGE_SIZE_PX:
                if ("1020".equals(v)) return "1020 px (Gốc)";
                if ("1440".equals(v)) return "1440 px (Mặc định)";
                if ("1920".equals(v)) return "1920 px (Full HD)";
                if ("2160".equals(v)) return "2160 px (4K — nên để chất lượng <= 92%)";
                return safeFallback;
            case HQ_IMAGE_QUALITY_PCT:
                if ("83".equals(v)) return "83% (Gốc)";
                if ("90".equals(v)) return "90% (An toàn cho 2160px / 4K)";
                if ("92".equals(v)) return "92% (Mặc định)";
                if ("95".equals(v)) return "95% (Cao — 1440px–1920px)";
                if ("100".equals(v)) return "100% (Tối đa — dễ lỗi trên 1440px)";
                return safeFallback;
            case HQ_VIDEO_RESOLUTION_PX:
                if ("720".equals(v)) return "720p (Gốc)";
                if ("1080".equals(v)) return "1080p (Mặc định)";
                if ("1440".equals(v)) return "1440p (2K)";
                if ("2160".equals(v)) return "2160p (4K)";
                return safeFallback;
            case HQ_MAX_RECORDING_SEC:
                if ("10".equals(v)) return "10 giây (Gold gốc)";
                if ("15".equals(v)) return "15 giây (Mặc định)";
                if ("30".equals(v)) return "30 giây";
                if ("60".equals(v)) return "60 giây";
                return safeFallback;
            case VIDEO_MAX_SIZE_MIB:
                if ("100".equals(v)) return "100 MiB (Gốc)";
                if ("256".equals(v)) return "256 MiB";
                if ("512".equals(v)) return "512 MiB (Mặc định)";
                if ("1024".equals(v)) return "1024 MiB (1 GiB)";
                return safeFallback;
            case CAPTIONS_MAX_LINES:
                if ("4".equals(v)) return "4 dòng (Gốc)";
                if ("8".equals(v)) return "8 dòng";
                if ("12".equals(v)) return "12 dòng (Mặc định)";
                if ("20".equals(v)) return "20 dòng";
                return safeFallback;
            case CAPTIONS_MAX_MULTILINE_CHARS:
                if ("200".equals(v)) return "200 ký tự (Gốc)";
                if ("500".equals(v)) return "500 ký tự";
                if ("1000".equals(v)) return "1000 ký tự (Mặc định)";
                if ("2500".equals(v)) return "2500 ký tự";
                return safeFallback;
            case CAPTIONS_MAX_SINGLE_LINE_CHARS:
                if ("36".equals(v)) return "36 ký tự (Gốc)";
                if ("120".equals(v)) return "120 ký tự";
                if ("240".equals(v)) return "240 ký tự (Mặc định)";
                if ("500".equals(v)) return "500 ký tự";
                return safeFallback;
            case QUICK_REACTIONS_EMOJIS:
                if ("❤️ 🔥 😂 😭 💀".equals(v) || safeFallback.startsWith("Classic")) {
                    return "Cổ điển (❤️ 🔥 😂 😭 💀)";
                }
                if ("❤️ 🥰 ✨ 🔥 😂".equals(v) || safeFallback.startsWith("Warm")) {
                    return "Ấm áp (❤️ 🥰 ✨ 🔥 😂)";
                }
                if ("🔥 💀 😭 💯 🫶".equals(v) || safeFallback.startsWith("Hype")) {
                    return "Cháy phố (🔥 💀 😭 💯 🫶)";
                }
                return safeFallback;
            case GRID_STYLE:
                if ("thirds".equals(v)) return "Quy tắc 1/3 (3×3)";
                if ("grid4".equals(v)) return "Lưới 4×4";
                if ("golden".equals(v)) return "Tỷ lệ vàng (φ)";
                if ("crosshair".equals(v)) return "Tâm chữ thập";
                return safeFallback;
            case GRID_OPACITY_PCT:
                if ("25".equals(v)) return "25% (Mảnh nhẹ)";
                if ("40".equals(v)) return "40% (Mặc định)";
                if ("60".equals(v)) return "60% (Rõ nét)";
                return safeFallback;
            case ZOOM_TAP_STOPS_LIST:
                if ("0.5, 1, 2, 3".equals(v)) return "0.5× · 1× · 2× · 3× (Mặc định)";
                if ("1, 2, 3".equals(v)) return "1× · 2× · 3× (Bỏ góc siêu rộng)";
                return safeFallback;
            case WIDGET_REFRESH_MINUTES:
                if ("0".equals(v)) return "Chỉ thủ công (0 phút)";
                if ("5".equals(v)) return "5 phút (Báo thức)";
                if ("8".equals(v)) return "8 phút (Mặc định gốc)";
                if ("15".equals(v)) return "15 phút (Mặc định)";
                if ("30".equals(v)) return "30 phút";
                if ("60".equals(v)) return "60 phút";
                return safeFallback;
            case ANTI_UNSEND_MODE:
                if ("vault".equals(v)) return "Kho đầy đủ (ngoại tuyến + lưu máy)";
                if ("live_unsent".equals(v)) return "Lưu thu hồi trực tiếp (giữ qua khởi động lại)";
                if ("memory".equals(v)) return "Chỉ trong phiên chạy (RAM)";
                return safeFallback;
            case ANTI_UNSEND_RETENTION_HOURS:
                if ("0".equals(v)) return "Không bao giờ (giữ vĩnh viễn)";
                if ("1".equals(v)) return "1 giờ";
                if ("24".equals(v)) return "24 giờ";
                if ("72".equals(v)) return "3 ngày";
                if ("168".equals(v)) return "7 ngày (Mặc định)";
                if ("720".equals(v)) return "30 ngày";
                return safeFallback;
            case VOLUME_KEY_ACTION:
                if ("zoom_stops".equals(v)) return "Zoom theo mức (tùy chỉnh)";
                if ("zoom_smooth".equals(v)) return "Zoom mượt (±0.5×)";
                if ("shutter".equals(v)) return "Nút chụp gốc";
                if ("system".equals(v)) return "Âm lượng hệ thống";
                return safeFallback;
            case CAMERA_SELF_TIMER_SEC:
                if ("0".equals(v)) return "Tắt (0 giây)";
                return v + " giây";
            case CAMERA_FILTER_PRESET:
                if ("none".equals(v)) return "Gốc (Tắt bộ lọc)";
                if ("ios_vivid".equals(v)) return "iOS Sống động (Vivid)";
                if ("fuji_classic".equals(v)) return "Fuji Classic (Màu phim Nhật)";
                if ("golden_hour".equals(v)) return "Hoàng hôn ấm (Golden Hour)";
                if ("cool_tokyo".equals(v)) return "Cool Tokyo (Xanh điện ảnh)";
                if ("bw_noir".equals(v)) return "Đen trắng Noir (Tương phản cao)";
                if ("pastel_dream".equals(v)) return "Pastel Dream (Mộng mơ)";
                if ("kodak_90s".equals(v)) return "Kodak 90s (Dazz Cam)";
                if ("moody_night".equals(v)) return "Moody Night (Trầm lạnh)";
                if ("peach_glow".equals(v)) return "Peach Glow (Hồng đào tôn da)";
                if ("cpm35".equals(v)) return "CPM35 Film (Dazz Cam vàng ấm)";
                if ("d_classic".equals(v)) return "D Classic (Tương phản hoài cổ)";
                if ("grd_r".equals(v)) return "GRD R (Ricoh GR sắc nét)";
                if ("soft_pink".equals(v)) return "Hồng Pastel (Ngọt kiểu Hàn/iOS)";
                if ("cine_teal".equals(v)) return "CineTeal (Điện ảnh xanh cam)";
                if ("disposable".equals(v)) return "Disposable 98 (Máy phim dùng 1 lần)";
                return safeFallback;
            case DATE_STAMP_STYLE:
                if ("film_yy_mm_dd".equals(v)) return "Máy phim '26 12 06 (Mặc định)";
                if ("film_dd_mm_yy".equals(v)) return "Máy phim 06.12.26";
                if ("film_datetime".equals(v)) return "Đầy đủ '26 12 06  20:30";
                if ("minimal_white".equals(v)) return "Trắng tối giản 2026.12.06";
                return safeFallback;
            case NO_CROP_FIT_STYLE:
                if ("blur_fit".equals(v)) return "Nền mờ Gaussian (Mặc định)";
                if ("polaroid_white".equals(v)) return "Khung Polaroid trắng cổ điển";
                if ("polaroid_black".equals(v)) return "Khung tối phòng phim (Đen)";
                if ("polaroid_date".equals(v)) return "Khung Polaroid trắng + Ngày tự động";
                if ("cinema_matte".equals(v)) return "Khung điện ảnh Cinema Matte";
                return safeFallback;
            case APP_LOCK_SCOPE:
                if ("both".equals(v)) return "Ứng dụng & Chat (Mặc định)";
                if ("app".equals(v)) return "Chỉ khóa ứng dụng";
                if ("chat".equals(v)) return "Chỉ khóa Chat";
                return safeFallback;
            case APP_LOCK_TIMEOUT_SEC:
                if ("0".equals(v)) return "Ngay lập tức (0 giây)";
                if ("30".equals(v)) return "30 giây";
                if ("60".equals(v)) return "1 phút (Mặc định)";
                if ("300".equals(v)) return "5 phút";
                if ("900".equals(v)) return "15 phút";
                return safeFallback;
            case DEFAULT_START_TAB_TARGET:
                if ("camera".equals(v)) return "Camera (Gốc)";
                if ("history".equals(v)) return "Bảng tin Lịch sử";
                if ("chat".equals(v)) return "Tin nhắn (Chat)";
                return safeFallback;
            case SELFIE_FLASH_TONE:
                if ("white".equals(v)) return "Trắng tinh khiết (#FFFFFF)";
                if ("warm".equals(v)) return "Softbox ấm (#FFF3DC)";
                if ("rose".equals(v)) return "Ánh hồng nhẹ (#FFE6EE)";
                if ("gold".equals(v)) return "Hoàng hôn vàng (#FFE0B2)";
                return safeFallback;
            case SELFIE_FLASH_SETTLE_MS:
                if ("200".equals(v)) return "200 ms (Gốc — nhanh nhất)";
                if ("350".equals(v)) return "350 ms (Nhanh)";
                if ("500".equals(v)) return "500 ms (Mặc định — cân bằng)";
                if ("700".equals(v)) return "700 ms (OLED chậm / thiếu sáng)";
                return safeFallback;
            case TORCH_HOLD_DELAY_MS:
                if ("250".equals(v)) return "250 ms (Nhanh)";
                if ("350".equals(v)) return "350 ms (Mặc định)";
                if ("500".equals(v)) return "500 ms (Tiêu chuẩn)";
                if ("750".equals(v)) return "750 ms (Giữ lâu)";
                return safeFallback;
            case CHAT_EXPORT_FORMAT:
                if ("txt".equals(v)) return "Văn bản dễ đọc (.txt)";
                if ("json".equals(v)) return "Dữ liệu JSON (.json)";
                return safeFallback;
            case VIDEO_AUTOPLAY_MODE:
                if ("always".equals(v)) return "Luôn tự phát (Gốc)";
                if ("wifi_only".equals(v)) return "Chỉ tự phát qua Wi-Fi";
                if ("off".equals(v)) return "Chạm để phát (Tiết kiệm tối đa)";
                return safeFallback;
            case CAMERA_JPEG_QUALITY_PCT:
                if ("60".equals(v)) return "60% (Nhỏ nhất)";
                if ("70".equals(v)) return "70% (Nhanh)";
                if ("75".equals(v)) return "75% (Nhanh nhất / gọn nhẹ)";
                if ("80".equals(v)) return "80% (Cân bằng nhẹ)";
                if ("85".equals(v)) return "85% (Mặc định — cân bằng)";
                if ("90".equals(v)) return "90% (Sắc nét)";
                if ("92".equals(v)) return "92% (Chất lượng cao)";
                if ("95".equals(v)) return "95% (Siêu nét)";
                if ("100".equals(v)) return "100% (Tối đa)";
                return safeFallback;
            case AUTO_SAVE_SENT_SCOPE:
                if ("all".equals(v)) return "Ảnh & Video (Mặc định)";
                if ("photos".equals(v)) return "Chỉ lưu ảnh";
                if ("videos".equals(v)) return "Chỉ lưu video";
                return safeFallback;
            case CAMERA_FILTER_INTENSITY_PCT:
                if ("25".equals(v)) return "25% (Nhẹ nhàng)";
                if ("50".equals(v)) return "50% (Cân bằng)";
                if ("75".equals(v)) return "75% (Rõ nét)";
                if ("100".equals(v)) return "100% (Toàn phần — Mặc định)";
                return safeFallback;
            case CAMERA_FILM_EFFECT:
                if ("off".equals(v)) return "Tắt (Mặc định)";
                if ("vignette".equals(v)) return "Viền tối phòng phim (Vignette)";
                if ("grain".equals(v)) return "Nhiễu hạt phim 35mm";
                if ("analog".equals(v)) return "Analog đầy đủ (Hạt phim + Viền tối)";
                return safeFallback;
            case DATE_STAMP_POSITION:
                if ("bottom_right".equals(v)) return "Góc dưới bên phải (Mặc định)";
                if ("bottom_left".equals(v)) return "Góc dưới bên trái";
                if ("top_right".equals(v)) return "Góc trên bên phải";
                if ("top_left".equals(v)) return "Góc trên bên trái";
                return safeFallback;
            case DATE_STAMP_COLOR:
                if ("amber".equals(v)) return "Cam hổ phách cổ điển (Mặc định)";
                if ("gold".equals(v)) return "Vàng ánh kim (Gold)";
                if ("white".equals(v)) return "Trắng tối giản sắc nét";
                if ("red".equals(v)) return "Đỏ máy phim cổ điển";
                if ("cyan".equals(v)) return "Xanh Neon Cyan";
                return safeFallback;
            case NOTIF_PRIVACY_MODE:
                if ("lockscreen".equals(v)) return "Chỉ ẩn ngoài màn hình khóa (Mặc định)";
                if ("always".equals(v)) return "Luôn ẩn nội dung cả khi mở máy (Stealth)";
                return safeFallback;
            case NOTIF_PRIVACY_TEXT:
                if ("generic".equals(v)) return "Bạn có hoạt động mới (Mặc định)";
                if ("minimal".equals(v)) return "Thông báo mới";
                if ("dots".equals(v)) return "• • •";
                return safeFallback;
            case HIGH_REFRESH_RATE_MODE:
                if ("max".equals(v)) return "Tối đa phần cứng (120Hz / 144Hz)";
                if ("120".equals(v)) return "120 Hz";
                if ("90".equals(v)) return "90 Hz (Cân bằng)";
                if ("system".equals(v)) return "Mặc định hệ thống";
                return safeFallback;
            case BACKDROP_THEME_PRESET:
                if ("amoled_black".equals(v)) return "Đen tuyền AMOLED (#000000)";
                if ("midnight_navy".equals(v)) return "Xanh đêm Midnight (#070D19)";
                if ("obsidian_gray".equals(v)) return "Xám Obsidian (#111216)";
                if ("rose_noir".equals(v)) return "Hồng tối Rose Noir (#170910)";
                if ("emerald_night".equals(v)) return "Ngọc lục bảo tối (#07140E)";
                if ("warm_espresso".equals(v)) return "Nâu Espresso ấm (#160F0A)";
                if ("royal_indigo".equals(v)) return "Tím chàm Royal Indigo (#0E0A1D)";
                return safeFallback;
            case SPOOF_WEATHER_TEMP_C:
                if ("-5".equals(v)) return "-5 °C (Tuyết rơi đóng băng)";
                if ("0".equals(v)) return "0 °C (Mùa đông)";
                if ("10".equals(v)) return "10 °C (Se lạnh)";
                if ("16".equals(v)) return "16 °C (Mát lạnh Đà Lạt)";
                if ("20".equals(v)) return "20 °C (Dịu nhẹ)";
                if ("22".equals(v)) return "22 °C (Mát mẻ — Mặc định)";
                if ("25".equals(v)) return "25 °C (Nắng đẹp)";
                if ("28".equals(v)) return "28 °C (Ấm áp)";
                if ("32".equals(v)) return "32 °C (Nắng nóng)";
                if ("36".equals(v)) return "36 °C (Nắng hè rực rỡ)";
                return safeFallback;
            case SPOOF_WEATHER_CONDITION:
                if ("clear".equalsIgnoreCase(v)) return "Trời quang (Mặc định)";
                if ("partly_cloudy".equalsIgnoreCase(v) || "PartlyCloudy".equalsIgnoreCase(v)) return "Ít mây";
                if ("cloudy".equalsIgnoreCase(v)) return "Nhiều mây";
                if ("rain".equalsIgnoreCase(v)) return "Mưa";
                if ("heavy_rain".equalsIgnoreCase(v) || "HeavyRain".equalsIgnoreCase(v)) return "Mưa lớn";
                if ("thunderstorm".equalsIgnoreCase(v) || "Thunderstorms".equalsIgnoreCase(v)) return "Mưa giông sấm sét";
                if ("snow".equalsIgnoreCase(v)) return "Tuyết rơi";
                if ("fog".equalsIgnoreCase(v) || "Foggy".equalsIgnoreCase(v)) return "Sương mù";
                return safeFallback;
            case CAMERA_EXPOSURE_EV_TENTHS:
                if ("-20".equals(v)) return "-2.0 EV (Tối điện ảnh)";
                if ("-15".equals(v)) return "-1.5 EV (Bóng sâu)";
                if ("-10".equals(v)) return "-1.0 EV (Giảm sáng)";
                if ("-5".equals(v)) return "-0.5 EV (Hơi tối)";
                if ("0".equals(v)) return "0.0 EV (Tự động — Mặc định)";
                if ("5".equals(v)) return "+0.5 EV (Sáng nhẹ)";
                if ("10".equals(v)) return "+1.0 EV (Sáng rõ)";
                if ("15".equals(v)) return "+1.5 EV (Rất sáng)";
                if ("20".equals(v)) return "+2.0 EV (Sáng tối đa)";
                return safeFallback;
            case FRONT_CAMERA_FILTER_PRESET:
                if ("same".equals(v)) return "Giống bộ lọc chính (Mặc định)";
                if ("none".equals(v)) return "Ảnh gốc (Tắt lọc trên Selfie)";
                return vietnamesePresetLabel(LocketPatchOption.CAMERA_FILTER_PRESET, v, safeFallback);
            case PRO_MIST_BLOOM:
                if ("off".equals(v)) return "Tắt (Mặc định)";
                if ("mist_1_8".equals(v)) return "Pro-Mist 1/8 (Ánh mờ nhẹ)";
                if ("mist_1_4".equals(v)) return "Pro-Mist 1/4 (Mơ màng)";
                if ("mist_1_2".equals(v)) return "Pro-Mist 1/2 (Quầng sáng điện ảnh)";
                return safeFallback;
            case ARCHIVAL_CAMERA_FRAME:
                if ("off".equals(v)) return "Tắt (Mặc định)";
                if ("leica_white".equals(v)) return "Khung Leica Trắng cổ điển";
                if ("leica_black".equals(v)) return "Khung Leica Đen phòng tối";
                if ("film_35mm".equals(v)) return "Cuộn phim 35mm Kodak Portra";
                return safeFallback;
            case CUSTOM_FONT_FAMILY:
                if ("default".equals(v)) return "Mặc định (Locket)";
                if ("sans-serif".equals(v)) return "Sans Serif (Không chân)";
                if ("serif".equals(v)) return "Serif (Có chân)";
                if ("monospace".equals(v)) return "Monospace (Cố định độ rộng)";
                if ("sans-serif-condensed".equals(v)) return "Condensed (Gọn chữ)";
                if ("sans-serif-light".equals(v)) return "Light (Nét mảnh)";
                if ("sans-serif-medium".equals(v)) return "Medium (Nét vừa)";
                if ("cursive".equals(v)) return "Cursive (Chữ viết tay)";
                return safeFallback;
            default:
                return safeFallback;
        }
    }

    public static String unitLabel(LocketPatchOption option) {
        return option == null ? "" : unitLabel(option.unit);
    }

    public static String unitLabel(String rawUnit) {
        if (!isVietnamese() || rawUnit == null || rawUnit.isEmpty()) {
            return rawUnit == null ? "" : rawUnit;
        }
        return vietnameseUnitLabel(rawUnit);
    }

    static String vietnameseUnitLabel(String rawUnit) {
        if (rawUnit == null || rawUnit.isEmpty()) {
            return "";
        }
        switch (rawUnit) {
            case "s":
                return "giây";
            case "min":
                return "phút";
            case "h":
                return "giờ";
            case "lines":
                return "dòng";
            case "chars":
                return "ký tự";
            default:
                return rawUnit;
        }
    }
}
