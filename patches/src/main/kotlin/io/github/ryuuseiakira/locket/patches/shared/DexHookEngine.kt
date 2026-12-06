// patches/src/main/kotlin/io/github/ryuuseiakira/locket/patches/shared/DexHookEngine.kt
// Kotlin / Morphe Patcher (JVM 11, Android API 26) / Register-safe DEX hook helpers & feature ID constants

package io.github.ryuuseiakira.locket.patches.shared

import app.morphe.patcher.Fingerprint
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.methodCall
import app.morphe.patcher.opcode
import app.morphe.patcher.patch.PatchException
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod.Companion.toMutable
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter

internal const val LOCKET_PATCHES_SETTINGS_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketPatchesSettings;"
internal const val LOCKET_PATCHES_ENTRY_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketPatchesEntry;"
internal const val LOCKET_PATCHES_RUNTIME_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketPatchesRuntime;"
internal const val LOCKET_FONTS_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketFonts;"
internal const val LOCKET_VIDEO_HELPER_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketVideoHelper;"
internal const val LOCKET_GRID_DRAWABLE_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketGridDrawable;"
internal const val LOCKET_REMOTE_CONFIG_STORE_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketRemoteConfigStore;"
internal const val LOCKET_WIDGET_CONTROLLER_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketWidgetController;"
internal const val LOCKET_BRIDGE_DISPATCHER_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketBridgeDispatcher;"
internal const val LOCKET_NUDGE_SILENCER_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketNudgeSilencer;"
internal const val LOCKET_FRIEND_MUTE_STORE_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketFriendMuteStore;"
internal const val LOCKET_MICROPHONE_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketMicrophone;"
internal const val LOCKET_OVERLAY_FALLBACK_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketOverlayFallback;"
internal const val LOCKET_AUTO_SAVE_SENT_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketAutoSaveSent;"
internal const val LOCKET_NOTIFICATION_PRIVACY_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketNotificationPrivacy;"
internal const val LOCKET_CLEAN_WIDGET_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketCleanWidget;"
internal const val LOCKET_DISPLAY_REFRESH_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketDisplayRefresh;"
internal const val LOCKET_BACKDROP_THEME_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketBackdropTheme;"
internal const val LOCKET_APP_ICON_MANAGER_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketAppIconManager;"
internal const val LOCKET_CAMERA_PRO_CONTROLLER_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketCameraProController;"
internal const val LOCKET_PHOTO_PROCESSOR_CLASS =
    "Lio/github/ryuuseiakira/locket/extension/LocketPhotoProcessor;"
internal const val LOCKET_RESULT_ACTIVITY_NAME =
    "io.github.ryuuseiakira.locket.extension.LocketResultActivity"
internal const val VOLUME_BUTTON_MODULE_CLASS =
    "Lcom/locket/Locket/Volume/VolumeButtonModule;"
internal const val PREVIEW_VIEW_MANAGER_CLASS =
    "Lcom/margelo/nitro/camera/views/HybridPreviewViewManager;"
internal const val MAIN_ACTIVITY_CLASS =
    "Lcom/locket/Locket/MainActivity;"

private const val REACT_PROMISE_TYPE = "Lcom/facebook/react/bridge/Promise;"

