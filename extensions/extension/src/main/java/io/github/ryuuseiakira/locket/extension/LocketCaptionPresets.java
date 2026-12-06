// extensions/extension/src/main/java/io/github/ryuuseiakira/locket/extension/LocketCaptionPresets.java
// Java / Android API 26+ / Dynamic Vietnamese Viral Caption Pack & Custom Gradient Card builder

package io.github.ryuuseiakira.locket.extension;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/**
 * Pure-Java payload generator bridged into Hermes via {@link LocketPatchesRuntime}:
 *
 * <ol>
 *   <li><b>Vietnamese Viral Caption Pack ({@code overlay_items})</b>: combines Locket's stock
 *       {@code General} + {@code Decorative} sections with {@code 🇻🇳 Trend VN} (12 Gen Z Vietnamese
 *       gradient cards), {@code ✨ Ideas} (8 curated English/universal gradient cards), and up to
 *       16 user-defined custom caption cards without being constrained by HBC's in-place string slot.</li>
 *   <li><b>Custom Card Sanitization</b>: enforces 16-card, 48-char text, and 12-code-unit emoji
 *       caps with strict JSON control-character escaping ({@code < 0x20}).</li>
 * </ol>
 *
 * <p>Adapted from {@code k4z3x0r/kazexor-patches} (GPL-3.0).
 */
@SuppressWarnings("unused")
public final class LocketCaptionPresets {

    private static volatile String patchCustomPresetsSpec = "";

    private static final String STOCK_SECTIONS_PREFIX =
            "{\"section\":\"General\",\"items\":["
                    + "{\"overlay_id\":\"caption:standard\",\"source\":\"local\",\"caption\":{\"type\":\"standard\"}},"
                    + "{\"overlay_id\":\"caption:music\",\"source\":\"local\",\"caption\":{\"type\":\"music\"}},"
                    + "{\"overlay_id\":\"caption:location\",\"source\":\"local\",\"caption\":{\"type\":\"location\"}},"
                    + "{\"overlay_id\":\"caption:weather\",\"source\":\"local\",\"caption\":{\"type\":\"weather\"}},"
                    + "{\"overlay_id\":\"caption:time\",\"source\":\"local\",\"caption\":{\"type\":\"time\"}},"
                    + "{\"overlay_id\":\"caption:review\",\"source\":\"local\",\"caption\":{\"type\":\"review\"}}"
                    + "]},"
                    + "{\"section\":\"Decorative\",\"items\":["
                    + "{\"overlay_id\":\"caption:party_time\",\"source\":\"remote\",\"caption\":{\"background\":{\"colors\":[\"#5EFFF5\",\"#FCFF57\"]},\"icon\":{\"data\":\"\uD83E\uDEA9\",\"type\":\"emoji\"},\"max_lines\":1,\"text\":\"Party Time!\",\"text_color\":\"#000000E6\",\"type\":\"static_content\"}},"
                    + "{\"overlay_id\":\"caption:good_morning\",\"source\":\"remote\",\"daily_start_hour\":5,\"daily_end_hour\":10,\"caption\":{\"background\":{\"colors\":[\"#EF7402\",\"#EABF0F\"]},\"icon\":{\"data\":\"\u2600\uFE0F\",\"type\":\"emoji\"},\"max_lines\":1,\"text\":\"Good morning\",\"text_color\":\"#FFFFFFE5\",\"type\":\"static_content\"}},"
                    + "{\"overlay_id\":\"caption:goodnight\",\"source\":\"remote\",\"daily_start_hour\":19.5,\"daily_end_hour\":24,\"caption\":{\"background\":{\"colors\":[\"#370C6F\",\"#575CD4\"]},\"icon\":{\"data\":\"\uD83C\uDF19\",\"type\":\"emoji\"},\"max_lines\":1,\"text\":\"Goodnight\",\"text_color\":\"#FFFFFFE6\",\"type\":\"static_content\"}},"
                    + "{\"overlay_id\":\"caption:ootd\",\"source\":\"remote\",\"caption\":{\"background\":{\"colors\":[\"#FFFFFF\",\"#DBDBDB\"]},\"icon\":{\"data\":\"\uD83D\uDD76\",\"type\":\"emoji\"},\"max_lines\":1,\"text\":\"OOTD\",\"text_color\":\"#101010E6\",\"type\":\"static_content\"}},"
                    + "{\"overlay_id\":\"caption:miss_you\",\"source\":\"remote\",\"caption\":{\"background\":{\"colors\":[\"#EC0C00\",\"#FF493F\"]},\"icon\":{\"data\":\"\uD83E\uDD70\",\"type\":\"emoji\"},\"max_lines\":1,\"text\":\"Miss you\",\"text_color\":\"#FFFFFFDB\",\"type\":\"static_content\"}}"
                    + "]}";