/** Feature IDs matching `LocketPatchFeature.id` in the Java extension (verified 1:1 by `ExtensionSyncTest`). */
internal object PatchFeatureId {
    const val UNLOCK_GOLD = "unlock_gold"
    const val GOLD_RING = "gold_ring"
    const val GOLD_BADGE = "gold_badge"
    const val BACKGROUND_BLUR = "background_blur"
    const val DISABLE_HAPTICS = "disable_haptics"
    const val DEFAULT_START_TAB = "default_start_tab"
    const val FAST_CAMERA = "fast_camera"
    const val REMOVE_WATERMARKS = "remove_watermarks"
    const val VIDEO_UPLOAD = "video_upload"
    const val DEFAULT_BACK_CAMERA = "default_back_camera"
    const val HIGH_QUALITY_MEDIA = "high_quality_media"
    const val UNLOCK_OVERLAYS = "unlock_overlays"
    const val SAVE_MOMENTS = "save_moments"
    const val UNLIMITED_CAPTIONS = "unlimited_captions"
    const val UNMIRROR_SELFIE = "unmirror_selfie"
    const val UNLOCK_QR_CODE = "unlock_qr_code"
    const val VIDEO_PASSTHROUGH = "video_passthrough"
    const val SMOOTH_CAMERA_RENDER = "smooth_camera_render"
    const val PREVENT_DOUBLE_SHUTTER = "prevent_double_shutter"
    const val CAMERA_GRID_OVERLAY = "camera_grid_overlay"
    const val ZOOM_TAP_STOPS = "zoom_tap_stops"
    const val VOLUME_ZOOM_AND_TIMER = "volume_zoom_and_timer"
    const val FORCE_SILENT_SHUTTER = "force_silent_shutter"
    const val SELFIE_SCREEN_FLASH = "selfie_screen_flash"
    const val ALWAYS_ON_TORCH = "always_on_torch"
    const val GHOST_MODE = "ghost_mode"
    const val CHAT_GHOST_MODE = "chat_ghost_mode"
    const val UNSEND_DELETE = "unsend_delete"
    const val ANTI_UNSEND = "anti_unsend"
    const val COPY_TEXT = "copy_text"
    const val FULL_RES_AVATAR_SAVE = "full_res_avatar_save"
    const val UNLOCK_CATCH_UP = "unlock_catch_up"
    const val CUSTOM_QUICK_REACTIONS = "custom_quick_reactions"
    const val ACCOUNT_EXPORT_LINK = "account_export_link"
    const val SCREENSHOT_PRIVACY = "screenshot_privacy"
    const val REMOVE_ADS = "remove_ads"
    const val HIDE_UPSELLS = "hide_upsells"
    const val BYPASS_UPDATES = "bypass_updates"
    const val DISABLE_TRACKING = "disable_tracking"
    const val FIX_HISTORY_REACTIONS = "fix_history_reactions"
    const val EXACT_TIMESTAMPS = "exact_timestamps"
    const val APP_CHAT_LOCK = "app_chat_lock"
    const val REMOTE_CONFIG_EXPLORER = "remote_config_explorer"
    const val WIDGET_CONTROL = "widget_control"
    const val STREAK_NUDGE_SILENCER = "streak_nudge_silencer"
    const val LOCAL_FRIEND_MUTE = "local_friend_mute"
    const val FRIEND_NOTIF_MUTE = "friend_notif_mute"
    const val BULK_SAVE_MOMENTS = "bulk_save_moments"
    const val CHAT_EXPORT = "chat_export"
    const val VIDEO_PLAYBACK_CONTROL = "video_playback_control"
    const val MICROPHONE_AUDIO = "microphone_audio"
    const val FIX_WEATHER_LOCATION_OVERLAYS = "fix_weather_location_overlays"
    const val BYPASS_RECAPTCHA_GATES = "bypass_recaptcha_gates"
    const val AUTO_SAVE_SENT_MOMENTS = "auto_save_sent_moments"
    const val NOTIFICATION_PRIVACY_SHIELD = "notification_privacy_shield"
    const val RECENTS_PRIVACY_SHIELD = "recents_privacy_shield"
    const val CLEAN_MINIMAL_WIDGET = "clean_minimal_widget"
    const val HIGH_REFRESH_RATE = "high_refresh_rate"
    const val MONTHLY_REWIND_247 = "monthly_rewind_247"
    const val USERNAME_IN_FRIEND_LISTS = "username_in_friend_lists"
    const val KEEP_SCREEN_AWAKE = "keep_screen_awake"
    const val AMOLED_BACKDROP_THEME = "amoled_backdrop_theme"
    const val APP_ICON_STUDIO = "app_icon_studio"
    const val CAMERA_EXPOSURE_FOCUS = "camera_exposure_focus"
    const val LOCKET_WRAPPED_STATS = "locket_wrapped_stats"
    const val AUTO_SAVE_VIP_MOMENTS = "auto_save_vip_moments"
    const val WEATHER_LOCATION_SPOOFER = "weather_location_spoofer"
    const val CAP_CAMERA_PHOTO_RESOLUTION = "cap_camera_photo_resolution"
    const val FASTER_PHOTO_FALLBACK = "faster_photo_fallback"
    const val FORCE_JPEG_UPLOADS = "force_jpeg_uploads"
    const val CAMERA_BRIGHTNESS_BOOST = "camera_brightness_boost"
    const val CAMERA_ORIENTATION_ROTATION = "camera_orientation_rotation"
    const val CAMERA_ROLL_HOME_PREVIEW = "camera_roll_home_preview"
    const val HIDE_ROLLCALL_BANNERS = "hide_rollcall_banners"
    const val HIDE_HISTORY_FRIEND_CARD = "hide_history_friend_card"
    const val FLASHLIST_GALLERY = "flashlist_gallery"
    const val LIVE_CAMERA_FILTERS = "live_camera_filters"
    const val NO_CROP_GALLERY_FIT = "no_crop_gallery_fit"
    const val RETRO_DATE_STAMP = "retro_date_stamp"
    const val PRO_CAMERA_STUDIO = "pro_camera_studio"
    const val VIDEO_FILTERS_AND_STAMP = "video_filters_and_stamp"
    const val VIETNAMESE_CAPTION_PRESETS = "vietnamese_caption_presets"
    const val KEEP_DELETED_LOCKETS = "keep_deleted_lockets"
    const val KEEP_HOLIDAY_CAPTIONS = "keep_holiday_captions"
    const val MUSIC_CAPTION = "music_caption"
    const val GOLD_COLOR = "gold_color"
    const val CUSTOM_FONT = "custom_font"
}