    private static final String[][] EXTRA_IDEAS_CARDS = {
            {"fit_check", "\uD83D\uDC55", "Fit check", "#0F2027", "#2C5364", "#FFFFFFE6"},
            {"coffee_run", "\u2615", "Coffee run", "#3E2723", "#6D4C41", "#FFF8E1E6"},
            {"on_my_way", "\uD83C\uDFC3", "On my way", "#16222A", "#3A6073", "#E3F2FDE6"},
            {"weekend", "\uD83C\uDF34", "Weekend", "#134E5E", "#71B280", "#FFFFFFE6"},
            {"good_vibes", "\u2728", "Good vibes", "#42275A", "#734B6D", "#FCE4ECE6"},
            {"photo_dump", "\uD83D\uDCF8", "Photo dump", "#232526", "#414345", "#F5F5F5E6"},
            {"sunset", "\uD83C\uDF05", "Sunset", "#FF512F", "#F09819", "#FFFFFFE6"},
            {"late_night", "\uD83C\uDF19", "Late night", "#0B0F1A", "#243B55", "#DDE6F0E6"},
    };

    private static final String[][] VN_TREND_CARDS = {
            {"vn_slay", "\uD83D\uDC85", "Slay qu\u00E1 tr\u1EDDi", "#FF416C", "#FF4B2B", "#FFFFFFE6"},
            {"vn_cafe", "\u2615", "C\u00E0 ph\u00EA chill", "#3E2723", "#795548", "#FFF8E1E6"},
            {"vn_trasua", "\uD83E\uDDCB", "Tr\u00E0 s\u1EEFa th\u00F4i", "#C97B2A", "#F2C17D", "#FFFFFFE6"},
            {"vn_dian", "\uD83C\uDF5C", "\u0110i \u0103n thui", "#E53935", "#FB8C00", "#FFFFFFE6"},
            {"vn_leorank", "\uD83C\uDFAE", "Leo rank n\u00E8", "#1D2B64", "#6A11CB", "#E8EAF6E6"},
            {"vn_demkhuya", "\uD83C\uDF19", "\u0110\u00EAm khuya r\u1ED3i", "#0B0F1A", "#243B55", "#DDE6F0E6"},
            {"vn_trenduong", "\uD83D\uDE97", "\u0110ang tr\u00EAn \u0111\u01B0\u1EDDng", "#16222A", "#3A6073", "#E3F2FDE6"},
            {"vn_xinhxiu", "\u2728", "Xinh x\u1EC9u lun", "#C33764", "#4A1D6B", "#FCE4ECE6"},
            {"vn_dingu", "\uD83D\uDCA4", "\u0110i ng\u1EE7 thui", "#2C3E50", "#4CA1AF", "#F5F5F5E6"},
            {"vn_chaypho", "\uD83D\uDD25", "Ch\u00E1y ph\u1ED1", "#CB2D3E", "#EF473A", "#FFFFFFE6"},
            {"vn_chillnhac", "\uD83C\uDFA7", "Chill nh\u1EA1c", "#42275A", "#734B6D", "#FCE4ECE6"},
            {"vn_nho", "\uD83E\uDEF6", "Nh\u1EDB ng\u01B0\u1EDDi \u1EA5y", "#EC008C", "#FC6767", "#FFFFFFE6"},
    };

    public static final int MAX_CUSTOM_CARDS = 16;
    public static final int MAX_EMOJI_LENGTH = 12;
    public static final int MAX_TEXT_LENGTH = 48;

    public static final class CustomCard {
        public final String emoji;
        public final String text;
        public final String fromHex;
        public final String toHex;

        public CustomCard(String emoji, String text, String fromHex, String toHex) {
            String cleanEmoji = sanitizeCaptionField(emoji, MAX_EMOJI_LENGTH);
            this.emoji = cleanEmoji.isEmpty() ? "\u2728" : cleanEmoji;
            this.text = sanitizeCaptionField(text, MAX_TEXT_LENGTH);
            this.fromHex = isHexColor(fromHex) ? fromHex.trim() : "#232526";
            this.toHex = isHexColor(toHex) ? toHex.trim() : "#414345";
        }
    }

    private LocketCaptionPresets() {
    }

    /** Called from {@code MainApplication.onCreate} when user supplies custom Morphe caption cards. */
    public static void setPatchCustomPresets(String spec) {
        patchCustomPresetsSpec = sanitizeCustomSpec(spec);
    }

    public static String getPatchCustomPresets() {
        return patchCustomPresetsSpec;
    }

    /** Sanitizes and normalizes a semicolon-separated custom caption spec under all safety caps. */
    public static String sanitizeCustomSpec(String rawSpec) {
        return serializeCustomCards(parseCustomCards(rawSpec));
    }