/** Option IDs matching `LocketPatchOption.id` in the Java extension (verified 1:1 by `ExtensionSyncTest`). */
internal object PatchOptionId {
    const val HQ_IMAGE_SIZE_PX = "hq_image_size_px"
    const val HQ_IMAGE_QUALITY_PCT = "hq_image_quality_pct"
    const val HQ_VIDEO_RESOLUTION_PX = "hq_video_resolution_px"
    const val HQ_MAX_RECORDING_SEC = "hq_max_recording_sec"
    const val VIDEO_MAX_SIZE_MIB = "video_max_size_mib"
    const val CAPTIONS_MAX_LINES = "captions_max_lines"
    const val CAPTIONS_MAX_MULTILINE_CHARS = "captions_max_multiline_chars"
    const val CAPTIONS_MAX_SINGLE_LINE_CHARS = "captions_max_single_line_chars"
    const val CAPTIONS_UNCAP_HISTORY = "captions_uncap_history"
    const val QUICK_REACTIONS_EMOJIS = "quick_reactions_emojis"
    const val QUICK_REACTIONS_PIN_ORDER = "quick_reactions_pin_order"
    const val CATCH_UP_ALWAYS_OPEN = "catch_up_always_open"
    const val UNSEND_SKIP_CONFIRMATION = "unsend_skip_confirmation"
    const val GRID_STYLE = "grid_style"
    const val GRID_OPACITY_PCT = "grid_opacity_pct"
    const val GRID_QUICK_TOGGLE = "grid_quick_toggle"
    const val ZOOM_TAP_STOPS_LIST = "zoom_tap_stops_list"
    const val TIMESTAMPS_24_HOUR = "timestamps_24_hour"
    const val TIMESTAMPS_ALWAYS_IN_CHAT = "timestamps_always_in_chat"
    const val WIDGET_REFRESH_MINUTES = "widget_refresh_minutes"
    const val ANTI_UNSEND_MODE = "anti_unsend_mode"
    const val ANTI_UNSEND_RETENTION_HOURS = "anti_unsend_retention_hours"
    const val ANTI_UNSEND_SHOW_BADGE = "anti_unsend_show_badge"
    const val VOLUME_KEY_ACTION = "volume_key_action"
    const val CAMERA_SELF_TIMER_SEC = "camera_self_timer_sec"
    const val TIMER_QUICK_TOGGLE = "timer_quick_toggle"
    const val SILENCE_DAILY_STREAK_REMINDERS = "silence_daily_streak_reminders"
    const val SILENCE_ROLLCALL_PROMPTS = "silence_rollcall_prompts"
    const val HIDE_STREAK_COUNTERS_UI = "hide_streak_counters_ui"
    const val WIDGET_STEALTH_OPEN = "widget_stealth_open"
    const val APP_LOCK_SCOPE = "app_lock_scope"
    const val APP_LOCK_TIMEOUT_SEC = "app_lock_timeout_sec"
    const val DEFAULT_START_TAB_TARGET = "default_start_tab_target"
    const val SELFIE_FLASH_TONE = "selfie_flash_tone"
    const val SELFIE_FLASH_PEAK_BRIGHTNESS = "selfie_flash_peak_brightness"
    const val SELFIE_FLASH_SETTLE_MS = "selfie_flash_settle_ms"
    const val TORCH_HOLD_DELAY_MS = "torch_hold_delay_ms"
    const val TORCH_AUTO_OFF_AFTER_CAPTURE = "torch_auto_off_after_capture"
    const val FRIEND_MUTE_ALLOW_DMS = "friend_mute_allow_dms"
    const val CHAT_EXPORT_FORMAT = "chat_export_format"
    const val VIDEO_AUTOPLAY_MODE = "video_autoplay_mode"
    const val VIDEO_START_MUTED = "video_start_muted"
    const val AUTO_SAVE_SENT_SCOPE = "auto_save_sent_scope"
    const val NOTIF_PRIVACY_MODE = "notif_privacy_mode"
    const val NOTIF_PRIVACY_TEXT = "notif_privacy_text"
    const val WIDGET_HIDE_CAPTIONS = "widget_hide_captions"
    const val WIDGET_HIDE_SENDER_AVATAR = "widget_hide_sender_avatar"
    const val WIDGET_HIDE_BADGES = "widget_hide_badges"
    const val WIDGET_HIDE_FRAME = "widget_hide_frame"
    const val HIGH_REFRESH_RATE_MODE = "high_refresh_rate_mode"
    const val BACKDROP_THEME_PRESET = "backdrop_theme_preset"
    const val CAMERA_EXPOSURE_EV_TENTHS = "camera_exposure_ev_tenths"
    const val EXPOSURE_QUICK_TOGGLE = "exposure_quick_toggle"
    const val FOCUS_RING_HUD = "focus_ring_hud"
    const val VIP_AUTO_SAVE_SUBFOLDER = "vip_auto_save_subfolder"
    const val SPOOF_WEATHER_ENABLED = "spoof_weather_enabled"
    const val SPOOF_WEATHER_TEMP_C = "spoof_weather_temp_c"
    const val SPOOF_WEATHER_CONDITION = "spoof_weather_condition"
    const val SPOOF_WEATHER_DAYLIGHT = "spoof_weather_daylight"
    const val SPOOF_LOCATION_ENABLED = "spoof_location_enabled"
    const val CAMERA_JPEG_QUALITY_PCT = "camera_jpeg_quality_pct"
    const val CAMERA_FILTER_PRESET = "camera_filter_preset"
    const val FILTER_QUICK_TOGGLE = "filter_quick_toggle"
    const val CAMERA_FILTER_INTENSITY_PCT = "camera_filter_intensity_pct"
    const val CAMERA_FILM_EFFECT = "camera_film_effect"
    const val FRONT_CAMERA_FILTER_PRESET = "front_camera_filter_preset"
    const val NO_CROP_FIT_STYLE = "no_crop_fit_style"
    const val DATE_STAMP_STYLE = "date_stamp_style"
    const val DATE_STAMP_POSITION = "date_stamp_position"
    const val DATE_STAMP_COLOR = "date_stamp_color"
    const val PRO_MIST_BLOOM = "pro_mist_bloom"
    const val ARCHIVAL_CAMERA_FRAME = "archival_camera_frame"
    const val VIDEO_FILTER_SYNC = "video_filter_sync"
    const val VIDEO_DATE_STAMP_SYNC = "video_date_stamp_sync"
    const val VIDEO_NO_CROP_FIT = "video_no_crop_fit"
    const val CUSTOM_FONT_FAMILY = "custom_font_family"
}

internal val mainApplicationOnCreateFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/MainApplication;",
    name = "onCreate",
    parameters = emptyList(),
    returnType = "V",
)

internal val mainActivityOnCreateFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/MainActivity;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

internal val mainActivityOnResumeFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/MainActivity;",
    name = "onResume",
    parameters = emptyList(),
    returnType = "V",
)

internal val mainActivityOnNewIntentFingerprint = Fingerprint(
    definingClass = "Lcom/locket/Locket/MainActivity;",
    name = "onNewIntent",
    parameters = listOf("Landroid/content/Intent;"),
    returnType = "V",
)

internal val rnfbConfigGetConstantsFingerprint = Fingerprint(
    definingClass = "Lio/invertase/firebase/config/ReactNativeFirebaseConfigModule;",
    name = "getConstants",
    parameters = emptyList(),
    returnType = "Ljava/util/Map;",
)

internal fun MutableMethod.parameterWordCount(): Int {
    val thisSlot = if (AccessFlags.STATIC.isSet(accessFlags)) 0 else 1
    var paramWords = 0
    for (p in parameterTypes) {
        val s = p.toString()
        paramWords += if (s == "J" || s == "D") 2 else 1
    }
    return thisSlot + paramWords
}

internal fun MutableMethod.localRegisterCount(): Int {
    val impl = implementation ?: return 0
    return (impl.registerCount - parameterWordCount()).coerceAtLeast(0)
}

/** Formats a raw Dalvik register index (`0 until registerCount`) into its exact smali name (`vN` or `pN`). */
internal fun MutableMethod.smaliRegisterName(rawReg: Int): String {
    val locals = localRegisterCount()
    return if (rawReg < locals) "v$rawReg" else "p${rawReg - locals}"
}

/**
 * Finds the instruction index immediately after `invoke-super ... -> <superMethodName>`,
 * falling back to `1` if the method body is minimal or already normalized.
 */
internal fun MutableMethod.indexAfterSuperCall(superMethodName: String): Int {
    val superIdx = instructions.indexOfFirst { insn ->
        insn.opcode == Opcode.INVOKE_SUPER &&
            ((insn as? ReferenceInstruction)?.reference as? MethodReference)?.name == superMethodName
    }
    return if (superIdx >= 0) superIdx + 1 else 1.coerceAtMost(instructions.size)
}

/**
 * Finds the instruction index immediately after `LocketPatchesSettings.init(Context)V` when
 * already injected into `MainApplication.onCreate`, falling back to `indexAfterSuperCall("onCreate")`
 * so `setDefaultLogMode` + `LocketPatchesSettings.init(p0)` always execute first right after `super.onCreate()`.
 */
internal fun MutableMethod.indexAfterSettingsInitOrSuper(): Int {
    val initIdx = instructions.indexOfFirst { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null &&
            ref.definingClass == LOCKET_PATCHES_SETTINGS_CLASS &&
            ref.name == "init" &&
            ref.parameterTypes.size == 1 &&
            ref.parameterTypes[0].toString() == "Landroid/content/Context;" &&
            ref.returnType == "V"
    }
    return if (initIdx >= 0) initIdx + 1 else indexAfterSuperCall("onCreate")
}

/** Registers [featureId] as applied in `MainApplication.onCreate` using the unified `markApplied(String)` hook. */
internal fun markFeatureAppliedInMainApplication(featureId: String) {
    val method = mainApplicationOnCreateFingerprint.method
    if (method.localRegisterCount() < 1) {
        throw PatchException("MainApplication.onCreate has no spare local register for markApplied(\"$featureId\").")
    }
    method.addInstructions(
        method.indexAfterSettingsInitOrSuper(),
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->markApplied(Ljava/lang/String;)V
        """.trimIndent(),
    )
}

/**
 * Records a Morphe patch-time option default in `MainApplication.onCreate` via
 * `LocketPatchesSettings.applyPatchDefault("optionId=value")`, reusing `v0`.
 */
internal fun applyPatchDefaultInMainApplication(optionId: String, value: String) {
    val method = mainApplicationOnCreateFingerprint.method
    if (method.localRegisterCount() < 1) {
        throw PatchException("MainApplication.onCreate has no spare local register for applyPatchDefault(\"$optionId\").")
    }
    val escaped = escapeSmaliString("$optionId=$value")
    method.addInstructions(
        method.indexAfterSettingsInitOrSuper(),
        """
            const-string v0, "$escaped"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->applyPatchDefault(Ljava/lang/String;)V
        """.trimIndent(),
    )
}

/**
 * Records user-configured Morphe custom caption preset cards in `MainApplication.onCreate` via
 * `LocketPatchesSettings.setPatchCustomPresets(String)`, reusing `v0`.
 * Adapted with GPL-3.0 attribution from k4z3x0r/kazexor-patches.
 */
internal fun setPatchCustomPresetsInMainApplication(spec: String) {
    if (spec.isBlank()) return
    val method = mainApplicationOnCreateFingerprint.method
    if (method.localRegisterCount() < 1) {
        throw PatchException("MainApplication.onCreate has no spare local register for setPatchCustomPresets.")
    }
    val escaped = escapeSmaliString(spec.trim())
    method.addInstructions(
        method.indexAfterSettingsInitOrSuper(),
        """
            const-string v0, "$escaped"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->setPatchCustomPresets(Ljava/lang/String;)V
        """.trimIndent(),
    )
}

private fun escapeSmaliString(raw: String): String = buildString(raw.length + 8) {
    for (ch in raw) {
        when (ch) {
            '\\' -> append("\\\\")
            '"' -> append("\\\"")
            '\b' -> append("\\b")
            '\u000C' -> append("\\f")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) {
                append("\\u%04x".format(ch.code))
            } else {
                append(ch)
            }
        }
    }
}

/**
 * Clones this method's original implementation into a private synthetic helper on its defining
 * class and replaces this method in `hostClass.methods` with a delegating wrapper having
 * [newLocalCount] local registers, preserving all original annotations (such as `@ReactMethod`)
 * exclusively on the wrapper so `0`-local methods keep 100% live toggle & Master-Pause support.
 */
internal fun MutableMethod.delegateOriginalBodyToSyntheticHelper(newLocalCount: Int): MutableMethod {
    val origImpl = implementation
        ?: throw PatchException("Method $definingClass->$name has no implementation.")
    val hostClass = mutableClassDefBy(definingClass)
    val isStatic = AccessFlags.STATIC.isSet(accessFlags)
    val inWords = parameterWordCount()
    val minReturnLocals = when (returnType) {
        "V" -> 0
        "J", "D" -> 2
        else -> 1
    }
    val effectiveLocals = maxOf(newLocalCount, minReturnLocals)

    val paramTypeStrings = parameterTypes.map { it.toString() }
    val paramSignature = paramTypeStrings.joinToString("")
    val sanitizedName = name.replace('<', '_').replace('>', '_')
    val helperName = "lp\$orig\$$sanitizedName\$${hostClass.methods.size}"
    val helperFlags = AccessFlags.PRIVATE.value or
        AccessFlags.SYNTHETIC.value or
        (if (isStatic) AccessFlags.STATIC.value else 0)

    val helperParams = parameters.map { param ->
        ImmutableMethodParameter(param.type, emptySet<Annotation>(), param.name)
    }
    val clonedParams = parameters.map { param ->
        ImmutableMethodParameter(param.type, param.annotations, param.name)
    }

    val syntheticHelper = ImmutableMethod(
        definingClass,
        helperName,
        helperParams,
        returnType,
        helperFlags,
        null,
        hiddenApiRestrictions,
        MutableMethodImplementation(origImpl),
    ).toMutable()

    val wrapperMethod = ImmutableMethod(
        definingClass,
        name,
        clonedParams,
        returnType,
        accessFlags,
        annotations,
        hiddenApiRestrictions,
        MutableMethodImplementation(inWords + effectiveLocals),
    ).toMutable()

    val invokeLine = if (inWords == 0) {
        "invoke-static {}, $definingClass->$helperName($paramSignature)$returnType"
    } else {
        val invokeOp = if (isStatic) "invoke-static/range" else "invoke-direct/range"
        val lastParam = inWords - 1
        "$invokeOp {p0 .. p$lastParam}, $definingClass->$helperName($paramSignature)$returnType"
    }
    val returnLines = when (returnType) {
        "V" -> "return-void"
        "J", "D" -> "move-result-wide v0\nreturn-wide v0"
        "Z", "B", "S", "C", "I", "F" -> "move-result v0\nreturn v0"
        else -> "move-result-object v0\nreturn-object v0"
    }
    wrapperMethod.addInstructions(0, "$invokeLine\n$returnLines")

    val targetInHost = hostClass.methods.firstOrNull { candidate ->
        candidate === this || (
            candidate.name == name &&
                candidate.returnType == returnType &&
                candidate.parameterTypes.size == paramTypeStrings.size &&
                candidate.parameterTypes.map { it.toString() } == paramTypeStrings
            )
    } ?: throw PatchException("Could not locate $definingClass->$name in ${hostClass.type}.methods.")

    hostClass.methods.remove(targetInHost)
    hostClass.methods.add(syntheticHelper)
    hostClass.methods.add(wrapperMethod)
    return wrapperMethod
}

/**
 * Guards a void Dalvik method behind `LocketPatchesSettings.isActive(featureId)`, synthesizing
 * a 1-local wrapper delegating to the original body when the method has `0` local registers.
 */
internal fun MutableMethod.guardVoidEarly(featureId: String) {
    val target = if (localRegisterCount() < 1) {
        delegateOriginalBodyToSyntheticHelper(1)
    } else {
        this
    }
    target.addInstructions(
        0,
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :cond_allow
            return-void
            :cond_allow
        """.trimIndent(),
    )
}