    /** Merges patch-time custom cards with user-saved in-app studio cards (capped cleanly at 16). */
    public static String resolveEffectiveCustomPresets(String userSavedSpec) {
        String patchSpec = patchCustomPresetsSpec;
        String userSpec = userSavedSpec == null ? "" : userSavedSpec.trim();
        if (userSpec.isEmpty()) {
            return patchSpec == null ? "" : patchSpec;
        }
        if (patchSpec == null || patchSpec.isEmpty()) {
            return userSpec;
        }
        return userSpec + ";" + patchSpec;
    }

    /** Parses a semicolon-separated custom caption spec into structured {@link CustomCard} objects. */
    public static List<CustomCard> parseCustomCards(String customSpec) {
        List<CustomCard> out = new ArrayList<>();
        if (customSpec == null || customSpec.trim().isEmpty()) {
            return out;
        }
        String[] entries = customSpec.split(";");
        for (String raw : entries) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            String[] parts = trimmed.split("\\|");
            String emoji;
            String text;
            String fromHex = "#232526";
            String toHex = "#414345";
            if (parts.length >= 2) {
                emoji = parts[0].trim();
                text = parts[1].trim();
                if (parts.length >= 4 && isHexColor(parts[2].trim()) && isHexColor(parts[3].trim())) {
                    fromHex = parts[2].trim();
                    toHex = parts[3].trim();
                }
            } else {
                emoji = "\u2728";
                text = trimmed;
            }
            if (text.isEmpty()) {
                continue;
            }
            CustomCard card = new CustomCard(emoji, text, fromHex, toHex);
            if (!card.text.isEmpty()) {
                out.add(card);
            }
            if (out.size() >= MAX_CUSTOM_CARDS) {
                break;
            }
        }
        return out;
    }

    /** Serializes {@link CustomCard} list back to the compact semicolon-separated spec string. */
    public static String serializeCustomCards(List<CustomCard> cards) {
        if (cards == null || cards.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(256);
        int written = 0;
        for (CustomCard c : cards) {
            if (c == null || c.text == null || c.text.trim().isEmpty()) {
                continue;
            }
            String cleanEmoji = sanitizeCaptionField(c.emoji, MAX_EMOJI_LENGTH);
            if (cleanEmoji.isEmpty()) {
                cleanEmoji = "\u2728";
            }
            String cleanText = sanitizeCaptionField(c.text, MAX_TEXT_LENGTH);
            if (cleanText.isEmpty()) {
                continue;
            }
            if (written > 0) {
                sb.append(';');
            }
            sb.append(cleanEmoji)
                    .append('|')
                    .append(cleanText)
                    .append('|')
                    .append(isHexColor(c.fromHex) ? c.fromHex.trim() : "#232526")
                    .append('|')
                    .append(isHexColor(c.toHex) ? c.toHex.trim() : "#414345");
            written++;
            if (written >= MAX_CUSTOM_CARDS) {
                break;
            }
        }
        return sb.toString();
    }

    /**
     * Convenience 0-arg builder reading the active saved + patch-time custom cards and UI language
     * from {@link LocketPatchesSettings} and {@link LocketI18n}.
     */
    public static String buildOverlayItemsJson() {
        String effectiveCustom = resolveEffectiveCustomPresets(LocketPatchesSettings.getCustomCaptionsSpec());
        return buildOverlayItemsJson(true, true, effectiveCustom, LocketI18n.isVietnamese());
    }

    /**
     * Builds the complete {@code overlay_items} JSON string for Hermes {@code overlayItems()}.
     *
     * <p>Custom preset format (semicolon-separated): {@code "emoji|Text|#fromHex|#toHex"}
     * (colors optional, defaulting to sleek dark gradient).
     */
    public static String buildOverlayItemsJson(
            boolean includeExtraIdeas,
            boolean includeVnPack,
            String customSpec
    ) {
        return buildOverlayItemsJson(includeExtraIdeas, includeVnPack, customSpec, LocketI18n.isVietnamese());
    }

    public static String buildOverlayItemsJson(
            boolean includeExtraIdeas,
            boolean includeVnPack,
            String customSpec,
            boolean vietnamese
    ) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append('[').append(STOCK_SECTIONS_PREFIX);

        if (includeVnPack) {
            appendSection(sb, "\uD83C\uDDFB\uD83C\uDDF3 Trend VN", VN_TREND_CARDS);
        }
        if (includeExtraIdeas) {
            appendSection(sb, "\u2728 Ideas", EXTRA_IDEAS_CARDS);
        }

        List<CustomCard> customCards = parseCustomCards(customSpec);
        if (!customCards.isEmpty()) {
            StringBuilder customItems = new StringBuilder(512);
            for (int idx = 0; idx < customCards.size(); idx++) {
                CustomCard c = customCards.get(idx);
                if (idx > 0) {
                    customItems.append(',');
                }
                appendCard(customItems, "custom_" + idx, c.emoji, c.text, c.fromHex, c.toHex, "#FFFFFFE6");
            }
            String sectionLabel = vietnamese ? "\u2B50 T\u1EF1 t\u1EA1o" : "\u2B50 Custom";
            sb.append(",{\"section\":\"");
            appendJsonEscaped(sb, sectionLabel);
            sb.append("\",\"items\":[")
                    .append(customItems)
                    .append("]}");
        }

        sb.append(']');
        return sb.toString();
    }

    /**
     * Builds a 24/7 Monthly Rewind schedule JSON accepted by Locket's {@code RewindScheduleJsonCodec}.
     */
    public static String buildMonthlyRewindScheduleJson(int dayOfMonth) {
        int clampedDay = Math.max(1, Math.min(31, dayOfMonth));
        int closesHours = Math.min(744, Math.max(48, clampedDay * 24 + 24));
        return "{\"opens_hours_before_month_turn\":0"
                + ",\"closes_hours_after_month_turn\":" + closesHours
                + ",\"time_zone\":\"current\""
                + ",\"event_id_template\":\"rewind_monthly_#month#_#year#\""
                + ",\"prefetch_moments\":false"
                + ",\"playback_config\":{}}";
    }

    public static String buildMonthlyRewindScheduleJsonNow() {
        return buildMonthlyRewindScheduleJson(Calendar.getInstance().get(Calendar.DAY_OF_MONTH));
    }

    private static void appendSection(StringBuilder sb, String title, String[][] cards) {
        sb.append(",{\"section\":\"");
        appendJsonEscaped(sb, title);
        sb.append("\",\"items\":[");
        for (int i = 0; i < cards.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            String[] c = cards[i];
            appendCard(sb, c[0], c[1], c[2], c[3], c[4], c[5]);
        }
        sb.append("]}");
    }

    private static void appendCard(
            StringBuilder sb,
            String id,
            String emoji,
            String text,
            String fromHex,
            String toHex,
            String textColor
    ) {
        sb.append("{\"overlay_id\":\"caption:");
        appendJsonEscaped(sb, id);
        sb.append("\",\"source\":\"remote\",\"caption\":{\"background\":{\"colors\":[\"");
        appendJsonEscaped(sb, fromHex);
        sb.append("\",\"");
        appendJsonEscaped(sb, toHex);
        sb.append("\"]},\"icon\":{\"data\":\"");
        appendJsonEscaped(sb, emoji);
        sb.append("\",\"type\":\"emoji\"},\"max_lines\":1,\"text\":\"");
        appendJsonEscaped(sb, text);
        sb.append("\",\"text_color\":\"");
        appendJsonEscaped(sb, textColor);
        sb.append("\",\"type\":\"static_content\"}}");
    }

    private static boolean isHexColor(String s) {
        if (s == null) {
            return false;
        }
        String t = s.trim();
        if ((t.length() != 7 && t.length() != 9) || t.charAt(0) != '#') {
            return false;
        }
        for (int i = 1; i < t.length(); i++) {
            char ch = t.charAt(i);
            boolean hex = (ch >= '0' && ch <= '9')
                    || (ch >= 'a' && ch <= 'f')
                    || (ch >= 'A' && ch <= 'F');
            if (!hex) {
                return false;
            }
        }
        return true;
    }

    private static String sanitizeCaptionField(String raw, int maxLen) {
        if (raw == null || maxLen <= 0) {
            return "";
        }
        String trimmed = raw.trim();
        StringBuilder sb = new StringBuilder(Math.min(trimmed.length(), maxLen));
        for (int i = 0; i < trimmed.length() && sb.length() < maxLen; i++) {
            char c = trimmed.charAt(i);
            if (c == '|' || c == ';' || c < 0x20) {
                continue;
            }
            if (Character.isHighSurrogate(c)) {
                if (i + 1 < trimmed.length()
                        && Character.isLowSurrogate(trimmed.charAt(i + 1))
                        && sb.length() + 2 <= maxLen) {
                    sb.append(c);
                    sb.append(trimmed.charAt(i + 1));
                    i++;
                }
                continue;
            }
            if (Character.isLowSurrogate(c)) {
                continue;
            }
            sb.append(c);
        }
        return sb.toString().trim();
    }

    /** Escapes JSON string characters including all ASCII control chars ({@code < 0x20}). */
    static void appendJsonEscaped(StringBuilder sb, String s) {
        if (s == null) {
            return;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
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
}