/** Guards a boolean-returning Dalvik method behind `LocketPatchesSettings.isActive(featureId)`. */
internal fun MutableMethod.guardBooleanReturnEarly(featureId: String, returnValue: Boolean) {
    val target = if (localRegisterCount() < 1) {
        delegateOriginalBodyToSyntheticHelper(1)
    } else {
        this
    }
    val literal = if (returnValue) "0x1" else "0x0"
    target.addInstructions(
        0,
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :cond_stock
            const/4 v0, $literal
            return v0
            :cond_stock
        """.trimIndent(),
    )
}

/** Guards an array-returning Dalvik method to return a zero-length [arrayType] when [featureId] is active. */
internal fun MutableMethod.guardEmptyArrayReturnEarly(featureId: String, arrayType: String) {
    val target = if (localRegisterCount() < 1) {
        delegateOriginalBodyToSyntheticHelper(1)
    } else {
        this
    }
    target.addInstructions(
        0,
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :cond_stock
            const/4 v0, 0x0
            new-array v0, v0, $arrayType
            return-object v0
            :cond_stock
        """.trimIndent(),
    )
}

/**
 * Guards a React Native native-module method ending in a `Promise` parameter behind
 * `LocketPatchesSettings.isActive(featureId)`, resolving the Promise immediately with
 * [resolvedValue] when active and falling through to stock code when OFF/Paused.
 */
internal fun MutableMethod.guardPromiseBooleanEarly(
    featureId: String,
    resolvedValue: Boolean,
) {
    val origImpl = implementation
        ?: throw PatchException("Method $definingClass->$name has no implementation.")
    val inWords = parameterWordCount()
    require(inWords >= 1) { "Method $definingClass->$name has no trailing Promise parameter." }
    val initialLocals = localRegisterCount()
    val initialPromiseRaw = origImpl.registerCount - 1
    val target = if (initialLocals < 1 || (initialLocals == 1 && initialPromiseRaw > 15)) {
        delegateOriginalBodyToSyntheticHelper(2)
    } else {
        this
    }
    val localRegs = target.localRegisterCount()
    val promiseParamIdx = inWords - 1
    val booleanField = if (resolvedValue) "TRUE" else "FALSE"

    val smali = if (localRegs >= 2) {
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :cond_stock
            move-object/from16 v0, p$promiseParamIdx
            sget-object v1, Ljava/lang/Boolean;->$booleanField:Ljava/lang/Boolean;
            invoke-interface {v0, v1}, $REACT_PROMISE_TYPE->resolve(Ljava/lang/Object;)V
            return-void
            :cond_stock
        """.trimIndent()
    } else {
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :cond_stock
            sget-object v0, Ljava/lang/Boolean;->$booleanField:Ljava/lang/Boolean;
            invoke-interface {p$promiseParamIdx, v0}, $REACT_PROMISE_TYPE->resolve(Ljava/lang/Object;)V
            return-void
            :cond_stock
        """.trimIndent()
    }
    target.addInstructions(0, smali)
}

/** Guards an object-returning Dalvik method to return `null` when [featureId] is active. */
internal fun MutableMethod.guardNullReturnEarly(featureId: String) {
    val target = if (localRegisterCount() < 1) {
        delegateOriginalBodyToSyntheticHelper(1)
    } else {
        this
    }
    target.addInstructions(
        0,
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :cond_stock
            const/4 v0, 0x0
            return-object v0
            :cond_stock
        """.trimIndent(),
    )
}

/**
 * Guards an object-transforming Dalvik method (such as `EventProcessor.process(event, hint)`) to
 * return its first parameter (`p1` on instance methods, `p0` on static methods) untouched when
 * [featureId] is active.
 */
internal fun MutableMethod.guardReturnFirstObjectArgEarly(featureId: String) {
    val argReg = if (AccessFlags.STATIC.isSet(accessFlags)) "p0" else "p1"
    val target = if (localRegisterCount() < 1) {
        delegateOriginalBodyToSyntheticHelper(1)
    } else {
        this
    }
    target.addInstructions(
        0,
        """
            const-string v0, "$featureId"
            invoke-static {v0}, $LOCKET_PATCHES_SETTINGS_CLASS->isActive(Ljava/lang/String;)Z
            move-result v0
            if-eqz v0, :cond_stock
            return-object $argReg
            :cond_stock
        """.trimIndent(),
    )
}

/**
 * Idempotently hooks `HybridPreviewViewManager.createViewInstance(...)View` and
 * `onDropViewInstance(View)V` to attach/detach `LocketGridDrawable` on `PreviewView.getOverlay()`.
 * Safe to invoke from both `cameraGridOverlayPatch` and `volumeZoomAndTimerPatch`.
 */
internal fun ensurePreviewGridDrawableHooked(managerClass: MutableClass) {
    val androidViewType = "Landroid/view/View;"
    val createMethod = managerClass.methods.firstOrNull { method ->
        method.name == "createViewInstance" &&
            method.returnType == androidViewType &&
            method.parameterTypes.size == 1 &&
            method.implementation != null
    } ?: throw PatchException(
        "Could not locate createViewInstance(...)View on $PREVIEW_VIEW_MANAGER_CLASS.",
    )

    val alreadyAttached = createMethod.instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == LOCKET_GRID_DRAWABLE_CLASS && ref.name == "attach"
    }
    if (!alreadyAttached) {
        val returnIndices = createMethod.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_OBJECT }
            .map { it.index }
            .reversed()
        if (returnIndices.isEmpty()) {
            throw PatchException("Expected return-object in $PREVIEW_VIEW_MANAGER_CLASS->createViewInstance.")
        }
        for (retIdx in returnIndices) {
            val reg = (createMethod.instructions[retIdx] as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("Unable to inspect return register in createViewInstance.")
            val regName = createMethod.smaliRegisterName(reg)
            createMethod.addInstructions(
                retIdx,
                "invoke-static/range {$regName .. $regName}, $LOCKET_GRID_DRAWABLE_CLASS->attach($androidViewType)V",
            )
        }
    }

    val dropMethod = managerClass.methods.firstOrNull { method ->
        method.name == "onDropViewInstance" &&
            method.returnType == "V" &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString() == androidViewType &&
            method.implementation != null
    } ?: throw PatchException(
        "Could not locate onDropViewInstance(View)V on $PREVIEW_VIEW_MANAGER_CLASS.",
    )
    val alreadyDetached = dropMethod.instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == LOCKET_GRID_DRAWABLE_CLASS && ref.name == "detach"
    }
    if (!alreadyDetached) {
        dropMethod.addInstructions(
            0,
            "invoke-static/range {p1 .. p1}, $LOCKET_GRID_DRAWABLE_CLASS->detach($androidViewType)V",
        )
    }
}

/**
 * Idempotently hooks `MainActivity.dispatchTouchEvent(MotionEvent)Z` so:
 * 1. `LocketBridgeDispatcher.onActivityTouch(Activity, MotionEvent)` passively tracks finger up/move/cancel
 *    for passive avatar `onTouchStart` long-press without ever stealing taps.
 * 2. `LocketGridDrawable.dispatchActivityTouch(Activity, MotionEvent)` intercepts taps/holds on the
 *    viewfinder quick-grid toggle button before `RNGestureHandlerRootView`.
 */
internal fun ensureMainActivityTouchHooked(mainActivity: MutableClass) {
    val motionEventType = "Landroid/view/MotionEvent;"
    val existing = mainActivity.methods.firstOrNull { method ->
        method.name == "dispatchTouchEvent" &&
            method.returnType == "Z" &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].toString() == motionEventType &&
            method.implementation != null
    }
    if (existing != null) {
        val alreadyHooked = existing.instructions.any { insn ->
            val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
            ref != null && ref.definingClass == LOCKET_BRIDGE_DISPATCHER_CLASS && ref.name == "onActivityTouch"
        }
        if (alreadyHooked) return
        if (existing.localRegisterCount() < 1) {
            throw PatchException("$MAIN_ACTIVITY_CLASS->dispatchTouchEvent needs >= 1 local register.")
        }
        existing.addInstructions(
            0,
            """
                invoke-static/range {p0 .. p1}, $LOCKET_BRIDGE_DISPATCHER_CLASS->onActivityTouch(Landroid/app/Activity;$motionEventType)V
                invoke-static/range {p0 .. p1}, $LOCKET_GRID_DRAWABLE_CLASS->dispatchActivityTouch(Landroid/app/Activity;$motionEventType)Z
                move-result v0
                if-eqz v0, :cond_grid_touch_stock
                const/4 v0, 0x1
                return v0
                :cond_grid_touch_stock
            """.trimIndent(),
        )
        return
    }

    val superClass = mainActivity.superclass ?: "Landroid/app/Activity;"
    val overrideDispatch = ImmutableMethod(
        MAIN_ACTIVITY_CLASS,
        "dispatchTouchEvent",
        listOf(ImmutableMethodParameter(motionEventType, null, null)),
        "Z",
        AccessFlags.PUBLIC.value,
        null,
        null,
        MutableMethodImplementation(3),
    ).toMutable()
    overrideDispatch.addInstructions(
        0,
        """
            invoke-static {p0, p1}, $LOCKET_BRIDGE_DISPATCHER_CLASS->onActivityTouch(Landroid/app/Activity;$motionEventType)V
            invoke-static {p0, p1}, $LOCKET_GRID_DRAWABLE_CLASS->dispatchActivityTouch(Landroid/app/Activity;$motionEventType)Z
            move-result v0
            if-eqz v0, :cond_grid_touch_stock
            const/4 v0, 0x1
            return v0
            :cond_grid_touch_stock
            invoke-super {p0, p1}, $superClass->dispatchTouchEvent($motionEventType)Z
            move-result v0
            return v0
        """.trimIndent(),
    )
    mainActivity.methods.add(overrideDispatch)
}

private val nitroImageSaveToFileFingerprint = Fingerprint(
    returnType = "V",
    parameters = listOf(
        "Landroid/graphics/Bitmap;",
        "Ljava/lang/String;",
        "Lcom/margelo/nitro/image/ImageFormat;",
        "I",
    ),
    strings = listOf("Failed to compress "),
)

private val imageManipulatorLoadUriFingerprint = Fingerprint(
    returnType = "Lexpo/modules/imagemanipulator/ImageManipulatorContext;",
    parameters = listOf("Landroid/net/Uri;"),
    filters = listOf(
        opcode(Opcode.NEW_INSTANCE),
        methodCall(
            definingClass = "Lexpo/modules/imagemanipulator/ImageManipulatorContext;",
            name = "<init>",
        ),
    ),
)

private val imageManipulatorCropTransformFingerprint = Fingerprint(
    returnType = "Landroid/graphics/Bitmap;",
    parameters = listOf("Landroid/graphics/Bitmap;"),
    filters = listOf(
        methodCall(
            definingClass = "Lexpo/modules/imagemanipulator/CropRect;",
            name = "getOriginX",
        ),
    ),
)

private val hybridPreviewViewInitFingerprint = Fingerprint(
    name = "<init>",
    returnType = "V",
    strings = listOf("context", "getMeteringPointFactory(...)"),
)

/**
 * Idempotently hooks Locket's native photo save & gallery crop pipeline
 * (adapted with GPL-3.0 attribution from k4z3x0r/kazexor-patches):
 * 1. Nitro Image `saveToFile(Bitmap, String, ImageFormat, int)` -> bakes Live Camera Filter, Pro-Mist,
 *    Archival Frames & Retro Date Stamp on camera snapshots and records the temp filename so
 *    downstream `ImageManipulator` never double-applies them.
 * 2. `ImageManipulatorModule` `(Uri) -> ImageManipulatorContext` -> tracks whether the incoming URI
 *    is an already-processed camera snapshot or a fresh Gallery import.
 * 3. `ImageManipulator` `CropTransformer.transform(Bitmap)` -> intercepts non-square gallery square-
 *    crops for No-Crop Blur Fit / Polaroid, and applies Live Camera Filter & Retro Date Stamp once
 *    to cropped gallery Moments (never touching Profile Pics, Group Photos, or Rollcall).
 */
internal fun ensurePhotoPipelineHooked() {
    // 1. Nitro Image saveToFile
    val saveMethod = nitroImageSaveToFileFingerprint.method
    val saveHooked = saveMethod.instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == LOCKET_PHOTO_PROCESSOR_CLASS && ref.name == "processCameraSnapshot"
    }
    if (!saveHooked) {
        val isStatic = AccessFlags.STATIC.isSet(saveMethod.accessFlags)
        val bmpReg = if (isStatic) "p0" else "p1"
        val pathReg = if (isStatic) "p1" else "p2"
        saveMethod.addInstructions(
            0,
            """
                invoke-static/range {$bmpReg .. $pathReg}, $LOCKET_PHOTO_PROCESSOR_CLASS->processCameraSnapshot(Landroid/graphics/Bitmap;Ljava/lang/String;)Landroid/graphics/Bitmap;
                move-result-object $bmpReg
            """.trimIndent(),
        )
    }

    // 2. ImageManipulator URI loader
    val loadUriMethod = imageManipulatorLoadUriFingerprint.method
    val uriHooked = loadUriMethod.instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == LOCKET_PHOTO_PROCESSOR_CLASS && ref.name == "recordManipulatorSourceUri"
    }
    if (!uriHooked) {
        val uriReg = if (AccessFlags.STATIC.isSet(loadUriMethod.accessFlags)) "p0" else "p1"
        loadUriMethod.addInstructions(
            0,
            "invoke-static/range {$uriReg .. $uriReg}, $LOCKET_PHOTO_PROCESSOR_CLASS->recordManipulatorSourceUri(Landroid/net/Uri;)V",
        )
    }

    // 3. ImageManipulator CropTransformer.transform(Bitmap)
    val cropMethod = imageManipulatorCropTransformFingerprint.method
    val cropHooked = cropMethod.instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == LOCKET_PHOTO_PROCESSOR_CLASS && ref.name == "interceptCropAndProcess"
    }
    if (!cropHooked) {
        val cropClass = mutableClassDefBy(imageManipulatorCropTransformFingerprint.classDef.type)
        val cropRectField = cropClass.fields.firstOrNull {
            it.type == "Lexpo/modules/imagemanipulator/CropRect;"
        } ?: throw PatchException(
            "Could not locate CropRect field on ${cropClass.type}.",
        )
        if (cropMethod.localRegisterCount() < 5) {
            throw PatchException("${cropClass.type}->${cropMethod.name} requires >= 5 local registers.")
        }

        // Tail hook first (before return-object) so instruction indices stay aligned.
        val returnIndices = cropMethod.instructions.withIndex()
            .filter { it.value.opcode == Opcode.RETURN_OBJECT }
            .map { it.index }
            .reversed()
        if (returnIndices.isEmpty()) {
            throw PatchException("Expected return-object in ${cropClass.type}->${cropMethod.name}.")
        }
        for (retIdx in returnIndices) {
            val retReg = (cropMethod.instructions[retIdx] as? OneRegisterInstruction)?.registerA
                ?: throw PatchException("Unable to inspect return register in CropTransformer.")
            val regName = cropMethod.smaliRegisterName(retReg)
            val tailSmali = if (retReg <= 15) {
                """
                    invoke-static {$regName}, $LOCKET_PHOTO_PROCESSOR_CLASS->postProcessCroppedMoment(Landroid/graphics/Bitmap;)Landroid/graphics/Bitmap;
                    move-result-object $regName
                """.trimIndent()
            } else {
                """
                    move-object/from16 v0, $regName
                    invoke-static {v0}, $LOCKET_PHOTO_PROCESSOR_CLASS->postProcessCroppedMoment(Landroid/graphics/Bitmap;)Landroid/graphics/Bitmap;
                    move-result-object v0
                    move-object/from16 $regName, v0
                """.trimIndent()
            }
            cropMethod.addInstructions(retIdx, tailSmali)
        }

        // Entry hook: read CropRect width/height (16-bit register safe) and allow No-Crop Blur Fit / Polaroid to short-circuit.
        cropMethod.addInstructions(
            0,
            """
                move-object/from16 v0, p0
                iget-object v0, v0, ${cropClass.type}->${cropRectField.name}:Lexpo/modules/imagemanipulator/CropRect;
                invoke-virtual {v0}, Lexpo/modules/imagemanipulator/CropRect;->getWidth()D
                move-result-wide v1
                invoke-virtual {v0}, Lexpo/modules/imagemanipulator/CropRect;->getHeight()D
                move-result-wide v3
                move-object/from16 v0, p1
                invoke-static/range {v0 .. v4}, $LOCKET_PHOTO_PROCESSOR_CLASS->interceptCropAndProcess(Landroid/graphics/Bitmap;DD)Landroid/graphics/Bitmap;
                move-result-object v0
                if-eqz v0, :cond_stock_crop
                return-object v0
                :cond_stock_crop
            """.trimIndent(),
        )
    }
}

/**
 * Idempotently configures CameraX `PreviewView` to use `COMPATIBLE` (`TextureView`) mode on Android
 * 12+ when Live Camera Filters is active, enabling zero-flicker 120 fps GPU `RenderEffect` filters
 * while resolving R8-shrunk `PreviewView$ImplementationMode` dynamically
 * (adapted with GPL-3.0 attribution from k4z3x0r/kazexor-patches).
 */
internal fun ensureCompatiblePreviewModeHooked() {
    val initMethod = hybridPreviewViewInitFingerprint.method
    val alreadyHooked = initMethod.instructions.any { insn ->
        val ref = (insn as? ReferenceInstruction)?.reference as? MethodReference
        ref != null && ref.definingClass == LOCKET_PHOTO_PROCESSOR_CLASS && ref.name == "shouldUseCompatiblePreviewMode"
    }
    if (alreadyHooked) return

    val hybridPreviewClass = mutableClassDefBy(hybridPreviewViewInitFingerprint.classDef.type)
    val previewField = hybridPreviewClass.fields.firstOrNull {
        it.type == "Landroidx/camera/view/PreviewView;"
    } ?: throw PatchException("Could not locate PreviewView field on ${hybridPreviewClass.type}.")
    val modeField = hybridPreviewClass.fields.firstOrNull {
        it.type == "Lcom/margelo/nitro/camera/PreviewImplementationMode;"
    } ?: throw PatchException("Could not locate PreviewImplementationMode field on ${hybridPreviewClass.type}.")

    // Dynamically resolve R8-shrunk PreviewView$ImplementationMode enum type & its COMPATIBLE field.
    val previewViewClass = mutableClassDefBy("Landroidx/camera/view/PreviewView;")
    val setImplMethod = previewViewClass.methods.firstOrNull {
        it.name == "setImplementationMode" && it.parameterTypes.size == 1 && it.returnType == "V"
    } ?: throw PatchException("Could not locate PreviewView.setImplementationMode.")
    val previewModeEnumType = setImplMethod.parameterTypes[0].toString()

    val enumClass = mutableClassDefBy(previewModeEnumType)
    val clinit = enumClass.methods.firstOrNull { it.name == "<clinit>" }
        ?: throw PatchException("Missing <clinit> on $previewModeEnumType.")
    val clinitInsns = clinit.instructions.toList()
    val compatStrIdx = clinitInsns.indexOfFirst { insn ->
        ((insn as? ReferenceInstruction)?.reference as? StringReference)?.string == "COMPATIBLE"
    }
    if (compatStrIdx < 0) {
        throw PatchException("Could not locate COMPATIBLE enum constant in $previewModeEnumType.")
    }
    val compatFieldRef = clinitInsns.drop(compatStrIdx + 1)
        .firstOrNull { it.opcode == Opcode.SPUT_OBJECT }
        ?.let { (it as? ReferenceInstruction)?.reference as? FieldReference }
        ?: throw PatchException("Could not locate SPUT_OBJECT for COMPATIBLE in $previewModeEnumType.")

    // 1. Switch PreviewView to COMPATIBLE right before every return-void in HybridPreviewView.<init>.
    val locals = initMethod.localRegisterCount()
    if (locals !in 2..15) {
        throw PatchException("${hybridPreviewClass.type}-><init> has unsupported local register count ($locals); expected 2..15.")
    }
    val returnIndices = initMethod.instructions.withIndex()
        .filter { it.value.opcode == Opcode.RETURN_VOID }
        .map { it.index }
        .sortedDescending()
    if (returnIndices.isEmpty()) {
        throw PatchException("Expected return-void in ${hybridPreviewClass.type}-><init>.")
    }
    for (retIdx in returnIndices) {
        initMethod.addInstructions(
            retIdx,
            """
                invoke-static {}, $LOCKET_PHOTO_PROCESSOR_CLASS->shouldUseCompatiblePreviewMode()Z
                move-result v0
                if-eqz v0, :cond_stock_preview_mode_$retIdx
                iget-object v0, p0, ${hybridPreviewClass.type}->${previewField.name}:Landroidx/camera/view/PreviewView;
                sget-object v1, $previewModeEnumType->${compatFieldRef.name}:$previewModeEnumType
                invoke-virtual {v0, v1}, Landroidx/camera/view/PreviewView;->setImplementationMode($previewModeEnumType)V
                sget-object v1, Lcom/margelo/nitro/camera/PreviewImplementationMode;->COMPATIBLE:Lcom/margelo/nitro/camera/PreviewImplementationMode;
                iput-object v1, p0, ${hybridPreviewClass.type}->${modeField.name}:Lcom/margelo/nitro/camera/PreviewImplementationMode;
                :cond_stock_preview_mode_$retIdx
            """.trimIndent(),
        )
    }

    // 2. Prevent JS prop updates from reverting PreviewView back to PERFORMANCE while filters are active.
    val setModeMethod = hybridPreviewClass.methods.firstOrNull {
        it.name == "setImplementationMode" &&
            it.parameterTypes.size == 1 &&
            it.parameterTypes[0].toString() == "Lcom/margelo/nitro/camera/PreviewImplementationMode;" &&
            it.returnType == "V" &&
            it.implementation != null
    }
    if (setModeMethod == null || setModeMethod.localRegisterCount() < 1) {
        throw PatchException(
            "Could not hook setImplementationMode(PreviewImplementationMode)V on ${hybridPreviewClass.type} " +
                "(locals=${setModeMethod?.localRegisterCount()}).",
        )
    }
    setModeMethod.addInstructions(
        0,
        """
            invoke-static {}, $LOCKET_PHOTO_PROCESSOR_CLASS->shouldUseCompatiblePreviewMode()Z
            move-result v0
            if-eqz v0, :cond_allow_impl_mode
            sget-object p1, Lcom/margelo/nitro/camera/PreviewImplementationMode;->COMPATIBLE:Lcom/margelo/nitro/camera/PreviewImplementationMode;
            :cond_allow_impl_mode
        """.trimIndent(),
    )
}
